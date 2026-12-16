package com.example.nutriuniv.domain.product.dto;

import com.example.nutriuniv.domain.link.dto.PurchaseLinkResponse;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator;
import com.example.nutriuniv.domain.grade.entity.Grade;
import com.example.nutriuniv.domain.grade.entity.Nutrient;
import com.example.nutriuniv.domain.product.entity.ProductState;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 제품 결과 (v3 RSLT_002) — GET /products/{id} 와 스캔 결과가 같은 모양을 쓴다.
 * <ul>
 *   <li>goals: 두 목표(감량 · 근육 증가)를 한 번에. 점수가 없는 제품(NO_SCORE 등)이면 빈 배열</li>
 *   <li>nutrients: 성분표 순서. 값이 없으면 value = null · missing = true (0 과 구분)</li>
 *   <li>per100g 의 단계(level)가 좋은 점 · 아쉬운 점을 고른다. basis 가 「100mL」이면 100mL 기준</li>
 *   <li>성분 % · 평가 말 · 아쉬운 점은 dailyBasis 기준 — 내 몸에 맞춘 사람은 내 하루 기준, 그 밖은 1일 기준치(CORE_004 · CORE_008 11-30).
 *       점수는 dailyBasis 와 상관없다</li>
 * </ul>
 */
public record ProductResultResponse(
        Long productId,
        String name,
        @Schema(nullable = true) String brandLine,           // 브랜드, 없으면 「제조 ○○」
        @Schema(nullable = true) String imageUrl,
        @Schema(implementation = ProductState.class) String state,               // NO_SCORE | ANALYZED | PRODUCTION_STOPPED | STOCK_REMAINING | DISCONTINUED
        String stateLabel,
        @Schema(nullable = true) CategoryInfo category,      // 분류가 없으면 null
        @Schema(nullable = true) String patientFoodNote,     // 마시는 환자용 균형영양식이면 「환자용 식품이에요」, 아니면 null (DATA_005)
        @Schema(nullable = true) Serving serving,            // 1회 제공량이 없으면 null
        @Schema(allowableValues = {"100g", "100mL"}) String basis,               // 100g | 100mL
        int kcalBand,               // 감량 점수에 쓴 하루 칼로리 구간
        boolean bodyApplied,        // 저장한 몸 정보로 구간을 정했는가 — 「내 몸에 맞춤」 표시 (아니면 기본 2,000)
        DailyBasis dailyBasis,      // 성분 % · 평가 말 · 아쉬운 점의 기준
        @Schema(nullable = true) String gradeVersion,        // 기준선 버전 — 점수가 없으면 null
        List<GoalResult> goals,
        List<NutrientRow> nutrients,
        PurchaseLinkResponse purchase,
        boolean saved,
        @Schema(nullable = true) String sourceNote
) {

    /**
     * 성분 % · 평가 말 · 아쉬운 점의 기준 (RSLT_005 · CORE_008 11-30).
     * 성분 줄은 「(percentLabel의 n%)」 — 예 「(내 하루 기준의 17%)」, 펼친 성분표 아래 줄은 compareNote.
     */
    public record DailyBasis(
            @Schema(allowableValues = {"DAILY_VALUE", "MY_DAILY"}) String type,   // DAILY_VALUE: 1일 영양성분 기준치 · MY_DAILY: 내 하루 기준
            int kcal,                 // 기준 칼로리 — 1일 기준치는 2,000, 내 하루 기준은 칼로리 구간
            String percentLabel,      // 「1일 기준치」 | 「내 하루 기준」
            String compareNote        // 「1일 영양성분 기준치와 비교했어요」 | 「내 하루 기준(2,500kcal)과 비교했어요」
    ) {}

    public record CategoryInfo(@Schema(nullable = true) String code, String name) {}

    public record Serving(String text, @Schema(nullable = true) BigDecimal amount, @Schema(nullable = true, allowableValues = {"g", "mL"}) String unit) {}

    public record GoalResult(
            @Schema(implementation = GoalType.class) String goal,            // WEIGHT_LOSS | MUSCLE_GAIN
            String goalLabel,
            BigDecimal score,
            @Schema(implementation = Grade.class) String grade,           // A~E
            String label,           // 매우 높음 · 높음 · 중간 · 낮음 · 매우 낮음 (CORE_003)
            String summary,         // 한 줄 해석
            List<Point> goods,
            List<Point> bads,       // 아쉬운 점
            @Schema(nullable = true) String badsEmptyText,   // 아쉬운 점이 없을 때만 「이 목표에서 아쉬운 점이 없어요」
            @Schema(nullable = true) String badsNote,        // 아쉬운 점 칩 아래 작은 글 — 내 몸에 맞춘 사람인데 점수가 낮음 이하이고 내 하루 기준 아쉬운 점이 없어 1일 기준치로 다시 골랐을 때만 「1일 영양성분 기준치로 본 아쉬운 점이에요」
            ProductCard.BetterChoice better, // 더 맞는 제품: TOP(A·B) | AVAILABLE(같은 중분류에 더 높은 점수, count) | NONE | NEXT_RANK(단종 1위 — 다음 순위 count)
            @Schema(nullable = true) Rank rank               // 순위 줄 — 순위가 닫힌 종류(분석 완료 300개 미만)이거나 순위 대상이 아니면 null
    ) {}

    /** 종류 안 순위 줄 「프로틴바·간식 48개 중 12위」 (RSLT_003). 점수가 같으면 같은 순위(1, 1, 3). */
    public record Rank(String categoryName, long total, long rank, String text) {}

    public record Point(@Schema(implementation = Nutrient.class) String nutrient, String text, boolean missing, @Schema(nullable = true) String note) {}

    public record NutrientRow(
            @Schema(implementation = NutrientEvaluator.Fact.class) String nutrient,        // CALORIES · CARBOHYDRATE · SUGAR · DIETARY_FIBER · PROTEIN · FAT · SATURATED_FAT · TRANS_FAT · CHOLESTEROL · SODIUM
            String label,
            @Schema(allowableValues = {"kcal", "g", "mg"}) String unit,
            Amount per100g,
            @Schema(nullable = true) Amount perServing,      // 1회 제공량 값이 없으면 null
            boolean missing,        // 100g 값이 없음 → 화면은 「표시 없음」
            @Schema(nullable = true) Map<String, String> tones   // 목표별 GOOD | BAD | NEUTRAL — 등급에 쓰는 8종만, 점수가 없으면 null
    ) {}

    /** dvPercent: dailyBasis 기준 % — 내 몸에 맞춘 사람은 내 하루 기준의 %. 트랜스지방은 1일 기준치가 없어 1일 기준치일 때만 null. */
    public record Amount(@Schema(nullable = true) BigDecimal value, @Schema(nullable = true) Integer dvPercent, @Schema(nullable = true, implementation = NutrientEvaluator.Level.class) String level, @Schema(nullable = true) String levelLabel) {}
}
