package com.example.nutriuniv.domain.product.repository;

import com.example.nutriuniv.domain.product.repository.ProductListQuery.ChipScores;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 결과 화면 칩 안 순위 · 더 맞는 제품 수 — 점수 목록에서 「더 높은」 수를 센다(같은 점수는 세지 않음 · 공동 순위). */
class ChipScoresTest {

    private final ChipScores s = new ChipScores(7,
            new double[]{40.0, 55.5, 55.5, 70.0, 88.1, 92.0},   // 칩 전체(점수 없는 1개는 total 에만)
            new double[]{55.5, 70.0, 92.0});                     // 같은 중분류만

    @Test
    void 더_높은_점수만_센다() {
        assertEquals(5, s.higher(new BigDecimal("55.0")));
        assertEquals(3, s.higher(new BigDecimal("55.5")));      // 같은 점수는 앞에 세지 않는다 → 4위(공동)
        assertEquals(0, s.higher(new BigDecimal("92.0")));
        assertEquals(6, s.higher(new BigDecimal("10.0")));
    }

    @Test
    void 같은_중분류만_더_맞는_제품으로() {
        assertEquals(2, s.ownHigher(new BigDecimal("55.5")));
        assertEquals(0, s.ownHigher(new BigDecimal("95.0")));
    }

    @Test
    void 점수가_없으면_0() {
        assertEquals(0, s.higher(null));
        assertEquals(0, s.ownHigher(null));
        assertEquals(7, s.total());
    }
}
