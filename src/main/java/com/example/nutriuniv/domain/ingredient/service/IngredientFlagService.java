package com.example.nutriuniv.domain.ingredient.service;

import com.example.nutriuniv.domain.grade.event.GradesChangedEvent;
import com.example.nutriuniv.domain.ingredient.calc.IngredientChipRules;
import com.example.nutriuniv.domain.ingredient.calc.IngredientJudge;
import com.example.nutriuniv.domain.ingredient.calc.IngredientParser;
import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import com.example.nutriuniv.domain.ranking.event.RankingDataChangedEvent;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 원재료 칩 판정 배치 (필터 명세 12-11 「배치 표 둘 · 데이터를 올릴 때 한 번」).
 * <ol>
 *   <li>이름 세기: 분석 완료 제품의 원재료 글에서 가장 안쪽 이름마다 나오는 제품 수 — 드문 이름 규칙에 쓴다</li>
 *   <li>제품 판정: 켜진 제품 전부를 IngredientJudge 로 판정해 product_ingredient_flags 에 덮어쓴다(이번에 안 본 제품 줄은 지운다)</li>
 *   <li>범위 숫자: 순위 대상 제품으로 칩(중분류 · 합산 칩) × 칩 숫자를 세고 띄울지 · 순서를 정한다.
 *       대분류 전체 · 첫 화면은 아래 중분류 중 한 곳이라도 뜨면 띄우고, 포함 · 미포함 수는 칩이 뜨는 중분류만 더한다</li>
 * </ol>
 * 등급 전량 배치(제품 적재 · 기준 재산출 뒤)가 끝나면 자동으로 돈다. 부팅 때 판정 표가 비어 있으면 한 번 돈다. 운영자 API 로도 돌린다.
 * 도는 동안 요청은 직전 판정을 쓴다. 끝나면 랭킹 캐시 버전을 올린다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IngredientFlagService {

    private static final int FETCH = 2_000;
    private static final int BATCH = 2_000;

    /** 순위 대상(분석 완료 · 생산 중 · 현행) — ProductListQuery.RANKABLE 과 같은 바탕. 숨긴 분류는 분류 트리에서 뺀다. */
    static final String RANKABLE = "p.is_active = TRUE AND p.status = 'ANALYZED' AND p.is_discontinued = FALSE AND p.is_current = TRUE";

    static final String UPSERT_SQL = """
            INSERT INTO product_ingredient_flags (product_id, has_text, complete, included_mask, excluded_mask, run_id)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (product_id) DO UPDATE SET has_text = EXCLUDED.has_text, complete = EXCLUDED.complete,
                included_mask = EXCLUDED.included_mask, excluded_mask = EXCLUDED.excluded_mask, run_id = EXCLUDED.run_id
            """;

    private final JdbcTemplate jdbcTemplate;
    private final PlatformTransactionManager txManager;
    private final ApplicationEventPublisher events;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ingredient-flags");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile boolean again;
    private volatile String againReason;

    private volatile Status last = Status.NONE;
    private volatile Index index = Index.EMPTY;
    private volatile Map<String, Integer> nameCounts = Map.of();

    // ── 읽기 (필터 · 필터 시트) ───────────────────────────────────────────────────

    /** 범위에 띄울 칩 하나 — 화면 순서대로 들어 있다. */
    public record Shown(IngredientChip chip, long included, long excluded) {}

    /**
     * 판정 표에서 읽어 둔 칩 목록. byScope 키: 「C:칩 id」 · 「M:대분류 id」 · 「A」.
     * categories: 칩마다 그 칩이 뜨는 칩(중분류) id — 대분류 전체 · 첫 화면에서 그 중분류 제품만 찾는다.
     */
    public record Index(Map<String, List<Shown>> byScope, Map<IngredientChip, List<Long>> categories) {
        public static final Index EMPTY = new Index(Map.of(), Map.of());

        public List<Shown> chip(long categoryId) {
            return byScope.getOrDefault("C:" + categoryId, List.of());
        }

        public List<Shown> major(long majorId) {
            return byScope.getOrDefault("M:" + majorId, List.of());
        }

        public List<Shown> all() {
            return byScope.getOrDefault("A", List.of());
        }

        public List<Long> categoriesShowing(IngredientChip c) {
            return categories.getOrDefault(c, List.of());
        }
    }

    public Index index() {
        return index;
    }

    // ── 상태 ───────────────────────────────────────────────────────────────────

    public record Status(boolean running, String reason, LocalDateTime startedAt, LocalDateTime finishedAt,
                         Integer products, Integer withText, Integer complete, Integer names, Long elapsedMs, String error) {
        static final Status NONE = new Status(false, null, null, null, null, null, null, null, null, null);
    }

    public Status status() {
        Status s = last;
        return running.get() && !s.running()
                ? new Status(true, s.reason(), s.startedAt(), s.finishedAt(), s.products(), s.withText(), s.complete(), s.names(), s.elapsedMs(), s.error())
                : s;
    }

    public boolean isRunning() {
        return running.get();
    }

    /** 운영자 미리보기 — 마지막 배치의 이름 세기로 판정한다(아직 없으면 드문 이름 규칙 없이). */
    public IngredientJudge.Result preview(String productName, String ingredients) {
        Map<String, Integer> counts = nameCounts;
        return IngredientJudge.judge(productName, ingredients, counts.isEmpty() ? null : n -> counts.getOrDefault(n, 0));
    }

    // ── 실행 ───────────────────────────────────────────────────────────────────

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        worker.submit(() -> {
            reloadIndex();
            try {
                Boolean any = jdbcTemplate.queryForObject("SELECT EXISTS (SELECT 1 FROM product_ingredient_flags)", Boolean.class);
                if (!Boolean.TRUE.equals(any)) {
                    log.info("[INGREDIENT] 판정 표가 비어 있어 지금 만듭니다");
                    build("startup");
                }
            } catch (Exception e) {
                log.warn("[INGREDIENT] 판정 표 확인 실패: {}", e.getMessage());
            }
        });
    }

    /** 등급 전량 배치가 끝났다(제품 적재 · 기준 재산출 뒤) — 원재료 · 분석 완료 여부가 바뀌었을 수 있다. 한 제품 재계산은 건너뛴다. */
    @TransactionalEventListener(fallbackExecution = true)
    public void onGradesChanged(GradesChangedEvent event) {
        if (event.reason() != null && event.reason().startsWith("batch")) {
            buildAsync("grades " + event.reason());
        }
    }

    /** 뒤에서 한 번 돌린다. 도는 중에 다시 요청되면 끝나고 한 번 더. */
    public void buildAsync(String reason) {
        againReason = reason;
        again = true;
        worker.submit(this::drain);
    }

    private void drain() {
        while (again) {
            again = false;
            build(againReason);
        }
    }

    /** 한 번 돌린다(같은 스레드에서). 이미 도는 중이면 false. */
    public boolean build(String reason) {
        if (!running.compareAndSet(false, true)) {
            log.info("[INGREDIENT] 이미 판정 중이라 건너뜀 ({})", reason);
            return false;
        }
        long started = System.currentTimeMillis();
        LocalDateTime startedAt = LocalDateTime.now();
        last = new Status(true, reason, startedAt, null, null, null, null, null, null, null);
        try {
            Map<String, Integer> counts = countNames();
            long runId = started;
            int[] written = writeFlags(runId, counts);
            int removed = jdbcTemplate.update("DELETE FROM product_ingredient_flags WHERE run_id <> ?", runId);
            int rows = writeScopes();
            nameCounts = counts;
            reloadIndex();
            long elapsed = System.currentTimeMillis() - started;
            last = new Status(false, reason, startedAt, LocalDateTime.now(), written[0], written[1], written[2], counts.size(), elapsed, null);
            log.info("[INGREDIENT] 판정 완료 ({}) — 제품 {}개(원재료 글 {} · 빠짐없이 적힘 {}) · 지운 줄 {} · 이름 {}개 · 범위 줄 {} ({}ms)",
                    reason, written[0], written[1], written[2], removed, counts.size(), rows, elapsed);
            events.publishEvent(new RankingDataChangedEvent("ingredients"));
            return true;
        } catch (RuntimeException e) {
            log.error("[INGREDIENT] 판정 실패 ({}) — 직전 판정을 그대로 씁니다", reason, e);
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            last = new Status(false, reason, startedAt, LocalDateTime.now(), null, null, null, null,
                    System.currentTimeMillis() - started, msg.length() > 500 ? msg.substring(0, 500) : msg);
            return false;
        } finally {
            running.set(false);
        }
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    // ── 1. 이름 세기 ────────────────────────────────────────────────────────────

    Map<String, Integer> countNames() {
        Map<String, Integer> counts = new HashMap<>();
        stream("SELECT p.ingredients FROM products p WHERE p.is_active = TRUE AND p.status = 'ANALYZED'"
                        + " AND p.ingredients IS NOT NULL AND p.ingredients <> ''",
                rs -> {
                    for (String n : IngredientParser.leafNames(rs.getString(1))) counts.merge(n, 1, Integer::sum);
                });
        return counts;
    }

    // ── 2. 제품 판정 ────────────────────────────────────────────────────────────

    /** [제품 수, 원재료 글 있는 수, 빠짐없이 적힌 수]. 글은 읽으면서 판정만 남기고 버린 뒤, 다 읽고 나서 나눠 쓴다. */
    int[] writeFlags(long runId, Map<String, Integer> counts) {
        List<Flag> flags = new ArrayList<>();
        int[] n = new int[3];
        stream("SELECT p.id, p.name, p.ingredients FROM products p WHERE p.is_active = TRUE", rs -> {
            String text = rs.getString(3);
            IngredientJudge.Result r = IngredientJudge.judge(rs.getString(2), text, name -> counts.getOrDefault(name, 0));
            boolean hasText = text != null && !text.isBlank();
            flags.add(new Flag(rs.getLong(1), hasText, r.complete(), r.includedMask(), r.excludedMask()));
            n[0]++;
            if (hasText) n[1]++;
            if (r.complete()) n[2]++;
        });
        List<Object[]> batch = new ArrayList<>(BATCH);
        for (Flag f : flags) {
            batch.add(new Object[]{f.productId(), f.hasText(), f.complete(), f.included(), f.excluded(), runId});
            if (batch.size() == BATCH) {
                jdbcTemplate.batchUpdate(UPSERT_SQL, batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) jdbcTemplate.batchUpdate(UPSERT_SQL, batch);
        return n;
    }

    /** 제품 하나 판정 — 글은 남기지 않는다(30만 제품을 들고 있어도 작게). */
    private record Flag(long productId, boolean hasText, boolean complete, int included, int excluded) {}

    /** 큰 표를 한 번에 메모리에 올리지 않게 커서로 나눠 읽는다(PostgreSQL 은 트랜잭션 안에서만 나눠 준다). */
    private void stream(String sql, RowCallbackHandler handler) {
        JdbcTemplate t = new JdbcTemplate(jdbcTemplate.getDataSource());
        t.setFetchSize(FETCH);
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.setReadOnly(true);
        tx.executeWithoutResult(s -> t.query(sql, handler));
    }

    // ── 3. 범위 숫자 ────────────────────────────────────────────────────────────

    record Cat(long id, Long parentId, String name, boolean aggregate, boolean hidden) {}

    /** 칩 하나의 범위 숫자 [analyzed, withText, included, excluded]. */
    static String scopeCountSql() {
        StringBuilder sel = new StringBuilder("SELECT m.cid, COUNT(*), COUNT(*) FILTER (WHERE f.has_text)");
        for (IngredientChip c : IngredientChip.values()) {
            sel.append(", COUNT(*) FILTER (WHERE (f.included_mask & ").append(c.mask()).append(") <> 0)")
                    .append(", COUNT(*) FILTER (WHERE (f.excluded_mask & ").append(c.mask()).append(") <> 0)");
        }
        return sel + """
                 FROM (SELECT p.id, p.category_id AS cid FROM products p WHERE %1$s AND p.category_id IS NOT NULL
                       UNION
                       SELECT p.id, pcc.category_id FROM product_category_chips pcc JOIN products p ON p.id = pcc.product_id WHERE %1$s) m
                 LEFT JOIN product_ingredient_flags f ON f.product_id = m.id
                 GROUP BY m.cid
                """.formatted(RANKABLE);
    }

    int writeScopes() {
        IngredientChip[] chips = IngredientChip.values();
        Map<Long, long[]> byCat = new HashMap<>();
        jdbcTemplate.query(scopeCountSql(), rs -> {
            long[] v = new long[2 + chips.length * 2];
            for (int i = 0; i < v.length; i++) v[i] = rs.getLong(i + 2);
            byCat.put(rs.getLong(1), v);
        });
        List<Cat> cats = jdbcTemplate.query(
                "SELECT id, parent_id, name, is_aggregate, is_hidden FROM categories WHERE is_active = TRUE",
                (rs, i) -> new Cat(rs.getLong(1), (Long) rs.getObject(2), rs.getString(3), rs.getBoolean(4), rs.getBoolean(5)));

        Map<Long, Cat> byId = new HashMap<>();
        cats.forEach(c -> byId.put(c.id(), c));
        List<Object[]> rows = new ArrayList<>();
        Map<Long, List<ScopeRow>> majorChildren = new HashMap<>();
        List<ScopeRow> allChildren = new ArrayList<>();

        for (Cat c : cats) {
            Cat parent = c.parentId() == null ? null : byId.get(c.parentId());
            if (parent == null || c.hidden() || parent.hidden()) continue;
            ScopeRow r = scopeRow(c, byCat.get(c.id()), chips);
            rows.addAll(r.rows('C', c.id()));
            if (!c.aggregate()) {
                majorChildren.computeIfAbsent(parent.id(), k -> new ArrayList<>()).add(r);
                allChildren.add(r);
            }
        }
        majorChildren.forEach((majorId, children) -> rows.addAll(ScopeRow.merge(children, chips).rows('M', majorId)));
        rows.addAll(ScopeRow.merge(allChildren, chips).rows('A', 0));

        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(s -> {
            jdbcTemplate.update("DELETE FROM category_ingredient_chips");
            jdbcTemplate.batchUpdate("INSERT INTO category_ingredient_chips"
                    + " (scope, scope_id, chip, analyzed, with_text, included, excluded, shown, sort_order)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", rows);
        });
        return rows.size();
    }

    /** 한 범위의 칩별 숫자 · 띄울지. */
    record ScopeRow(long analyzed, long withText, Map<IngredientChip, long[]> perChip, Map<IngredientChip, Boolean> shown) {

        List<Object[]> rows(char scope, long scopeId) {
            List<IngredientChip> visible = perChip.keySet().stream().filter(shown::get).toList();
            Map<IngredientChip, Long> inc = new EnumMap<>(IngredientChip.class);
            perChip.forEach((c, v) -> inc.put(c, v[0]));
            List<IngredientChip> order = IngredientChipRules.order(visible, inc);
            List<Object[]> out = new ArrayList<>();
            for (var e : perChip.entrySet()) {
                IngredientChip c = e.getKey();
                int at = order.indexOf(c);
                out.add(new Object[]{String.valueOf(scope), scopeId, c.name(), (int) analyzed, (int) withText,
                        (int) e.getValue()[0], (int) e.getValue()[1], shown.get(c), at < 0 ? 999 : at});
            }
            return out;
        }

        /** 대분류 전체 · 첫 화면 — 아래 중분류 중 한 곳이라도 뜨면 띄우고, 포함 · 미포함은 칩이 뜨는 중분류만 더한다. */
        static ScopeRow merge(List<ScopeRow> children, IngredientChip[] chips) {
            long analyzed = 0, withText = 0;
            for (ScopeRow r : children) {
                analyzed += r.analyzed();
                withText += r.withText();
            }
            Map<IngredientChip, long[]> per = new EnumMap<>(IngredientChip.class);
            Map<IngredientChip, Boolean> shown = new EnumMap<>(IngredientChip.class);
            for (IngredientChip c : chips) {
                long inc = 0, exc = 0;
                boolean any = false;
                for (ScopeRow r : children) {
                    if (!r.shown().get(c)) continue;
                    any = true;
                    inc += r.perChip().get(c)[0];
                    exc += r.perChip().get(c)[1];
                }
                per.put(c, new long[]{inc, exc});
                shown.put(c, any);
            }
            return new ScopeRow(analyzed, withText, per, shown);
        }
    }

    static ScopeRow scopeRow(Cat c, long[] v, IngredientChip[] chips) {
        long analyzed = v == null ? 0 : v[0];
        long withText = v == null ? 0 : v[1];
        boolean protein = IngredientChip.proteinCategory(c.name());
        Map<IngredientChip, long[]> per = new EnumMap<>(IngredientChip.class);
        Map<IngredientChip, Boolean> shown = new EnumMap<>(IngredientChip.class);
        for (int i = 0; i < chips.length; i++) {
            long inc = v == null ? 0 : v[2 + i * 2];
            long exc = v == null ? 0 : v[3 + i * 2];
            per.put(chips[i], new long[]{inc, exc});
            shown.put(chips[i], IngredientChipRules.shown(chips[i], new IngredientChipRules.Counts(analyzed, withText, inc, exc), protein));
        }
        return new ScopeRow(analyzed, withText, per, shown);
    }

    // ── 읽어 두기 ───────────────────────────────────────────────────────────────

    public void reloadIndex() {
        try {
            Map<String, List<Shown>> byScope = new HashMap<>();
            Map<IngredientChip, List<Long>> categories = new EnumMap<>(IngredientChip.class);
            Map<String, IngredientChip> known = new HashMap<>();
            Arrays.stream(IngredientChip.values()).forEach(c -> known.put(c.name(), c));
            jdbcTemplate.query("SELECT scope, scope_id, chip, included, excluded FROM category_ingredient_chips"
                    + " WHERE shown = TRUE ORDER BY scope, scope_id, sort_order", rs -> {
                IngredientChip c = known.get(rs.getString(3));
                if (c == null || !c.enabled()) return;                       // 이름이 바뀌었거나 끈 칩
                String scope = rs.getString(1);
                long id = rs.getLong(2);
                String key = scope.equals("A") ? "A" : scope + ":" + id;
                byScope.computeIfAbsent(key, k -> new ArrayList<>()).add(new Shown(c, rs.getLong(4), rs.getLong(5)));
                if (scope.equals("C")) categories.computeIfAbsent(c, k -> new ArrayList<>()).add(id);
            });
            byScope.replaceAll((k, v) -> List.copyOf(v));
            categories.replaceAll((k, v) -> List.copyOf(v));
            index = new Index(Collections.unmodifiableMap(byScope), Collections.unmodifiableMap(categories));
        } catch (Exception e) {
            log.warn("[INGREDIENT] 칩 목록 읽기 실패 — 직전 값 유지: {}", e.getMessage());
        }
    }
}