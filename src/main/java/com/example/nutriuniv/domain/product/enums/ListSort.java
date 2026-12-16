package com.example.nutriuniv.domain.product.enums;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator.Fact;

/**
 * 검색 · 랭킹 정렬 6가지 (v3 SRCH_001 · SRCH_007 · 정렬 명세 12-07) — 두 화면이 같은 목록 · 같은 순서.
 * <ul>
 *   <li>같은 점수면 이름순. 등급 없음은 맨 뒤</li>
 *   <li>영양소 정렬은 100g(음료 100mL)당 값. 그 값이 없거나 등급이 없으면 맨 뒤, 값이 같으면 점수 → 이름순</li>
 *   <li>추천순 · 인기순(바꾸는 날부터)의 묶음: ① 이름 전체 일치 한 칸(검색 pinned · 여기 밖) ② 점수 있고 판매 중
 *       ③ 단종 · 생산 중단(2-4 검색에만 — 랭킹은 처음부터 뺀다) ④ 등급 없음 · 점수 제외 — 이름순, 제품 번호 순</li>
 *   <li>추천순: 추천 값 = 목표 점수 × {@link #W_GOAL} + 내 기록 × {@link #W_MINE} + 인기 × {@link #W_POP} (셋 다 0~1).
 *       내 기록 · 인기는 새벽 계산(2단계)이 생기기 전까지 0 — 명세 「못 구한 값은 0으로 두고 나머지로 정한다」.
 *       같으면 점수 → 이름 → 제품 번호</li>
 *   <li>인기순(바꾸는 날 전 · 11-04 임시 규칙): 쿠팡에서 지금 살 수 있는 제품 먼저 → 점수 → 이름 → 제품 번호. 등급 없음은 맨 뒤</li>
 * </ul>
 * 목록 응답은 {@link #RULE_VERSION}을 sortVersion 으로 같이 준다 — 비중 · 식 · 규칙을 바꿀 때와 인기순 바꾸는 날에 1씩 올린다.
 */
public enum ListSort {
    SCORE(null, null, "점수 높은 순"),
    POPULAR(null, null, "인기순"),
    RECOMMENDED(null, null, "추천순"),
    CALORIES_LOW(Fact.CALORIES, "ASC", "칼로리 낮은 순"),
    PROTEIN_HIGH(Fact.PROTEIN, "DESC", "단백질 많은 순"),
    SUGAR_LOW(Fact.SUGAR, "ASC", "당류 적은 순");

    /** 정렬 규칙 판 (sort_version) — 정렬 종류와 상관없이 정수 하나. 12-07 명세 = 1. */
    public static final int RULE_VERSION = 1;

    /** 추천 값 비중 (12-07 「목표 점수 40, 내기록40」 · 인기 20). */
    public static final double W_GOAL = 0.4;
    public static final double W_MINE = 0.4;
    public static final double W_POP = 0.2;

    /** 2-4 검색 기본 정렬 · 2-2 랭킹 기본 정렬. */
    public static final ListSort SEARCH_DEFAULT = RECOMMENDED;
    public static final ListSort RANKING_DEFAULT = SCORE;

    /** Swagger sort 파라미터 설명 — 검색 · 랭킹이 같이 쓴다(프론트용). */
    public static final String API_DOC = "정렬. 생략하면 검색(/search)은 RECOMMENDED, 랭킹(/rankings)은 SCORE. "
            + "응답의 sort · sortLabel 에 적용된 정렬과 화면 이름(예: 「인기순」), sortVersion 에 정렬 규칙 판(지금 1)이 옵니다. "
            + "search_use · search_result_tap 이벤트에 sortVersion 을 그대로 실어 주세요.\n\n"
            + "- **SCORE** 점수 높은 순 (같으면 이름순)\n"
            + "- **RECOMMENDED** 추천순 — 목표 점수 · 내 기록 · 인기로 매긴 추천 값 순. "
            + "판매 중 → 단종 · 생산 중단(검색만) → 점수 없음 묶음 순서가 먼저\n"
            + "- **POPULAR** 인기순 — 지금은 쿠팡에서 살 수 있는 제품 먼저, 그 안에서 점수 높은 순\n"
            + "- **CALORIES_LOW** 칼로리 낮은 순 · **PROTEIN_HIGH** 단백질 많은 순 · **SUGAR_LOW** 당류 적은 순 — "
            + "100g(음료 100mL)당 값 기준. 카드 sortValue.text 에 「단백질 21g · 100g당」처럼 옴(이 세 정렬에서만)\n\n"
            + "점수 없는 제품과 정렬할 값이 없는 제품은 늘 맨 뒤. 이 밖의 값은 400 INVALID_QUERY_PARAM.";

