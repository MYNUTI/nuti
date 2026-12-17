package com.example.nutriuniv.domain.ingredient.calc;

import com.example.nutriuniv.domain.ingredient.calc.IngredientChipRules.Counts;
import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.example.nutriuniv.domain.ingredient.enums.IngredientChip.*;
import static org.junit.jupiter.api.Assertions.*;

class IngredientChipRulesTest {

    @Test
    void 무_칩은_포함_10개_5퍼센트_미포함_10개를_모두_채울_때() {
        assertTrue(IngredientChipRules.shown(NO_MSG, new Counts(1000, 400, 20, 50), false));
        assertFalse(IngredientChipRules.shown(NO_MSG, new Counts(1000, 400, 9, 50), false), "포함 10개 미만");
        assertFalse(IngredientChipRules.shown(NO_MSG, new Counts(1000, 400, 19, 50), false), "포함이 5% 미만(20개)");
        assertFalse(IngredientChipRules.shown(NO_MSG, new Counts(1000, 400, 20, 9), false), "미포함 10개 미만");
    }

    @Test
    void 포함_줄_칩은_포함_10개와_5퍼센트만() {
        assertTrue(IngredientChipRules.shown(ALLULOSE, new Counts(800, 700, 105, 0), false));
        assertFalse(IngredientChipRules.shown(ALLULOSE, new Counts(800, 700, 30, 600), false));
    }

    @Test
    void 단백질_종류는_단백질_제품에서만_유기농은_어디서나_85퍼센트_10개_규칙() {
        Counts n = new Counts(1000, 900, 400, 0);
        assertTrue(IngredientChipRules.shown(WHEY, n, true));
        assertFalse(IngredientChipRules.shown(WHEY, n, false));
        assertFalse(IngredientChipRules.shown(WHEY, new Counts(1000, 900, 860, 0), true), "85% 초과");
        assertTrue(IngredientChipRules.shown(ORGANIC, new Counts(1000, 0, 10, 0), false), "유기농은 원재료 글과 상관없다");
        assertFalse(IngredientChipRules.shown(ORGANIC, new Counts(1000, 0, 9, 0), false));
    }

    @Test
    void 순서는_칸_줄_고정_든_제품_많은_순() {
        List<IngredientChip> shown = List.of(ORGANIC, NO_MSG, STEVIA, NO_MALTITOL, NO_SUGAR, NO_SWEETENER, NO_ERYTHRITOL, NO_PALM_OIL,
                NO_PRESERVATIVE, WHEY, ALLULOSE);
        Map<IngredientChip, Long> inc = Map.of(NO_MALTITOL, 50L, NO_ERYTHRITOL, 80L, NO_SUGAR, 1L, NO_SWEETENER, 2L,
                STEVIA, 10L, ALLULOSE, 105L, NO_MSG, 5L, NO_PRESERVATIVE, 9L);
        assertEquals(List.of(WHEY, NO_SWEETENER, NO_SUGAR, NO_ERYTHRITOL, NO_MALTITOL, ALLULOSE, STEVIA,
                NO_PRESERVATIVE, NO_MSG, NO_PALM_OIL, ORGANIC), IngredientChipRules.order(shown, inc));
    }
}