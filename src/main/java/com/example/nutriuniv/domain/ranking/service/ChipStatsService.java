package com.example.nutriuniv.domain.ranking.service;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 칩별 제품 수 · 분석 완료 수 (게이트 · 「000개 중 000개 점수 있음」). 전체를 한 번에 세고 10분 들고 있는다.
 * 칩에 보이는 제품 = 그 중분류 제품 + 「같이 보이는 곳」으로 그 칩을 단 제품. 현행이고 단종이 아닌 제품만 센다(순위 대상과 같은 바탕 · DATA_003).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChipStatsService {

    private static final Duration TTL = Duration.ofMinutes(10);

    private final JdbcTemplate jdbcTemplate;

    public record Stat(long total, long analyzed) {
        public static final Stat EMPTY = new Stat(0, 0);

        public boolean open() {
            return RankingGate.passes(analyzed);
        }
    }

    /** loadedAt: 다시 센 시각(10분마다) · version: 숫자가 바뀐 시각 — 랭킹 캐시는 version 이 바뀔 때만 버린다. */
    private record Snapshot(Map<Long, Stat> stats, LocalDateTime updatedAt, Instant loadedAt, Instant version) {}

    private volatile boolean changed;

    private volatile Snapshot snapshot;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "chip-stats");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean loading = new AtomicBoolean(false);
    private volatile boolean again;

    public Stat stat(long categoryId) {
        return current().stats().getOrDefault(categoryId, Stat.EMPTY);
    }

    /** 마지막으로 끝난 제품 적재 시각 (없으면 null). */
    public LocalDateTime updatedAt() {
        return current().updatedAt();
    }

    /**
     * 랭킹 데이터 버전 — 칩 숫자 · 마지막 적재가 바뀌었거나, 등급을 다시 계산했거나, 관리자가 랭킹에 닿는 데이터를
     * 바꿨을 때({@link com.example.nutriuniv.domain.ranking.event.RankingDataChangedEvent})만 바뀐다.
     * 10분마다 다시 세도 숫자가 그대로면 같은 값이라, 이걸 바탕으로 한 캐시가 쓸데없이 비지 않는다.
     * (12-09 까지는 아무 변화가 없어도 한 시간마다 올려 매시간 캐시가 비고 첫 요청이 1~2초 걸렸다 — 그 규칙은 뺐다)
     */
    public Instant version() {
        return current().version();
    }

    /** 적재 · 등급 재계산 뒤 — 버전을 올리고 뒤에서 다시 센다(끝날 때까지는 직전 값). */
    public void invalidate() {
        changed = true;
        refreshAsync();
    }

    /** 등급이 다시 계산됐다(전량 배치 · 관리자 한 제품 수정) — 커밋 뒤에 버전을 올린다. */
    @org.springframework.transaction.event.TransactionalEventListener(fallbackExecution = true)
    public void onGradesChanged(com.example.nutriuniv.domain.grade.event.GradesChangedEvent event) {
        invalidate();
    }

    /** 쿠팡 연결 · 판매 상태, 제품 · 브랜드 · 분류를 관리자가 바꿨다 — 커밋 뒤에 버전을 올린다. */
    @org.springframework.transaction.event.TransactionalEventListener(fallbackExecution = true)
    public void onRankingDataChanged(com.example.nutriuniv.domain.ranking.event.RankingDataChangedEvent event) {
        invalidate();
    }

    /**
     * 처음 한 번만 요청에서 센다. 그 뒤로는 10분이 지나도 직전 값을 바로 주고 뒤에서 다시 센다 —
     * 전체를 세는 데 2~3초라 만료 뒤 첫 요청이 그만큼 기다리던 것을 없앤다.
     */
    private Snapshot current() {
        Snapshot s = snapshot;
        if (s == null) {
            synchronized (this) {
                s = snapshot;
                if (s == null) {
                    s = load(null, true);
                    snapshot = s;
                }
            }
        } else if (s.loadedAt().plus(TTL).isBefore(Instant.now())) {
            refreshAsync();
        }
        return s;
    }

    private void refreshAsync() {
        again = true;                                   // 세는 중에 다시 요청되면(적재 직후 등) 끝나고 한 번 더
        if (loading.compareAndSet(false, true)) worker.submit(this::drain);
    }

    private void drain() {
        try {
            while (again) {
                again = false;
                boolean force = changed;
                changed = false;
                try {
                    snapshot = load(snapshot, force);
                } catch (RuntimeException e) {
                    if (force) changed = true;              // 다음에 다시 셀 때 버전을 꼭 올린다
                    log.warn("[RANKING] 칩 통계 다시 세기 실패 — 직전 값을 계속 쓴다", e);
                }
            }
        } finally {
            loading.set(false);
        }
        if (again && loading.compareAndSet(false, true)) worker.submit(this::drain);   // 끝나는 순간 들어온 요청
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    private Snapshot load(Snapshot prev, boolean force) {
        Map<Long, Stat> stats = new HashMap<>();
        jdbcTemplate.query("""
                SELECT m.cid, COUNT(*) AS total, COUNT(*) FILTER (WHERE m.status = 'ANALYZED') AS analyzed
                  FROM (SELECT p.id, p.category_id AS cid, p.status
                          FROM products p WHERE p.is_active = TRUE AND p.is_current = TRUE AND p.is_discontinued = FALSE
                           AND p.category_id IS NOT NULL
                        UNION
                        SELECT p.id, pcc.category_id, p.status
                          FROM product_category_chips pcc JOIN products p ON p.id = pcc.product_id
                         WHERE p.is_active = TRUE AND p.is_current = TRUE AND p.is_discontinued = FALSE) m
                 GROUP BY m.cid
                """, rs -> {
            stats.put(rs.getLong(1), new Stat(rs.getLong(2), rs.getLong(3)));
        });
        Timestamp t = jdbcTemplate.queryForObject("SELECT MAX(finished_at) FROM product_loads WHERE status = 'DONE'", Timestamp.class);
        LocalDateTime updatedAt = t == null ? null : t.toLocalDateTime();
        Instant now = Instant.now();
        boolean same = prev != null && !force
                && prev.stats().equals(stats) && java.util.Objects.equals(prev.updatedAt(), updatedAt);
        return new Snapshot(stats, updatedAt, now, same ? prev.version() : now);
    }
}
