package com.example.nutriuniv.domain.grade.calc;

import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator.Fact;
import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator.Judged;
import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator.Level;
import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator.Point;
import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator.Subject;
import com.example.nutriuniv.domain.grade.entity.Nutrient;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** CORE_008 「내 하루 기준」 · CORE_004 11-30 내 몸에 맞춘 사람의 % · 평가 말 · 아쉬운 점. */
class DailyReferenceTest {

    private static final double TRANS = 0.2;

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static Subject sodiumOnly(String mg) {
        Map<Nutrient, BigDecimal> m = new EnumMap<>(Nutrient.class);
        m.put(Nutrient.CALORIES, d("150"));
        m.put(Nutrient.PROTEIN, d("8"));
        m.put(Nutrient.SUGAR, d("6"));
        m.put(Nutrient.SATURATED_FAT, d("1.5"));
        m.put(Nutrient.SODIUM, d(mg));
        return new Subject(m, null, false, false);
    }

    @Test
    void 내_하루_기준은_성별_나이_칼로리_구간으로_정한다() {
        DailyReference man = DailyReference.personal(true, 25, 2500);
        assertEquals(0, d("2500").compareTo(man.of(Fact.CALORIES)));
        assertEquals(0, d("65").compareTo(man.of(Fact.PROTEIN)));
        assertEquals(0, d("30").compareTo(man.of(Fact.DIETARY_FIBER)));
        assertEquals(0, d("125").compareTo(man.of(Fact.SUGAR)));                 // 2500 × 20% ÷ 4
        assertEquals(0, d("19.4444").compareTo(man.of(Fact.SATURATED_FAT)));     // 2500 × 7% ÷ 9
        assertEquals(0, d("2300").compareTo(man.of(Fact.SODIUM)));
        assertEquals(0, d("300").compareTo(man.of(Fact.CHOLESTEROL)));

        DailyReference girl = DailyReference.personal(false, 16, 1500);
        assertEquals(0, d("55").compareTo(girl.of(Fact.PROTEIN)));
        assertEquals(0, d("20").compareTo(girl.of(Fact.DIETARY_FIBER)));
        assertEquals(0, d("13.3333").compareTo(girl.of(Fact.SATURATED_FAT)));    // 18세 이하 8%

        DailyReference elder = DailyReference.personal(true, 70, 2000);
        assertEquals(0, d("60").compareTo(elder.of(Fact.PROTEIN)));
        assertEquals(0, d("1900").compareTo(elder.of(Fact.SODIUM)));
        assertEquals(0, d("25").compareTo(DailyReference.personal(false, 55, 2000).of(Fact.DIETARY_FIBER)));
    }

    @Test
    void 퍼센트와_평가_말은_기준을_따른다() {
        DailyReference man = DailyReference.personal(true, 25, 2500);
        assertEquals(17, NutrientEvaluator.percent(Fact.PROTEIN, d("11.3"), man));          // RSLT_005 예 「내 하루 기준의 17%」
        assertEquals(21, NutrientEvaluator.percent(Fact.PROTEIN, d("11.3"), DailyReference.STANDARD));
        assertEquals(Level.HIGH, NutrientEvaluator.level(Fact.SODIUM, d("450"), TRANS));     // 1일 기준치 22%
        assertEquals(Level.MEDIUM, NutrientEvaluator.level(Fact.SODIUM, d("440"), TRANS, man)); // 내 하루 기준 19%
        // 트랜스지방은 내 하루 기준이 있어 % 로 가른다 (2000 × 1% ÷ 9 = 2.22g)
        DailyReference mid = DailyReference.personal(true, 25, 2000);
        assertEquals(23, NutrientEvaluator.percent(Fact.TRANS_FAT, d("0.5"), mid));
        assertEquals(Level.HIGH, NutrientEvaluator.level(Fact.TRANS_FAT, d("0.5"), TRANS, mid));
        assertNull(NutrientEvaluator.percent(Fact.TRANS_FAT, d("0.5"), DailyReference.STANDARD));
        // 콜레스테롤 100mg 선은 그대로
        assertEquals(Level.HIGH, NutrientEvaluator.level(Fact.CHOLESTEROL, d("100"), TRANS, man));
    }

