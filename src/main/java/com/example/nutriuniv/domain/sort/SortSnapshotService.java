package com.example.nutriuniv.domain.sort;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 정렬 새벽 계산 (정렬 명세 12-07) — 하루 한 번, 한 판(snapshot)씩 통째로 만든다.
 * <ol>
 *   <li>행동 목록: 최근 30일(오늘 제외 — 오늘 한 행동은 다음 날 순서에 들어간다) 4가지 행동을 사람 · 제품 · 행동 · 날마다 한 줄로.
 *       운영자 계정(users.role = ADMIN)과 팀 시험 기기는 뺀다</li>
 *   <li>인기 행동 합: 사람마다 같은 제품 · 같은 행동은 한 번만(한 사람 몫 최대 10), 행동한 사람 3명 이상인 제품만</li>
 *   <li>이웃: 행동이 있었던 제품마다 같은 중분류에서 영양 성분이 비슷한 제품 {@link #NEIGHBORS}개 + 자기 자신(1)</li>
 * </ol>
 * 인기순 바꾸는 날도 여기서 정한다: 제품 번호를 실은 행동 이벤트(result_view · compare_add · purchase_link_tap · product_save)가
 * 서버에 처음 들어온 날(received_at, 운영자 · 시험 기기 제외)을 sort_meta.events_started_on 에 한 번 적고,
 * 그날 + {@link #POPULAR_SWITCH_AFTER_DAYS}일 0시(한국 시간)부터 인기순이 인기 행동 합 순으로 바뀐다 — 설정 · 배포 없이.
 * 사람 = 계정 하나. 로그인하지 않고 한 행동은 그 기기를 계정으로 옮긴 기록(anonymous_users)의 계정으로,
 * 없으면 기기 하나를 한 사람으로 센다. 목록은 가장 최근 DONE 판을 쓴다 — 계산이 실패하거나 늦어지면 마지막 판 그대로.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SortSnapshotService {

    public static final int WINDOW_DAYS = 30;
    public static final int MIN_PEOPLE = 3;
    public static final long MIN_DWELL_MS = 3_000;
    public static final int NEIGHBORS = 50;
    /** 남겨 둘 DONE 판 수 — 지금 판 + 바로 앞 판(이어 받는 목록용 · 3단계). */
    public static final int KEEP_DONE = 2;
    /** 인기순 바꾸는 날 = 행동 기록이 쌓이기 시작한 날 + 28일 (12-06 「4주 이후부터는 쌓인 기록으로」). */
    public static final int POPULAR_SWITCH_AFTER_DAYS = 28;
    static final String EVENTS_STARTED_ON = "events_started_on";
    private static final long CURRENT_TTL_MS = 60_000;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    public record Snapshot(long id, LocalDate baseDate) {}

    public record Result(long snapshotId, int actions, int popular, int neighbors, long elapsedMs) {}

    private static final String PRODUCT_ID_OK = "e.props->>'product_id' ~ '^[0-9]{1,18}$'";

    /** 행동 목록 — 인자: from, to, from, to, minDwell, from, to, snapshotId. */
    static final String ACTIONS_SQL = """
            WITH raw AS (
                SELECT e.user_id, e.anonymous_id AS device_id, (e.props->>'product_id')::bigint AS product_id,
                       CASE e.name WHEN 'compare_add' THEN 'COMPARE' ELSE 'COUPANG' END AS action,
                       e.occurred_at::date AS day
                  FROM app_events e
                 WHERE e.name IN ('compare_add', 'purchase_link_tap')
                   AND e.occurred_at >= ? AND e.occurred_at < ?
                   AND %1$s
                   AND COALESCE(e.props->>'removed', 'false') <> 'true'
                UNION ALL
                SELECT v.user_id, v.device_id, v.product_id, 'VIEW', v.day
                  FROM (SELECT e.user_id, e.anonymous_id AS device_id, (e.props->>'product_id')::bigint AS product_id,
                               MIN(e.occurred_at)::date AS day,
                               MAX(CASE WHEN e.props->>'dwell_ms' ~ '^[0-9]{1,12}([.][0-9]+){0,1}$'
                                        THEN (e.props->>'dwell_ms')::numeric END) AS dwell
                          FROM app_events e
                         WHERE e.name = 'result_view'
                           AND e.occurred_at >= ? AND e.occurred_at < ?
                           AND %1$s
                         GROUP BY e.user_id, e.anonymous_id, (e.props->>'product_id')::bigint,
                                  COALESCE(e.props->>'view_id', e.id::text)) v
                 WHERE v.dwell >= ?
                UNION ALL
                SELECT f.user_id, f.anonymous_id, f.product_id, 'SAVE', f.created_at::date
                  FROM user_favorites f
                 WHERE f.created_at >= ? AND f.created_at < ?
            )
            INSERT INTO sort_actions (snapshot_id, user_id, anonymous_id, person_key, product_id, action, day)
            SELECT DISTINCT ?, r.user_id, CASE WHEN r.user_id IS NULL THEN r.device_id END,
                   COALESCE('u' || r.user_id, 'u' || au.merged_user_id, 'a' || r.device_id),
                   r.product_id, r.action, r.day
              FROM raw r
              JOIN products p ON p.id = r.product_id AND p.is_active = TRUE
              LEFT JOIN anonymous_users au ON r.user_id IS NULL AND au.anonymous_id = r.device_id
             WHERE (r.user_id IS NOT NULL OR r.device_id IS NOT NULL)
               AND NOT EXISTS (SELECT 1 FROM sort_excluded_devices x WHERE x.anonymous_id = LOWER(r.device_id))
               AND NOT EXISTS (SELECT 1 FROM users u WHERE u.id = COALESCE(r.user_id, au.merged_user_id) AND u.role = 'ADMIN')
            """.formatted(PRODUCT_ID_OK);

    /** 인기 행동 합 — 인자: snapshotId, snapshotId, minPeople. */
    static final String POPULARITY_SQL = """
            INSERT INTO sort_popularity (snapshot_id, product_id, action_sum, people)
            SELECT ?, t.product_id, SUM(t.w), COUNT(DISTINCT t.person_key)
              FROM (SELECT DISTINCT a.person_key, a.product_id, a.action, %s AS w
                      FROM sort_actions a WHERE a.snapshot_id = ?) t
             GROUP BY t.product_id
            HAVING COUNT(DISTINCT t.person_key) >= ?
            """.formatted(SortAction.weightSql("a.action"));

    private static final String NUTRIENT_COLS = String.join(", ",
            java.util.Arrays.stream(NeighborCalculator.COLUMNS).map(c -> "pn." + c).toList());

    private final JdbcTemplate jdbcTemplate;
    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile Snapshot current;
    private volatile LocalDate eventsStartedOn;
    private volatile long currentLoadedAt;

    /** 행동 기록이 쌓이기 시작한 날 — 인기순 바꾸는 날을 정한다. 인자: before(오늘 0시). */
    static final String EVENTS_STARTED_SQL = """
            INSERT INTO sort_meta (k, v)
            SELECT '%s', MIN(e.received_at)::date::text
              FROM app_events e
             WHERE e.name IN ('result_view', 'compare_add', 'purchase_link_tap', 'product_save')
               AND e.received_at < ?
               AND %s
               AND NOT EXISTS (SELECT 1 FROM sort_excluded_devices x WHERE x.anonymous_id = LOWER(e.anonymous_id))
               AND NOT EXISTS (SELECT 1 FROM users u WHERE u.id = e.user_id AND u.role = 'ADMIN')
            HAVING MIN(e.received_at) IS NOT NULL
            ON CONFLICT (k) DO NOTHING
            """.formatted(EVENTS_STARTED_ON, PRODUCT_ID_OK);

    // ── 읽기 ─────────────────────────────────────────────────────────────────────

    /** 가장 최근 DONE 판 — 1분마다 다시 읽는다. 표가 없거나 판이 없으면 비어 있다. */
    public Optional<Snapshot> current() {
        long now = System.currentTimeMillis();
        if (now - currentLoadedAt > CURRENT_TTL_MS) {
            reloadCurrent();
        }
        return Optional.ofNullable(current);
    }

    public void reloadCurrent() {
        try {
            List<Snapshot> s = jdbcTemplate.query(
                    "SELECT id, base_date FROM sort_snapshots WHERE status = 'DONE' ORDER BY id DESC LIMIT 1",
                    (rs, i) -> new Snapshot(rs.getLong(1), rs.getDate(2).toLocalDate()));
            current = s.isEmpty() ? null : s.get(0);
            List<String> started = jdbcTemplate.query("SELECT v FROM sort_meta WHERE k = ?",
                    (rs, i) -> rs.getString(1), EVENTS_STARTED_ON);
            eventsStartedOn = started.isEmpty() ? null : LocalDate.parse(started.get(0));
        } catch (Exception e) {
            log.warn("[SORT] 계산 판 읽기 실패 — 직전 값 유지: {}", e.getMessage());
        }
        currentLoadedAt = System.currentTimeMillis();
    }

    /** 이어 받는 페이지용 — 그 판이 아직 남아 있는 DONE 판이면. 지워졌거나 실패한 판이면 비어 있다. */
    public Optional<Snapshot> find(long id) {
        Snapshot cur = current;
        if (cur != null && cur.id() == id) return Optional.of(cur);
        try {
            return jdbcTemplate.query("SELECT id, base_date FROM sort_snapshots WHERE id = ? AND status = 'DONE'",
                    (rs, i) -> new Snapshot(rs.getLong(1), rs.getDate(2).toLocalDate()), id).stream().findFirst();
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /** 행동 기록이 쌓이기 시작한 날 (아직 없으면 null). */
    public LocalDate eventsStartedOn() {
        current();
        return eventsStartedOn;
    }

    /** 인기순 바꾸는 날 (아직 모르면 null). */
    public LocalDate popularSwitchDate() {
        return switchDate(eventsStartedOn());
    }

    /** 오늘(한국 시간)이 인기순 바꾸는 날이거나 그 뒤인가. */
    public boolean popularSwitched() {
        return switchedOn(popularSwitchDate(), LocalDate.now(KST));
    }

    static LocalDate switchDate(LocalDate startedOn) {
        return startedOn == null ? null : startedOn.plusDays(POPULAR_SWITCH_AFTER_DAYS);
    }

    static boolean switchedOn(LocalDate switchDate, LocalDate today) {
        return switchDate != null && !today.isBefore(switchDate);
    }

    public boolean isRunning() {
        return running.get();
    }

    /** 운영자 화면용 최근 판 목록. */
    public List<Map<String, Object>> recent(int limit) {
        return jdbcTemplate.queryForList("SELECT id, base_date, status, started_at, finished_at, action_rows, popular_rows,"
                + " neighbor_rows, error FROM sort_snapshots ORDER BY id DESC LIMIT ?", limit);
    }

    // ── 만들기 ───────────────────────────────────────────────────────────────────

    /** 서버가 켜질 때 — 처리 도중 꺼져 남은 RUNNING 을 실패로 돌린다. */
    public void failInterrupted() {
        try {
            int n = jdbcTemplate.update("UPDATE sort_snapshots SET status = 'FAILED', finished_at = now(),"
                    + " error = '서버가 계산 도중 다시 시작되어 중단됨' WHERE status = 'RUNNING'");
            if (n > 0) {
                log.warn("[SORT] 계산 도중 중단된 판 {}개를 실패로 돌림", n);
                prune();
            }
        } catch (Exception e) {
            log.warn("[SORT] 중단된 판 정리 실패: {}", e.getMessage());
        }
    }

    public boolean hasDone() {
        reloadCurrent();
        return current != null;
    }

    /** 한 판을 만든다. 이미 만드는 중이면 빈 값. 실패하면 그 판을 지우고 마지막 DONE 판을 그대로 쓴다. */
    public Optional<Result> build() {
        if (!running.compareAndSet(false, true)) {
            log.info("[SORT] 이미 계산 중이라 건너뜀");
            return Optional.empty();
        }
        long started = System.currentTimeMillis();
        Long id = null;
        try {
            LocalDate base = LocalDate.now(KST);
            id = jdbcTemplate.queryForObject("INSERT INTO sort_snapshots (base_date, status, started_at)"
                    + " VALUES (?, 'RUNNING', now()) RETURNING id", Long.class, Date.valueOf(base));
            Timestamp from = Timestamp.valueOf(base.minusDays(WINDOW_DAYS).atStartOfDay());
            Timestamp to = Timestamp.valueOf(base.atStartOfDay());

            if (eventsStartedOn() == null) {
                jdbcTemplate.update(EVENTS_STARTED_SQL, to);           // 한 번 적으면 다시 찾지 않는다
            }
            int actions = jdbcTemplate.update(ACTIONS_SQL, from, to, from, to, MIN_DWELL_MS, from, to, id);
            int popular = jdbcTemplate.update(POPULARITY_SQL, id, id, MIN_PEOPLE);
            int neighbors = buildNeighbors(id);

            jdbcTemplate.update("UPDATE sort_snapshots SET status = 'DONE', finished_at = now(), action_rows = ?,"
                    + " popular_rows = ?, neighbor_rows = ? WHERE id = ?", actions, popular, neighbors, id);
            prune();
            reloadCurrent();
            Result r = new Result(id, actions, popular, neighbors, System.currentTimeMillis() - started);
            log.info("[SORT] 계산 판 {} 완료 — 행동 {}줄 · 인기 {}개 제품 · 이웃 {}줄 ({}ms)",
                    id, actions, popular, neighbors, r.elapsedMs());
            return Optional.of(r);
        } catch (RuntimeException e) {
            log.error("[SORT] 계산 실패 — 마지막 판을 그대로 씁니다", e);
            if (id != null) markFailed(id, e);
            return Optional.empty();
        } finally {
            running.set(false);
        }
    }

    private void markFailed(long id, RuntimeException e) {
        try {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            jdbcTemplate.update("UPDATE sort_snapshots SET status = 'FAILED', finished_at = now(), error = ? WHERE id = ?",
                    msg.length() > 500 ? msg.substring(0, 500) : msg, id);
            deleteRows(id);
        } catch (Exception ex) {
            log.warn("[SORT] 실패한 판 {} 정리 실패: {}", id, ex.getMessage());
        }
    }

    // ── 이웃 ─────────────────────────────────────────────────────────────────────

    /** 행동이 있었던 제품마다 같은 중분류에서 비슷한 제품을 넣는다. 중분류가 없는 제품은 자기 자신만. */
    int buildNeighbors(long id) {
        Map<Long, List<Long>> actedByCategory = new LinkedHashMap<>();
        List<Long> noCategory = new ArrayList<>();
        jdbcTemplate.query("SELECT DISTINCT a.product_id, p.category_id FROM sort_actions a"
                        + " JOIN products p ON p.id = a.product_id WHERE a.snapshot_id = ?",
                rs -> {
                    long pid = rs.getLong(1);
                    long cat = rs.getLong(2);
                    if (rs.wasNull()) noCategory.add(pid);
                    else actedByCategory.computeIfAbsent(cat, k -> new ArrayList<>()).add(pid);
                }, id);

        List<Object[]> rows = new ArrayList<>();
        int total = 0;
        for (long pid : noCategory) rows.add(new Object[]{id, pid, pid, 1.0});

        for (Map.Entry<Long, List<Long>> en : actedByCategory.entrySet()) {
            List<Long> ids = new ArrayList<>();
            List<double[]> vectors = new ArrayList<>();
            jdbcTemplate.query("SELECT p.id, " + NUTRIENT_COLS + " FROM products p"
                            + " JOIN product_nutrients pn ON pn.product_id = p.id"
                            + " WHERE p.is_active = TRUE AND p.category_id = ?",
                    rs -> {
                        ids.add(rs.getLong(1));
                        double[] v = new double[NeighborCalculator.COLUMNS.length];
                        for (int j = 0; j < v.length; j++) {
                            java.math.BigDecimal d = rs.getBigDecimal(j + 2);
                            v[j] = d == null ? Double.NaN : d.doubleValue();
                        }
                        vectors.add(v);
                    }, en.getKey());
            double[][] matrix = vectors.toArray(new double[0][]);
            double[] scales = NeighborCalculator.scales(matrix);
            Map<Long, Integer> index = new HashMap<>();
            for (int i = 0; i < ids.size(); i++) index.put(ids.get(i), i);

            for (long pid : en.getValue()) {
                rows.add(new Object[]{id, pid, pid, 1.0});
                Integer t = index.get(pid);
                if (t == null) continue;                               // 영양 성분 행이 없는 제품 — 자기 자신만
                for (NeighborCalculator.Neighbor n : NeighborCalculator.top(matrix, t, NEIGHBORS, scales)) {
                    rows.add(new Object[]{id, pid, ids.get(n.index()), n.sim()});
                }
                if (rows.size() >= 5_000) total += flush(rows);
            }
        }
        total += flush(rows);
        return total;
    }

    private int flush(List<Object[]> rows) {
        if (rows.isEmpty()) return 0;
        jdbcTemplate.batchUpdate("INSERT INTO sort_neighbors (snapshot_id, product_id, neighbor_id, sim) VALUES (?, ?, ?, ?)"
                + " ON CONFLICT DO NOTHING", rows);
        int n = rows.size();
        rows.clear();
        return n;
    }

    // ── 정리 ─────────────────────────────────────────────────────────────────────

    /** DONE 판은 최근 {@link #KEEP_DONE}개만, 실패한 판은 모두 지운다. 만드는 중(RUNNING)인 판은 건드리지 않는다. */
    void prune() {
        jdbcTemplate.update("DELETE FROM sort_snapshots WHERE status <> 'RUNNING' AND id NOT IN"
                + " (SELECT id FROM sort_snapshots WHERE status = 'DONE' ORDER BY id DESC LIMIT ?)", KEEP_DONE);
        for (String t : List.of("sort_actions", "sort_popularity", "sort_neighbors")) {
            jdbcTemplate.update("DELETE FROM " + t + " x WHERE NOT EXISTS (SELECT 1 FROM sort_snapshots s WHERE s.id = x.snapshot_id)");
        }
    }

    private void deleteRows(long id) {
        for (String t : List.of("sort_actions", "sort_popularity", "sort_neighbors")) {
            jdbcTemplate.update("DELETE FROM " + t + " WHERE snapshot_id = ?", id);
        }
    }
}