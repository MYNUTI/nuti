package com.example.nutriuniv.domain.product.enums;

import com.example.nutriuniv.common.exception.CustomException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ListSortTest {

    @Test
    void 비어_있으면_화면_기본값_대소문자는_가리지_않는다() {
        assertEquals(ListSort.SCORE, ListSort.from(null));
        assertEquals(ListSort.SCORE, ListSort.from(" "));
        assertEquals(ListSort.RECOMMENDED, ListSort.from(null, ListSort.SEARCH_DEFAULT));
        assertEquals(ListSort.RECOMMENDED, ListSort.from("", ListSort.SEARCH_DEFAULT));
        assertEquals(ListSort.SCORE, ListSort.from("score", ListSort.SEARCH_DEFAULT));
        assertEquals(ListSort.POPULAR, ListSort.from("popular"));
        assertEquals(ListSort.RECOMMENDED, ListSort.from(" Recommended "));
        assertThrows(CustomException.class, () -> ListSort.from("ACCURACY"));
    }

    @Test
    void 화면별_기본_정렬() {
        assertEquals(ListSort.RECOMMENDED, ListSort.SEARCH_DEFAULT);   // 2-4 검색
        assertEquals(ListSort.SCORE, ListSort.RANKING_DEFAULT);        // 2-2 랭킹
    }

    @Test
    void 인기순은_쿠팡에서_살_수_있는_제품_먼저_그다음_점수() {
        String order = ListSort.POPULAR.orderBy();
        assertTrue(order.startsWith("(pg.score IS NULL), "), "점수 없음은 맨 뒤");
        assertTrue(order.contains(Seller.COUPANG_ON_SALE), "쿠팡 판매 중 판정은 필터와 같은 조건");
        assertTrue(order.indexOf("cl.link_status") < order.indexOf("pg.score DESC"), "쿠팡 다음에 점수");
        assertTrue(order.endsWith("pg.score DESC, p.name, p.id"), "같으면 점수 → 이름 → id");
        assertFalse(order.contains("view_count"), "누적 조회 수는 쓰지 않는다");
    }

    @Test
    void 추천순은_묶음_먼저_그_안에서_추천_값() {
        String order = ListSort.RECOMMENDED.orderBy();
        assertTrue(order.startsWith(ListSort.GROUP), "판매 중 → 단종 · 생산 중단 → 점수 없음");
        assertTrue(order.contains("WHEN p.is_discontinued THEN 1"));
        assertTrue(order.contains("WHEN pg.score IS NULL THEN 2"));
        assertTrue(order.contains(ListSort.REC_VALUE + " DESC NULLS LAST"));
        assertTrue(order.endsWith("pg.score DESC NULLS LAST, p.name, p.id"));
        assertFalse(order.contains("view_count"));
    }

    @Test
    void 추천_비중은_목표_4_내기록_4_인기_2() {
        assertEquals(1.0, ListSort.W_GOAL + ListSort.W_MINE + ListSort.W_POP, 1e-9);
        assertEquals(0.4, ListSort.W_GOAL, 1e-9);
        assertEquals(0.4, ListSort.W_MINE, 1e-9);
        assertEquals(0.2, ListSort.W_POP, 1e-9);
    }

    @Test
    void 정렬_규칙_판은_1() {
        assertEquals(1, ListSort.RULE_VERSION);
    }

    @Test
    void 개인화가_필요한_정렬() {
        assertTrue(ListSort.RECOMMENDED.personal());
        assertFalse(ListSort.POPULAR.personal());
        assertFalse(ListSort.RECOMMENDED.byNutrient());
    }
}