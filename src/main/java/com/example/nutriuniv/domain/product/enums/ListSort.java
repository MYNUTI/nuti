package com.example.nutriuniv.domain.product.enums;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator.Fact;

/**
 * 검색 · 랭킹 정렬 6가지 (v3 SRCH_001 · SRCH_007 · 정렬 명세 12-07) — 두 화면이 같은 목록 · 같은 순서.
 * <ul>
 *   <li>같은 점수면 이름순. 등급 없음은 맨 뒤</li>
 *   <li>영양소 정렬은 100g(음료 100mL)당 값. 그 값이 없거나 등급이 없으면 맨 뒤, 값이 같으면 점수 → 이름순.
 *       점수를 매기지 않는 카테고리(점수 제외)는 등급이 없어도 다른 카드처럼 값 순서에 둔다(12-19 · SRCH_001)</li>
 *   <li>추천순 · 인기순(바꾸는 날부터)의 묶음: ① 이름 전체 일치 한 칸(검색 pinned · 여기 밖) ② 점수 있고 판매 중
 *       ③ 단종 · 생산 중단(2-4 검색에만 — 랭킹은 처음부터 뺀다) ④ 등급 없음 · 점수 제외 — 이름순, 제품 번호 순</li>
 *   <li>추천순: 추천 값 = 목표 점수/100 × {@link #W_GOAL} + 내 기록 × {@link #W_MINE} + 인기 × {@link #W_POP} (셋 다 0~1).
 *       내 기록 = 합 ÷ (합 + {@link #MINE_K}), 인기 = 행동 합 ÷ (행동 합 + {@link #POP_K}) — 가장 큰 값으로 나누지 않는다.
 *       같으면 점수 → 이름 → 제품 번호</li>
 *   <li>인기순(바꾸는 날 전 · 11-04 임시 규칙): 쿠팡에서 지금 살 수 있는 제품 먼저 → 점수 → 이름 → 제품 번호. 등급 없음은 맨 뒤</li>
 *   <li>인기순(바꾸는 날부터): 묶음 ②, ③ 안에서 인기 행동 합 높은 순 → 점수 → 이름 → 제품 번호. 쿠팡 판매 여부는 쓰지 않는다.
 *       바꾸는 날 = 제품 번호를 실은 첫 행동 이벤트가 들어온 날 + 28일 — 서버가 스스로 찾는다(SortSnapshotService)</li>
 * </ul>
 * 별칭: sm(내 기록 합 s · ProductListQuery 가 붙임) · sp(sort_popularity) — 계산 판이 없으면 붙어도 행이 없어 0.
 * 목록 응답은 {@link #ruleVersion(boolean)}을 sortVersion 으로 같이 준다 — 비중 · 식 · 규칙을 바꿀 때와 인기순 바꾸는 날에 오른다.
 */
public enum ListSort {
    SCORE(null, null, "점수 높은 순"),
    POPULAR(null, null, "인기순"),
    RECOMMENDED(null, null, "추천순"),
    CALORIES_LOW(Fact.CALORIES, "ASC", "칼로리 낮은 순"),
    PROTEIN_HIGH(Fact.PROTEIN, "DESC", "단백질 많은 순"),
    SUGAR_LOW(Fact.SUGAR, "ASC", "당류 적은 순");

    /** 정렬 규칙 판 (sort_version) — 정렬 종류와 상관없이 정수 하나. 12-07 명세 = 1, 인기순 바꾸는 날부터 2. */
    public static final int RULE_VERSION = 1;
    public static final int RULE_VERSION_POPULAR_SWITCHED = 2;

    /** 추천 값 비중 (12-07 「목표 점수 40, 내기록40」 · 인기 20). */
    public static final double W_GOAL = 0.4;
    public static final double W_MINE = 0.4;
    public static final double W_POP = 0.2;
    /** 내 기록 = 합 ÷ (합 + 5) — 잠정값. */
    public static final double MINE_K = 5.0;
    /** 인기 = 행동 합 ÷ (행동 합 + 30) — 잠정값. */
    public static final double POP_K = 30.0;

    /** 2-4 검색 기본 정렬 · 2-2 랭킹 기본 정렬. */
    public static final ListSort SEARCH_DEFAULT = RECOMMENDED;
    public static final ListSort RANKING_DEFAULT = SCORE;

    /** Swagger sort 파라미터 설명 — 검색 · 랭킹이 같이 쓴다(프론트용). */
    public static final String API_DOC = "정렬. 생략하면 검색(/search)은 RECOMMENDED, 랭킹(/rankings)은 SCORE. "
            + "응답의 sort · sortLabel 에 적용된 정렬과 화면 이름(예: 「인기순」), sortVersion 에 정렬 규칙 판이 옵니다. "
            + "search_use · search_result_tap 이벤트에 sortVersion 을 그대로 실어 주세요.\n\n"
            + "- **SCORE** 점수 높은 순 (같으면 이름순)\n"
            + "- **RECOMMENDED** 추천순 — 목표 점수 · 내 기록(최근 30일 행동, 하루 한 번 새벽 계산) · 인기로 매긴 추천 값 순. "
            + "판매 중 → 단종 · 생산 중단(검색만) → 점수 없음 묶음 순서가 먼저. 로그인 안 해도 X-Anonymous-Id 헤더가 있으면 내 기록을 씀\n"
            + "- **POPULAR** 인기순 — 바꾸는 날 전에는 쿠팡에서 살 수 있는 제품 먼저 · 점수 높은 순. "
            + "바꾸는 날(행동 기록이 쌓이기 시작한 날 + 28일)부터는 최근 30일 인기 행동 합 순, 판매 중 → 단종 · 생산 중단(검색만) → 점수 없음 묶음 순서가 먼저\n"
            + "- **CALORIES_LOW** 칼로리 낮은 순 · **PROTEIN_HIGH** 단백질 많은 순 · **SUGAR_LOW** 당류 적은 순 — "
            + "100g(음료 100mL)당 값 기준. 카드 sortValue.text 에 「100g당 단백질 21g」처럼 옴(이 세 정렬에서만). "
            + "카드 태그 첫 줄은 이 값, 둘째 줄은 원래 tags 를 한 줄에 들어가는 만큼(줄일 때는 GOOD 부터 빼고 BAD 는 남김 · 12-18). "
            + "점수를 매기지 않는 카테고리 카드(state=SCORE_EXCLUDED)도 sortValue 가 오고 값 순서에 섞임 — 둘째 줄은 「점수를 매기지 않아요」(12-19)\n\n"
            + "점수 없는 제품과 정렬할 값이 없는 제품은 늘 맨 뒤(영양소 정렬에서 점수 제외 카드는 예외). 이 밖의 값은 400 INVALID_QUERY_PARAM.";

