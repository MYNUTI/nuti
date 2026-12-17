package com.example.nutriuniv.domain.ingredient.enums;

/**
 * 제품 × 원재료 칩 판정 셋 (필터 명세 12-11).
 * <ul>
 *   <li>INCLUDED 포함: 원재료 글에 그 원료 이름이 있다 — 다른 곳이 불분명해도 포함</li>
 *   <li>UNKNOWN 판단 불가: 포함은 아니고 들어갔는지 알 수 없다(원재료가 빠짐없이 적히지 않았거나, 용도명만 적혔다)</li>
 *   <li>EXCLUDED 미포함: 원재료가 빠짐없이 적혔고 포함도 판단 불가도 아니다</li>
 * </ul>
 * 「무○○」 칩은 EXCLUDED 만, 「포함」 칩은 INCLUDED 만 보인다. UNKNOWN 은 칩을 띄울지 셀 때 어느 쪽에도 넣지 않는다.
 */
public enum Verdict {
    INCLUDED, UNKNOWN, EXCLUDED;

    /** 포함이면 포함, 아니면 빠짐없이 적혔고 용도명으로 모르는 게 없을 때만 미포함. */
    public static Verdict of(boolean included, boolean complete, boolean unknownByUse) {
        if (included) return INCLUDED;
        return complete && !unknownByUse ? EXCLUDED : UNKNOWN;
    }
}