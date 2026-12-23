package com.example.nutriuniv.domain.product.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.grade.entity.Grade;
import com.example.nutriuniv.domain.product.entity.ProductState;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 목록 카드 한 장 (v3 SRCH_001 · SRCH_007 · RTN_001 · COMP_006) — 검색 · 랭킹 · 기록 · 즐겨찾기 · 더 맞는 제품이 같은 모양.
 * <ul>
 *   <li>goals: 두 목표의 점수 · 등급. 점수가 없는 제품은 빈 배열(카드는 「점수 없음」)</li>
 *   <li>tags: 요청한 목표 기준 카드 태그 글(최대 3개 · 좋은 점 먼저, 아쉬운 점 1개는 맨 뒤 · SRCH_001)</li>
 *   <li>tagDetails: tags 와 같은 순서로 태그마다 GOOD(좋은 점) | BAD(아쉬운 점)</li>
 *   <li>sortValue: 영양소 정렬일 때만 — 카드 태그 첫 줄은 이 값(「100g당 단백질 21g」), 둘째 줄은 원래 tags 를 한 줄에 들어가는 만큼
 *       (줄일 때는 GOOD 부터 빼고 BAD 는 남김 · 12-18). 점수를 매기지 않는 카테고리 카드도 이 값이 온다 — 둘째 줄은 「점수를 매기지 않아요」(12-19)
 *       (SRCH_001 · SRCH_007 · 피그마 2-2 점수 순위(단백질 많은 순))</li>
 *   <li>better: 그 목표에서 같은 중분류에 더 맞는 제품이 있는지 (기록 · 즐겨찾기 · 결과에서만)</li>
 * </ul>
 */
public record ProductCard(
        Long productId,
        String name,
        @Schema(nullable = true) String brandLine,
        @Schema(nullable = true) String imageUrl,
        @Schema(implementation = ProductState.class) String state,
        String stateLabel,
        List<GoalGrade> goals,
        List<String> tags,
        List<Tag> tagDetails,
        @Schema(nullable = true, description = "영양소 정렬일 때만. 카드 태그 첫 줄 = text, 둘째 줄 = 원래 tags(한 줄 분량 · BAD 는 남김). 점수 제외 카드도 옴")
        @JsonInclude(JsonInclude.Include.NON_NULL) SortValue sortValue,
        @Schema(nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL) BetterChoice better,
        boolean saved
) {

    public record GoalGrade(@Schema(implementation = GoalType.class) String goal, BigDecimal score, @Schema(implementation = Grade.class) String grade, String label) {}

    /** 카드 태그 한 개 — type: GOOD | BAD. */
    public record Tag(String text, @Schema(allowableValues = {"GOOD", "BAD"}) String type) {}

    public record SortValue(@Schema(allowableValues = {"CALORIES", "PROTEIN", "SUGAR"}) String nutrient, BigDecimal value, @Schema(allowableValues = {"kcal", "g"}) String unit, @Schema(allowableValues = {"100g", "100mL"}) String basis, String text) {}

    /**
     * TOP: 이미 A · B / AVAILABLE: 더 맞는 제품 count 개 / NONE: C~E 인데 후보 0개(단종이면 다음 순위도 0개) /
     * NEXT_RANK: 단종 제품이 같은 종류 1위라 다음 순위 제품 count 개를 대신 보임(결과 화면 · 더 맞는 제품 목록만 · RSLT_010).
     * 점수가 없으면 카드에 없다.
     */
    public record BetterChoice(@Schema(allowableValues = {"TOP", "AVAILABLE", "NONE", "NEXT_RANK"}) String status, long count) {}

    public ProductCard withBetter(BetterChoice b) {
        return new ProductCard(productId, name, brandLine, imageUrl, state, stateLabel, goals, tags, tagDetails, sortValue, b, saved);
    }

    /** 그 목표의 점수 · 등급 (없으면 null). */
    public GoalGrade grade(String goal) {
        return goals.stream().filter(g -> g.goal().equals(goal)).findFirst().orElse(null);
    }
}