    /** 추천순 묶음 — 0 판매 중 점수 있음 · 1 단종 · 생산 중단 · 2 점수 없음. */
    static final String GROUP = "(CASE WHEN p.is_discontinued THEN 1 WHEN pg.score IS NULL THEN 2 ELSE 0 END)";

    /**
     * 추천 값. 목표 점수(0~100)를 100으로 나눠 0~1.
     * 2단계: + W_MINE × 내 기록 + W_POP × 인기 (새벽 계산 표를 붙인 뒤).
     */
    static final String REC_VALUE = "(" + W_GOAL + " * pg.score / 100.0)";

    /** 인기순(바꾸는 날 전) — 쿠팡에서 지금 살 수 있으면 0. 연결 없음 · 판매 상태 확인 못 함은 1. 별칭 cl = coupang_links. */
    static final String COUPANG_FIRST = "(CASE WHEN " + Seller.COUPANG_ON_SALE + " THEN 0 ELSE 1 END)";

    private final Fact nutrient;
    private final String direction;
    private final String label;

    ListSort(Fact nutrient, String direction, String label) {
        this.nutrient = nutrient;
        this.direction = direction;
        this.label = label;
    }

    public Fact nutrient() { return nutrient; }
    public String label() { return label; }

    /** 영양소 정렬인가 — 카드 태그 한 줄을 그 값으로 바꾼다. */
    public boolean byNutrient() { return nutrient != null; }

    /** 사람마다 순서가 다른가 — 캐시에 두지 않는다. 추천순은 2단계에서 내 기록이 붙는다. */
    public boolean personal() { return this == RECOMMENDED; }

    /** ORDER BY 절. 별칭: p(products) · pn(product_nutrients) · pg(product_grades) · cl(coupang_links). */
    public String orderBy() {
        String tail = "pg.score DESC, p.name, p.id";
        return switch (this) {
            case SCORE -> "(pg.score IS NULL), " + tail;
            case POPULAR -> "(pg.score IS NULL), " + COUPANG_FIRST + ", " + tail;
            case RECOMMENDED -> GROUP + ", " + REC_VALUE + " DESC NULLS LAST, pg.score DESC NULLS LAST, p.name, p.id";
            default -> {
                String col = "pn." + column(nutrient);
                yield "(pg.score IS NULL OR " + col + " IS NULL), " + col + " " + direction + ", " + tail;
            }
        };
    }

    static String column(Fact f) {
        return switch (f) {
            case CALORIES -> "calories_per_100g";
            case PROTEIN -> "protein_per_100g";
            case SUGAR -> "sugar_per_100g";
            default -> throw new IllegalArgumentException(f.name());
        };
    }

    /** 비어 있으면 SCORE (랭킹 기본). */
    public static ListSort from(String raw) {
        return from(raw, RANKING_DEFAULT);
    }

    /** 비어 있으면 fallback — 화면마다 기본 정렬이 다르다(2-4 추천순 · 2-2 점수 높은 순). */
    public static ListSort from(String raw, ListSort fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM,
                    "sort는 SCORE·POPULAR·RECOMMENDED·CALORIES_LOW·PROTEIN_HIGH·SUGAR_LOW 중 하나여야 합니다.");
        }
    }
}