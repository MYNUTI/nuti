package com.example.nutriuniv.domain.product.enums;

import com.example.nutriuniv.common.exception.CustomException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ListSortTest {

    @Test
    void 비어_있으면_점수순_대소문자는_가리지_않는다() {
        assertEquals(ListSort.SCORE, ListSort.from(null));
        assertEquals(ListSort.SCORE, ListSort.from(" "));
        assertEquals(ListSort.POPULAR, ListSort.from("popular"));
        assertEquals(ListSort.RECOMMENDED, ListSort.from(" Recommended "));
        assertThrows(CustomException.class, () -> ListSort.from("ACCURACY"));
    }

    @Test
    void 인기순은_조회수와_저장수_가중합() {
        String order = ListSort.POPULAR.orderBy();
        assertTrue(order.startsWith("(pg.score IS NULL), "), "점수 없음은 맨 뒤");
        assertTrue(order.contains("(p.view_count + " + ListSort.SAVE_WEIGHT + " * p.save_count) DESC"));
        assertTrue(order.endsWith("pg.score DESC, p.name, p.id"), "같으면 점수 → 이름 → id");
    }

    @Test
    void 추천순은_점수에_내_기록_비중을_더하고_같으면_인기순() {
        String order = ListSort.RECOMMENDED.orderBy();
        assertTrue(order.startsWith("(pg.score IS NULL), (pg.score"));
        assertTrue(order.contains(ListSort.REC_CATEGORY_BOOST + " * COALESCE(rcc.share, 0)"));
        assertTrue(order.contains(ListSort.REC_BRAND_BOOST + " * COALESCE(rcb.share, 0)"));
        assertTrue(order.indexOf("rcb.share") < order.indexOf("p.view_count"), "가산 점수 다음에 인기");
        assertTrue(order.endsWith("pg.score DESC, p.name, p.id"));
    }

    @Test
    void 개인화가_필요한_정렬() {
        assertTrue(ListSort.RECOMMENDED.personal());
        assertFalse(ListSort.POPULAR.personal());
        assertFalse(ListSort.RECOMMENDED.byNutrient());
    }
}