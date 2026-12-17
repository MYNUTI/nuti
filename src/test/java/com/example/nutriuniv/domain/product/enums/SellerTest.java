package com.example.nutriuniv.domain.product.enums;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 판매처 필터 조건 — 쿠팡은 판매 중 연결, 올리브영 · 컬리는 수집 출처, 편의점은 아직 0개. */
class SellerTest {

    @Test
    void 올리브영_컬리는_수집_출처로_거른다() {
        assertTrue(Seller.OLIVE_YOUNG.available());
        assertTrue(Seller.KURLY.available());
        assertEquals("p.source = 'oliveyoung'", Seller.OLIVE_YOUNG.sql());
        assertEquals("p.source = 'kurly'", Seller.KURLY.sql());
    }

    @Test
    void 쿠팡은_지금_살_수_있는_연결() {
        assertTrue(Seller.COUPANG.available());
        assertEquals(Seller.COUPANG_ON_SALE, Seller.COUPANG.sql());
    }

    @Test
    void 편의점은_자료가_들어오기_전까지_0개() {
        for (Seller s : new Seller[]{Seller.CU, Seller.GS25, Seller.SEVEN_ELEVEN, Seller.EMART24}) {
            assertFalse(s.available(), s.name());
            assertEquals("FALSE", s.sql(), s.name());
        }
    }

    @Test
    void 출처로_거르는_판매처는_올리브영_컬리뿐() {
        assertTrue(Seller.OLIVE_YOUNG.bySource());
        assertTrue(Seller.KURLY.bySource());
        assertFalse(Seller.COUPANG.bySource());
        assertFalse(Seller.CU.bySource());
    }
}