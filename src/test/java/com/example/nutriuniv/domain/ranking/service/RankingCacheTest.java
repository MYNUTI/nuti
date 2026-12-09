package com.example.nutriuniv.domain.ranking.service;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class RankingCacheTest {

    @Test
    void 같은_버전이면_다시_계산하지_않고_버전이_바뀌면_다시_계산한다() {
        RankingCache cache = new RankingCache();
        AtomicInteger calls = new AtomicInteger();
        Instant v1 = Instant.parse("2026-12-09T00:00:00Z");

        cache.get("k", v1, calls::incrementAndGet);
        cache.get("k", v1, calls::incrementAndGet);
        assertThat(calls.get()).isEqualTo(1);

        cache.get("k", v1.plusSeconds(1), calls::incrementAndGet);
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void 가득_차면_통째로_비우지_않고_오래_안_쓴_것부터_버린다() {
        RankingCache cache = new RankingCache();
        Instant v = Instant.parse("2026-12-09T00:00:00Z");
        AtomicInteger warmed = new AtomicInteger();

        cache.get("overview", v, warmed::incrementAndGet);
        for (int i = 0; i < 3000; i++) {
            cache.get("filter-" + i, v, () -> 1);
            cache.get("overview", v, warmed::incrementAndGet);   // 자주 쓰는 키
        }
        assertThat(warmed.get()).isEqualTo(1);

        AtomicInteger old = new AtomicInteger();
        cache.get("filter-0", v, old::incrementAndGet);           // 오래 안 쓴 키는 버려져 다시 계산
        assertThat(old.get()).isEqualTo(1);
    }
}
