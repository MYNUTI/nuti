package com.example.nutriuniv.domain.product.repository;

import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import com.example.nutriuniv.domain.ingredient.service.IngredientFlagService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.example.nutriuniv.domain.ingredient.enums.IngredientChip.*;
import static org.junit.jupiter.api.Assertions.*;

/** 원재료 탭 SQL (필터 명세 12-11) — 「무○○」끼리 AND, 포함 줄 · 단백질 칸 안 OR, 넓은 범위는 칩이 뜨는 중분류만. */
class IngredientFilterSqlTest {

    @Test
    void 무_칩끼리는_모두_미포함() {
        String sql = ProductListQuery.ingredientSql(List.of(NO_MSG, NO_SUGAR), null);
        int m = NO_MSG.mask() | NO_SUGAR.mask();
        assertTrue(sql.contains("(pif.excluded_mask & " + m + ") = " + m), sql);
        assertFalse(sql.contains("included_mask"));
        assertFalse(sql.contains("category_id"), "칩 범위는 중분류 제한이 없다");
    }

    @Test
    void 포함_줄과_단백질_칸은_칸_안에서_또는_칸끼리_그리고() {
        String sql = ProductListQuery.ingredientSql(List.of(STEVIA, ALLULOSE, WHEY, PEA_PROTEIN, NO_MALTITOL), null);
        int sweet = STEVIA.mask() | ALLULOSE.mask();
        int protein = WHEY.mask() | PEA_PROTEIN.mask();
        assertTrue(sql.contains("(pif.included_mask & " + sweet + ") <> 0"), sql);
        assertTrue(sql.contains("(pif.included_mask & " + protein + ") <> 0"), sql);
        assertTrue(sql.contains("(pif.excluded_mask & " + NO_MALTITOL.mask() + ") = " + NO_MALTITOL.mask()), sql);
    }

    @Test
    void 넓은_범위는_고른_칩마다_그_칩이_뜨는_중분류만() {
        IngredientFlagService.Index index = new IngredientFlagService.Index(Map.of(),
                Map.of(NO_MSG, List.of(11L, 12L)));
        String sql = ProductListQuery.ingredientSql(List.of(NO_MSG, NO_SUGAR), index);
        assertTrue(sql.contains("p.category_id IN (11,12)"), sql);
        assertTrue(sql.contains(" AND FALSE"), "무설탕이 뜨는 중분류가 없으면 0개");
    }

    @Test
    void 범위_종류() {
        assertTrue(ProductListQuery.Scope.all().wide());
        assertTrue(ProductListQuery.Scope.major(1).wide());
        assertFalse(ProductListQuery.Scope.chip(1).wide());
        assertFalse(ProductListQuery.Scope.sameCategory(1).wide());
        assertTrue(ProductListQuery.Scope.all().and("TRUE", List.of()).wide());
    }

    @Test
    void 필터는_원재료까지_보아_비었는지_정한다() {
        assertTrue(ProductListQuery.Filters.NONE.isEmpty());
        assertFalse(new ProductListQuery.Filters(null, null, null, List.of(IngredientChip.ORGANIC)).isEmpty());
        assertEquals(ProductListQuery.Filters.NONE, new ProductListQuery.Filters(null, null, null));
    }
}