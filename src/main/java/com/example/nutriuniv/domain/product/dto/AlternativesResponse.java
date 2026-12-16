package com.example.nutriuniv.domain.product.dto;

import java.math.BigDecimal;
import java.util.List;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.grade.entity.Nutrient;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * GET /products/{id}/alternatives (v3 COMP_001) — 같은 중분류에서 goal 점수가 더 높은 제품, 점수 높은 순.
 * 지금 제품이 단종 · 생산 중단이고 더 높은 제품이 없으면 같은 중분류 다음 순위 제품(점수가 낮아도)을 점수 높은 순으로 · nextRank = true (RSLT_010).
 * diffs: 후보 − 지금 제품, 100g(음료 100mL)당 성분 2개 — 목표 기준으로 가장 나아진 두 성분.
 */
public record AlternativesResponse(
        ProductCard current,
        @Schema(implementation = GoalType.class) String goal,
        int kcalBand,
        long total,
        int page,
        int size,
        boolean hasNext,
        boolean nextRank,           // true: 지금 제품이 단종이고 같은 종류 1위라 점수가 더 높은 제품 대신 다음 순위 제품을 보임 (RSLT_010)
        List<Alternative> items
) {

    public record Alternative(ProductCard product, List<Diff> diffs) {}

    /** text 예: 「칼로리 −29kcal」「당류 −2.8g」. */
    public record Diff(@Schema(implementation = Nutrient.class) String nutrient, String label, @Schema(allowableValues = {"kcal", "g", "mg"}) String unit, BigDecimal diff, String text) {}
}
