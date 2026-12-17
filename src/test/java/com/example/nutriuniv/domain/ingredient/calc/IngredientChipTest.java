package com.example.nutriuniv.domain.ingredient.calc;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class IngredientChipTest {

    @Test
    void 칩은_무_12_포함_줄_3_단백질_5_유기농_1() {
        List<IngredientChip> all = Arrays.asList(IngredientChip.values());
        assertEquals(21, all.size());
        assertEquals(12, all.stream().filter(IngredientChip::free).count());
        assertEquals(3, all.stream().filter(c -> c.section() == IngredientChip.Section.SWEETENER && !c.free()).count());
        assertEquals(5, all.stream().filter(IngredientChip::proteinOnly).count());
        assertEquals(6, all.stream().filter(c -> c.section() == IngredientChip.Section.SWEETENER && c.free()).count());
    }

    @Test
    void 감미료_미포함_줄은_무감미료_무설탕이_맨_앞() {
        assertEquals(List.of(IngredientChip.NO_SWEETENER, IngredientChip.NO_SUGAR), IngredientChip.PINNED_FIRST);
    }

    @Test
    void 단백질_제품_중분류는_이름으로() {
        assertTrue(IngredientChip.proteinCategory("단백질 파우더"));
        assertTrue(IngredientChip.proteinCategory("프로틴바·간식"));
        assertFalse(IngredientChip.proteinCategory("과자"));
        assertFalse(IngredientChip.proteinCategory(null));
    }

    @Test
    void 요청_값은_대소문자_무시_없는_값은_400() {
        assertEquals(IngredientChip.NO_MSG, IngredientChip.from(" no_msg "));
        assertThrows(CustomException.class, () -> IngredientChip.from("NO_GLUTEN"));
    }
}