    /** 이어 받기 파라미터 설명 — 검색 · 랭킹이 같이 쓴다(프론트용). */
    public static final String SNAPSHOT_DOC = "다음 페이지(page ≥ 1)를 받을 때 첫 페이지 응답의 snapshotId 를 그대로. "
            + "같은 새벽 계산 판으로 이어 정해 겹치거나 빠지는 제품이 없습니다. 첫 페이지 · 필터 · 종류 · 목표 · 로그인이 바뀌면 보내지 마세요.";
    public static final String SORT_VERSION_DOC = "다음 페이지(page ≥ 1)를 받을 때 첫 페이지 응답의 sortVersion 을 그대로. "
            + "그사이 인기순 바꾸는 날이 되어도 첫 페이지와 같은 규칙으로 이어 정합니다.";

    /** 추천순 · 인기순(바꾸는 날부터) 묶음 — 0 판매 중 점수 있음 · 1 단종 · 생산 중단 · 2 점수 없음. */
    public static final String GROUP = "(CASE WHEN p.is_discontinued THEN 1 WHEN pg.score IS NULL THEN 2 ELSE 0 END)";

    /** 점수를 매기지 않는 카테고리 제품인가 — 영양소 정렬에서 값 순서에 끼운다(12-19 · SRCH_001). */
    static final String SCORE_EXCLUDED = "EXISTS (SELECT 1 FROM categories xc WHERE xc.id = p.category_id AND xc.is_score_excluded)";

    /** 인기 행동 합 (계산 판이 없거나 3명 미만이면 0). */
    static final String POP_SUM = "COALESCE(sp.action_sum, 0)";

    /** 추천 값. 점수가 없으면 NULL — 묶음 ③ · ④ 안에서는 이름순. */
    static final String REC_VALUE = "(" + W_GOAL + " * pg.score / 100.0"
            + " + " + W_MINE + " * COALESCE(sm.s / (sm.s + " + MINE_K + "), 0)"
            + " + " + W_POP + " * " + POP_SUM + " / (" + POP_SUM + " + " + POP_K + "))";

    /** 인기순(바꾸는 날 전) — 쿠팡에서 지금 살 수 있으면 0. 연결 없음 · 판매 상태 확인 못 함은 1. 별칭 cl = coupang_links. */
    static final String COUPANG_FIRST = "(CASE WHEN " + Seller.COUPANG_ON_SALE + " THEN 0 ELSE 1 END)";

    /** 인기순(바꾸는 날부터) 묶음 안 순서 값 — 묶음 ④(점수 없음)는 인기를 보지 않고 이름순. */
    static final String POP_ORDER = "(CASE WHEN pg.score IS NULL AND NOT p.is_discontinued THEN 0 ELSE " + POP_SUM + " END)";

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

    /** 사람마다 순서가 다른가 — 캐시에 두지 않는다. */
    public boolean personal() { return this == RECOMMENDED; }

    /** 새벽 계산 인기(sp)를 붙여야 하나. */
    public boolean usesPopularity(boolean popularSwitched) {
        return this == RECOMMENDED || (this == POPULAR && popularSwitched);
    }

    public static int ruleVersion(boolean popularSwitched) {
        return popularSwitched ? RULE_VERSION_POPULAR_SWITCHED : RULE_VERSION;
    }

    /** ORDER BY 절 (인기순 바꾸는 날 전). */
    public String orderBy() {
        return orderBy(false);
    }

    /** ORDER BY 절. 별칭: p(products) · pn(product_nutrients) · pg(product_grades) · cl(coupang_links) · sm · sp. */
    public String orderBy(boolean popularSwitched) {
        String tail = "pg.score DESC, p.name, p.id";
        return switch (this) {
            case SCORE -> "(pg.score IS NULL), " + tail;
            case POPULAR -> popularSwitched
                    ? GROUP + ", " + POP_ORDER + " DESC, pg.score DESC NULLS LAST, p.name, p.id"
                    : "(pg.score IS NULL), " + COUPANG_FIRST + ", " + tail;
            case RECOMMENDED -> GROUP + ", " + REC_VALUE + " DESC NULLS LAST, pg.score DESC NULLS LAST, p.name, p.id";
            default -> {
                String col = "pn." + column(nutrient);
                // 맨 뒤: 값이 없거나, 등급이 없는데 점수 제외도 아닌 제품. 값이 같으면 점수(점수 제외는 뒤) → 이름
                yield "(" + col + " IS NULL OR (pg.score IS NULL AND NOT " + SCORE_EXCLUDED + ")), "
                        + col + " " + direction + ", pg.score DESC NULLS LAST, p.name, p.id";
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