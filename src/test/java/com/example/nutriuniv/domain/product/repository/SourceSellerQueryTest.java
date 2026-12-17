package com.example.nutriuniv.domain.product.repository;

import com.example.nutriuniv.domain.product.enums.Seller;
import com.example.nutriuniv.domain.product.repository.ProductListQuery.Filters;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 칩별 상위 n 개 — 판매처가 모두 출처 기준(올리브영 · 컬리)일 때만 출처 제품을 먼저 모으는 쿼리를 쓴다. */
class SourceSellerQueryTest {

    private static Filters sellers(Seller... s) {
        return new Filters(null, null, List.of(s));
    }

    @Test
    void 올리브영_컬리만_고르면_출처_쿼리() {
        assertTrue(ProductListQuery.narrowBySource(sellers(Seller.OLIVE_YOUNG)));
        assertTrue(ProductListQuery.narrowBySource(sellers(Seller.OLIVE_YOUNG, Seller.KURLY)));
    }

    @Test
    void 쿠팡이_섞이거나_판매처가_없으면_기존_쿼리() {
        assertFalse(ProductListQuery.narrowBySource(sellers(Seller.COUPANG)));
        assertFalse(ProductListQuery.narrowBySource(sellers(Seller.KURLY, Seller.COUPANG)), "쿠팡 쪽 제품은 많아 기존 쿼리가 빠르다");
        assertFalse(ProductListQuery.narrowBySource(Filters.NONE));
    }
}