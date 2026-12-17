package com.example.nutriuniv.domain.ingredient.calc;

import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 원재료 칩을 띄울지 · 순서 (필터 명세 12-11 「칩이 뜨는 조건」 · 「칩 순서」) — 순수 함수. 판단 불가 제품은 어느 쪽에도 세지 않는다.
 * <ul>
 *   <li>「무○○」: 포함 {@value #MIN_COUNT}개 이상 · 포함이 원재료 글 있는 제품의 {@value #MIN_SHARE} 이상 · 미포함 {@value #MIN_COUNT}개 이상</li>
 *   <li>감미료 「포함」 줄: 포함 {@value #MIN_COUNT}개 이상 · 원재료 글 있는 제품의 {@value #MIN_SHARE} 이상</li>
 *   <li>단백질 종류 · 유기농: 포함이 분석 완료 제품의 {@value #HIDE_ABOVE} 를 넘거나 {@value #MIN_COUNT}개 미만이면 숨김. 단백질 종류는 단백질 제품 중분류에서만</li>
 * </ul>
 * 5%는 근거 없이 정한 잠정값 — 출시 뒤 누름 수로 다시 본다.
 */
public final class IngredientChipRules {

    private IngredientChipRules() {}

    public static final int MIN_COUNT = 10;
    public static final double MIN_SHARE = 0.05;
    public static final double HIDE_ABOVE = 0.85;

    /** 한 범위(중분류)의 칩 하나 숫자. analyzed: 순위 대상(분석 완료) 수 · withText: 그중 원재료 글이 있는 수. */
    public record Counts(long analyzed, long withText, long included, long excluded) {}

    public static boolean shown(IngredientChip c, Counts n, boolean proteinCategory) {
        if (!c.enabled()) return false;
        if (c.free()) {
            return n.included() >= MIN_COUNT && n.included() >= MIN_SHARE * n.withText() && n.excluded() >= MIN_COUNT;
        }
        return switch (c.section()) {
            case SWEETENER -> n.included() >= MIN_COUNT && n.included() >= MIN_SHARE * n.withText();
            case PROTEIN -> proteinCategory && notTooCommon(n);
            default -> notTooCommon(n);
        };
    }

    private static boolean notTooCommon(Counts n) {
        return n.included() >= MIN_COUNT && (n.analyzed() == 0 || (double) n.included() / n.analyzed() <= HIDE_ABOVE);
    }

    /**
     * 띄울 칩을 화면 순서로 — 칸 순서(단백질 종류 · 감미료 · 첨가물 · 기름 · 유기농), 감미료는 「미포함」 줄 다음 「포함」 줄.
     * 감미료 「미포함」 줄은 무감미료 · 무설탕을 맨 앞에 고정하고, 나머지는 그 범위에서 그 원료가 든 제품이 많은 순(같으면 선언 순서).
     */
    public static List<IngredientChip> order(Collection<IngredientChip> shown, Map<IngredientChip, Long> included) {
        List<IngredientChip> out = new ArrayList<>(shown);
        out.sort(Comparator.<IngredientChip>comparingInt(c -> c.section().ordinal())
                .thenComparingInt(c -> c.row() == IngredientChip.Row.FREE ? 0 : 1)
                .thenComparingInt(IngredientChipRules::pinned)
                .thenComparing(c -> -included.getOrDefault(c, 0L))
                .thenComparingInt(Enum::ordinal));
        return out;
    }

    private static int pinned(IngredientChip c) {
        int i = IngredientChip.PINNED_FIRST.indexOf(c);
        return i < 0 ? Integer.MAX_VALUE : i;
    }
}