package com.example.nutriuniv.domain.ranking.service;

import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.grade.calc.EerBand;
import com.example.nutriuniv.domain.product.repository.ProductListQuery.Filters;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 자주 여는 화면을 미리 만들어 둔다 — 한 조합 계산이 제품 전체를 훑어 요청마다 계산하기엔 무겁다.
 * <ul>
 *   <li>랭킹 첫 화면(/rankings/leaders)의 필터 없는 조합(목표 2 × 칼로리 구간 4 = 8개)</li>
 *   <li>대분류 화면(/rankings/overview)의 필터 없는 조합(대분류 × 목표 2, 칼로리 구간은 2000 — 몸 정보를 저장하지 않은 사람 모두)</li>
 *   <li>홈(/home)의 판매처별 제품 수</li>
 * </ul>
 * <ul>
 *   <li>서버가 뜬 뒤 30초에 처음 만든다</li>
 *   <li>5분마다 살펴 랭킹 데이터 버전(칩 통계 · 적재 · 등급 재계산 · 관리자 수정)이 바뀌었거나 6시간이 지났으면 다시 만든다</li>
 *   <li>다시 만드는 동안 요청은 직전 값을 쓴다. 계산은 전용 스레드 하나에서 돌려 다른 예약 작업을 막지 않는다</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LeaderWarmer {

    // 결과는 적재가 바뀔 때만 달라진다 — 다시 만드는 동안 DB 가 바빠지므로 안전망으로만 길게 둔다
    private static final Duration MAX_AGE = Duration.ofHours(6);

    private final RankingService rankingService;
    private final ChipStatsService chipStats;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "leader-warm");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile Instant warmedAt;
    private volatile Instant warmedLoad;

    @Scheduled(initialDelay = 30_000, fixedDelay = 300_000)
    public void tick() {
        Instant load = chipStats.version();
        boolean stale = warmedAt == null
                || warmedAt.plus(MAX_AGE).isBefore(Instant.now())
                || !Objects.equals(load, warmedLoad);
        if (!stale || !running.compareAndSet(false, true)) return;
        worker.submit(() -> {
            try {
                warmAll(load);
            } finally {
                running.set(false);
            }
        });
    }

    private void warmAll(Instant load) {
        long started = System.currentTimeMillis();
        int ok = 0;
        for (GoalType goal : GoalType.values()) {
            for (EerBand band : EerBand.values()) {
                try {
                    rankingService.warmLeaders(goal, band);
                    ok++;
                } catch (Exception e) {
                    log.warn("[RANKING] 첫 화면 미리 계산 실패 goal={} band={}", goal, band.kcal(), e);
                }
            }
        }
        boolean extras = true;
        int overviews = 0;
        try {
            overviews = rankingService.warmOverviews(EerBand.DEFAULT);
            rankingService.homeSellerCounts();
            rankingService.filters(null, Filters.NONE);    // 첫 화면 필터 시트 (전체 제품을 세서 1~2초)
        } catch (Exception e) {
            extras = false;
            log.warn("[RANKING] 대분류 · 홈 미리 계산 실패", e);
        }
        if (extras && ok == GoalType.values().length * EerBand.values().length) {   // 하나라도 실패하면 다음 5분에 다시
            warmedAt = Instant.now();
            warmedLoad = load;
        }
        log.info("[RANKING] 미리 계산 — 첫 화면 {}개 · 대분류 {}개 조합 ({}ms)", ok, overviews, System.currentTimeMillis() - started);
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }
}
