package com.example.nutriuniv.domain.ranking.service;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import com.example.nutriuniv.domain.ingredient.service.IngredientFlagService.Shown;
import com.example.nutriuniv.domain.ranking.dto.RankingDtos.IngredientSection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.example.nutriuniv.domain.ingredient.enums.IngredientChip.*;
import static org.junit.jupiter.api.Assertions.*;

/** 필터 시트 원재료 칸 · 요청 값 (필터 명세 12-11). */
class RankingIngredientFilterTest {

    private static Shown s(IngredientChip c) {
        return new Shown(c, 0, 0);
    }

    @Test
    void 칸_줄_칩을_받은_순서대로_묶는다() {
        List<IngredientSection> out = RankingService.ingredientSections(
                List.of(s(WHEY), s(NO_SWEETENER), s(NO_SUGAR), s(ALLULOSE), s(NO_MSG), s(ORGANIC)));
        assertEquals(List.of("PROTEIN", "SWEETENER", "ADDITIVE", "ORGANIC"), out.stream().map(IngredientSection::code).toList());
        IngredientSection sweet = out.get(1);
        assertEquals(List.of("FREE", "INCLUDED"), sweet.rows().stream().map(r -> r.row()).toList());
        assertEquals("미포함", sweet.rows().get(0).label());
        assertEquals(List.of("NO_SWEETENER", "NO_SUGAR"), sweet.rows().get(0).chips().stream().map(c -> c.code()).toList());
        assertEquals("무감미료", sweet.rows().get(0).chips().get(0).label());
        assertTrue(sweet.rows().get(1).chips().get(0).rule().startsWith("알룰로스:"));
    }

    @Test
    void 띄울_칩이_없으면_빈_목록() {
        assertTrue(RankingService.ingredientSections(List.of()).isEmpty());
    }

    @Test
    void 요청_값은_중복을_빼고_순서를_맞춘다() {
        var a = RankingService.filters(null, null, null, List.of("NO_MSG", "no_sugar", "NO_MSG", " "));
        var b = RankingService.filters(null, null, null, List.of("NO_SUGAR", "NO_MSG"));
        assertEquals(a, b, "고른 순서가 달라도 같은 캐시 키");
        assertEquals(List.of(NO_SUGAR, NO_MSG), a.ingredients());
        assertThrows(CustomException.class, () -> RankingService.filters(null, null, null, List.of("NO_GLUTEN")));
    }
}