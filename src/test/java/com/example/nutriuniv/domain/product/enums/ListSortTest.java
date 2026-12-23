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
    void 인기순_바꾸는_날_전에는_쿠팡에서_살_수_있는_제품_먼저_그다음_점수() {
        String order = ListSort.POPULAR.orderBy(false);
        assertEquals(order, ListSort.POPULAR.orderBy());
        assertTrue(order.startsWith("(pg.score IS NULL), "), "점수 없음은 맨 뒤");
        assertTrue(order.contains(Seller.COUPANG_ON_SALE), "쿠팡 판매 중 판정은 필터와 같은 조건");
        assertTrue(order.indexOf("cl.link_status") < order.indexOf("pg.score DESC"), "쿠팡 다음에 점수");
        assertTrue(order.endsWith("pg.score DESC, p.name, p.id"), "같으면 점수 → 이름 → id");
        assertFalse(order.contains("view_count"), "누적 조회 수는 쓰지 않는다");
        assertFalse(order.contains("sp."), "바꾸는 날 전에는 인기 행동 합을 보지 않는다");
        assertFalse(ListSort.POPULAR.usesPopularity(false));
    }

    @Test
    void 인기순_바꾸는_날부터는_묶음_안에서_인기_행동_합_순_쿠팡은_안_본다() {
        String order = ListSort.POPULAR.orderBy(true);
        assertTrue(order.startsWith(ListSort.GROUP), "추천순과 같은 묶음 ①~④");
        assertTrue(order.contains(ListSort.POP_ORDER + " DESC"));
        assertTrue(ListSort.POP_ORDER.contains("pg.score IS NULL AND NOT p.is_discontinued THEN 0"), "④ 점수 없음은 인기를 보지 않고 이름순");
        assertFalse(order.contains("cl.link_status"), "쿠팡 판매 여부는 더 쓰지 않는다");
        assertTrue(order.endsWith("pg.score DESC NULLS LAST, p.name, p.id"));
        assertTrue(ListSort.POPULAR.usesPopularity(true));
        assertFalse(ListSort.SCORE.usesPopularity(true));
    }

    @Test
    void 추천순은_묶음_먼저_그_안에서_추천_값() {
        String order = ListSort.RECOMMENDED.orderBy();
        assertEquals(order, ListSort.RECOMMENDED.orderBy(true), "추천순은 바꾸는 날과 상관없다");
        assertTrue(order.startsWith(ListSort.GROUP), "판매 중 → 단종 · 생산 중단 → 점수 없음");
        assertTrue(order.contains("WHEN p.is_discontinued THEN 1"));
        assertTrue(order.contains("WHEN pg.score IS NULL THEN 2"));
        assertTrue(order.contains(ListSort.REC_VALUE + " DESC NULLS LAST"));
        assertTrue(order.endsWith("pg.score DESC NULLS LAST, p.name, p.id"));
        assertTrue(ListSort.RECOMMENDED.usesPopularity(false));
    }

    @Test
    void 추천_값은_목표_4_내기록_4_인기_2_가장_큰_값으로_나누지_않는다() {
        assertEquals(1.0, ListSort.W_GOAL + ListSort.W_MINE + ListSort.W_POP, 1e-9);
        assertTrue(ListSort.REC_VALUE.contains("0.4 * pg.score / 100.0"));
        assertTrue(ListSort.REC_VALUE.contains("0.4 * COALESCE(sm.s / (sm.s + 5.0), 0)"), "내 기록 = 합 ÷ (합 + 5)");
        assertTrue(ListSort.REC_VALUE.contains("0.2 * COALESCE(sp.action_sum, 0) / (COALESCE(sp.action_sum, 0) + 30.0)"), "인기 = 합 ÷ (합 + 30)");
        assertFalse(ListSort.REC_VALUE.toUpperCase().contains("MAX("));
    }

    @Test
    void 정렬_규칙_판은_1_인기순_바꾸는_날부터_2() {
        assertEquals(1, ListSort.ruleVersion(false));
        assertEquals(2, ListSort.ruleVersion(true));
    }

    @Test
    void 개인화가_필요한_정렬() {
        assertTrue(ListSort.RECOMMENDED.personal());
        assertFalse(ListSort.POPULAR.personal());
        assertFalse(ListSort.RECOMMENDED.byNutrient());
    }

    @Test
    void 영양소_정렬은_점수_제외_카드도_값_순서에_끼운다() {
        String order = ListSort.PROTEIN_HIGH.orderBy();
        assertTrue(order.startsWith("(pn.protein_per_100g IS NULL OR (pg.score IS NULL AND NOT " + ListSort.SCORE_EXCLUDED + ")), "),
                "값이 없거나, 등급이 없는데 점수 제외도 아니면 맨 뒤");
        assertTrue(order.contains("pn.protein_per_100g DESC, pg.score DESC NULLS LAST, p.name, p.id"), "값이 같으면 점수(점수 제외는 뒤) → 이름");
        assertTrue(ListSort.SUGAR_LOW.orderBy().contains("pn.sugar_per_100g ASC"));
        assertTrue(ListSort.SCORE_EXCLUDED.contains("is_score_excluded"));
        assertTrue(ListSort.PROTEIN_HIGH.byNutrient());
    }
}
