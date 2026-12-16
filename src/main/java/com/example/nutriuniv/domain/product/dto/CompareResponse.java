package com.example.nutriuniv.domain.product.dto;

import java.util.List;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * GET /products/compare (v3 COMP_002) — 2~4개를 요청 순서대로. 카드(두 목표 점수 · 등급) + 1회 제공량 + 성분표 10줄.
 * nutrients[].per100g · perServing 의 value 가 null 이면 표시 없음(0 과 구분).
 * 없어진(없는 · 비활성) 제품은 items 에서 빼고 missingIds 로 알려 준다 — 비교함에서 그 제품만 지우면 된다.
 */
public record CompareResponse(
        @Schema(implementation = GoalType.class) String goal,
        int kcalBand,
        ProductResultResponse.DailyBasis dailyBasis,   // 성분 % · 평가 말의 기준 (결과 화면과 같다)
        List<Item> items,
        List<Long> missingIds       // 요청했지만 없어진 제품 ID (없으면 빈 목록)
) {

    public record Item(
            ProductCard product,
            @Schema(nullable = true) ProductResultResponse.CategoryInfo category,   // 중분류 — 「+ 제품 추가」는 담긴 제품의 과반 중분류로 2-2 를 연다. 분류가 없으면 null
            @Schema(nullable = true) ProductResultResponse.Serving serving,      // 1회 제공량이 없으면 null
            @Schema(allowableValues = {"100g", "100mL"}) String basis,                               // 100g | 100mL
            List<ProductResultResponse.NutrientRow> nutrients) {}
}