    @Test
    void 기준_문구() {
        assertEquals("내 하루 기준(2,500kcal)과 비교했어요", DailyReference.personal(true, 25, 2500).compareNote());
        assertEquals("내 하루 기준", DailyReference.personal(true, 25, 2500).percentLabel());
        assertEquals("1일 영양성분 기준치와 비교했어요", DailyReference.STANDARD.compareNote());
        assertEquals("1일 기준치", DailyReference.STANDARD.percentLabel());
        assertFalse(DailyReference.STANDARD.personal());
    }

    @Test
    void 아쉬운_점_선도_내_하루_기준의_20퍼센트다() {
        DailyReference man = DailyReference.personal(true, 25, 2500);
        assertTrue(NutrientEvaluator.evaluate(GoalType.WEIGHT_LOSS, sodiumOnly("450"), TRANS).bads().stream()
                .anyMatch(p -> p.nutrient() == Nutrient.SODIUM));
        assertTrue(NutrientEvaluator.evaluate(GoalType.WEIGHT_LOSS, sodiumOnly("450"), TRANS, man).bads().isEmpty());
        assertTrue(NutrientEvaluator.evaluate(GoalType.WEIGHT_LOSS, sodiumOnly("470"), TRANS, man).bads().stream()
                .anyMatch(p -> p.nutrient() == Nutrient.SODIUM));                                   // 2300 × 20% = 460
    }

    @Test
    void 목록_카드_아쉬운_점_태그도_내_하루_기준을_따른다() {
        DailyReference man = DailyReference.personal(true, 25, 2500);
        Map<Nutrient, BigDecimal> v = sodiumOnly("450").per100g();
        assertTrue(NutrientEvaluator.tags(GoalType.WEIGHT_LOSS, v, null, false).stream()
                .anyMatch(t -> "BAD".equals(t.type())));
        assertTrue(NutrientEvaluator.tags(GoalType.WEIGHT_LOSS, v, null, false, man).stream()
                .noneMatch(t -> "BAD".equals(t.type())));                                             // 카드에는 1일 기준치로 다시 고르지 않는다
        Map<Nutrient, BigDecimal> salty = sodiumOnly("470").per100g();
        assertTrue(NutrientEvaluator.tags(GoalType.WEIGHT_LOSS, salty, null, false, man).stream()
                .anyMatch(t -> "BAD".equals(t.type())));
    }

    @Test
    void 점수가_낮은데_내_하루_기준_아쉬운_점이_없으면_1일_기준치로_다시_고른다() {
        DailyReference man = DailyReference.personal(true, 25, 2500);
        Judged low = NutrientEvaluator.judge(GoalType.WEIGHT_LOSS, sodiumOnly("450"), TRANS, man, true);
        assertTrue(low.badsByDailyValue());
        assertEquals(1, low.evaluation().bads().size());
        Point bad = low.evaluation().bads().get(0);
        assertEquals(Nutrient.SODIUM, bad.nutrient());
        assertEquals(NutrientEvaluator.Tone.BAD, low.evaluation().tones().get(Nutrient.SODIUM));

        Judged notLow = NutrientEvaluator.judge(GoalType.WEIGHT_LOSS, sodiumOnly("450"), TRANS, man, false);
        assertFalse(notLow.badsByDailyValue());
        assertTrue(notLow.evaluation().bads().isEmpty());

        Judged standard = NutrientEvaluator.judge(GoalType.WEIGHT_LOSS, sodiumOnly("450"), TRANS, DailyReference.STANDARD, true);
        assertFalse(standard.badsByDailyValue());                                                  // 1일 기준치면 다시 고를 일이 없다
    }
}
