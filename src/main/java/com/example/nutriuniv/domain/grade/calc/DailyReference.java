package com.example.nutriuniv.domain.grade.calc;

import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator.Fact;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.Map;

/**
 * 성분 줄 % · 평가 말 · 아쉬운 점에 쓰는 하루 기준 (v3 RSLT_005 · CORE_004 · CORE_008 11-30). 점수 계산에는 쓰지 않는다.
 * <ul>
 *   <li>STANDARD: 식약처 1일 영양성분 기준치(2,000kcal). 트랜스지방은 기준치가 없다</li>
 *   <li>personal: 내 몸에 맞춘 사람의 「내 하루 기준」 — 2025 한국인 영양소 섭취기준을 성별 · 나이 · 칼로리 구간에 맞춘 값.
 *       탄수화물 · 지방은 표에 없어 1일 기준치 그대로(결과 화면 성분 줄에는 없는 두 줄)</li>
 *   <li>dailyValueWithKcal: 1일 기준치에서 칼로리만 그 사람의 칼로리 구간 — 맞춘 사람의 점수가 낮은데 아쉬운 점이 없을 때 다시 고르는 선</li>
 * </ul>
 */
public record DailyReference(boolean personal, int kcal, Map<Fact, BigDecimal> values) {

    public static final DailyReference STANDARD = dailyValueWithKcal(2000);

    /** 1일 기준치(칼로리만 kcal). */
    public static DailyReference dailyValueWithKcal(int kcal) {
        Map<Fact, BigDecimal> v = new EnumMap<>(Fact.class);
        for (Fact f : Fact.values()) {
            if (f.dailyValue() != null) v.put(f, BigDecimal.valueOf(f.dailyValue()));
        }
        v.put(Fact.CALORIES, BigDecimal.valueOf(kcal));
        return new DailyReference(false, kcal, v);
    }

    /**
     * 내 하루 기준 (CORE_008 「내 하루 기준」 표 · 묶음 48개).
     *
     * @param age 올해 − 출생 연도 (가입은 만 14세부터)
     * @param kcal 칼로리 구간 1,500 / 2,000 / 2,500 / 3,000
     */
    public static DailyReference personal(boolean male, int age, int kcal) {
        Map<Fact, BigDecimal> v = new EnumMap<>(Fact.class);
        BigDecimal k = BigDecimal.valueOf(kcal);
        v.put(Fact.CALORIES, k);
        v.put(Fact.PROTEIN, BigDecimal.valueOf(male ? (age <= 14 ? 60 : age <= 49 ? 65 : 60) : (age <= 29 ? 55 : 50)));
        v.put(Fact.DIETARY_FIBER, BigDecimal.valueOf(male ? (age <= 18 ? 25 : 30) : (age <= 49 ? 20 : 25)));
        v.put(Fact.SUGAR, share(k, "0.20", 4));                                   // 총에너지 20% ÷ 4kcal
        v.put(Fact.SATURATED_FAT, share(k, age <= 18 ? "0.08" : "0.07", 9));       // 19세 이상 7% · 18세 이하 8% ÷ 9kcal
        v.put(Fact.TRANS_FAT, share(k, "0.01", 9));                                // 1% ÷ 9kcal
        v.put(Fact.SODIUM, BigDecimal.valueOf(age <= 64 ? 2300 : age <= 74 ? 1900 : 1800));
        v.put(Fact.CHOLESTEROL, BigDecimal.valueOf(300));
        v.put(Fact.CARBOHYDRATE, BigDecimal.valueOf(Fact.CARBOHYDRATE.dailyValue()));
        v.put(Fact.FAT, BigDecimal.valueOf(Fact.FAT.dailyValue()));
        return new DailyReference(true, kcal, v);
    }

    /** 이 성분의 하루 기준. 없으면(1일 기준치의 트랜스지방) null. */
    public BigDecimal of(Fact f) {
        return values.get(f);
    }

    /** 성분 줄 「(1일 기준치의 n%)」 · 「(내 하루 기준의 n%)」 앞말. */
    public String percentLabel() {
        return personal ? "내 하루 기준" : "1일 기준치";
    }

    /** 펼친 성분표 아래 줄. */
    public String compareNote() {
        return personal ? "내 하루 기준(" + String.format("%,d", kcal) + "kcal)과 비교했어요" : "1일 영양성분 기준치와 비교했어요";
    }

    private static BigDecimal share(BigDecimal kcal, String ratio, int kcalPerGram) {
        return kcal.multiply(new BigDecimal(ratio)).divide(BigDecimal.valueOf(kcalPerGram), 4, RoundingMode.HALF_UP);
    }
}
