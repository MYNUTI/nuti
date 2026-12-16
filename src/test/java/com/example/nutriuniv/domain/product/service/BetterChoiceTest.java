package com.example.nutriuniv.domain.product.service;

import com.example.nutriuniv.domain.product.dto.ProductCard.BetterChoice;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** COMP_001 더 맞는 제품 판정 · RSLT_010 단종 제품이 같은 종류 1위일 때. */
class BetterChoiceTest {

    @Test
    void 생산_중인_제품은_등급으로_가른다() {
        assertEquals(new BetterChoice("TOP", 3), ProductCardService.better("A", 3, false, 10));
        assertEquals(new BetterChoice("AVAILABLE", 3), ProductCardService.better("C", 3, false, 10));
        assertEquals(new BetterChoice("NONE", 0), ProductCardService.better("D", 0, false, 10));
    }

    @Test
    void 단종_제품은_더_높은_제품이_없으면_다음_순위를_보인다() {
        assertEquals(new BetterChoice("AVAILABLE", 2), ProductCardService.better("A", 2, true, 10));
        assertEquals(new BetterChoice("NEXT_RANK", 10), ProductCardService.better("A", 0, true, 10));
        assertEquals(new BetterChoice("NEXT_RANK", 4), ProductCardService.better("D", 0, true, 4));
        assertEquals(new BetterChoice("NONE", 0), ProductCardService.better("C", 0, true, 0));
    }

    @Test
    void 기록_저장_카드의_단종_판정은_카드_상태로_가른다() {
        assertTrue(ProductCardService.discontinued("DISCONTINUED"));
        assertTrue(ProductCardService.discontinued("PRODUCTION_STOPPED"));
        assertTrue(ProductCardService.discontinued("STOCK_REMAINING"));
        assertFalse(ProductCardService.discontinued("ANALYZED"));
        assertFalse(ProductCardService.discontinued("NO_SCORE"));
    }
}
