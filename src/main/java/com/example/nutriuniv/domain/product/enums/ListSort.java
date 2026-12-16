package com.example.nutriuniv.domain.product.enums;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.domain.grade.calc.NutrientEvaluator.Fact;

/**
 * 검색 · 랭킹 정렬 6가지 (v3 SRCH_001 · SRCH_007) — 두 화면이 같은 목록 · 같은 순서.
 * <ul>
 *   <li>같은 점수면 이름순. 등급 없음은 맨 뒤</li>
 *   <li>영양소 정렬은 100g(음료 100mL)당 값. 그 값이 없거나 등급이 없으면 맨 뒤, 값이 같으면 점수 → 이름순</li>
 *   <li>인기순: 조회수 + 저장 수 × {@link #SAVE_WEIGHT}. 같으면 점수 → 이름순.
 *       저장 수는 products.save_count — SaveCountRefresher 가 10분마다 저장 표에서 다시 센다(요청마다 세면 느리다)</li>
 *   <li>추천순: 점수 + 내가 보거나 저장한 제품의 중분류 · 브랜드 비중만큼 가산. 같으면 인기 → 점수 → 이름순.
 *       본 · 저장한 기록이 없으면(또는 기기 ID 도 없으면) 인기순과 같다 — ProductListQuery 가 바꿔 부른다</li>
 * </ul>
 */
public enum ListSort {
    SCORE(null, null, "점수 높은 순"),
    POPULAR(null, null, "인기순"),
    RECOMMENDED(null, null, "추천순"),
    CALORIES_LOW(Fact.CALORIES, "ASC", "칼로리 낮은 순"),
    PROTEIN_HIGH(Fact.PROTEIN, "DESC", "단백질 많은 순"),
    SUGAR_LOW(Fact.SUGAR, "ASC", "당류 적은 순");

    /** 인기 점수에서 저장 1건 = 조회 몇 번. */
    public static final int SAVE_WEIGHT = 3;
    /** 추천 가산점 — 내 기록에서 그 중분류 비중(0~1) × 이 값. 점수는 0~100. */
    public static final int REC_CATEGORY_BOOST = 30;
    /** 추천 가산점 — 내 기록에서 그 브랜드 비중(0~1) × 이 값. */
    public static final int REC_BRAND_BOOST = 15;

    /** Swagger sort 파라미터 설명 — 검색 · 랭킹이 같이 쓴다(프론트용). */
    public static final String API_DOC = "정렬. 생략하면 SCORE. 응답의 sort · sortLabel 에 적용된 정렬과 화면 이름(예: 「인기순」)이 옵니다.\n\n"
            + "- **SCORE** 점수 높은 순 (같으면 이름순)\n"
            + "- **POPULAR** 인기순 — 조회수 + 저장 수×3. 저장 수는 10분마다 반영\n"
            + "- **RECOMMENDED** 추천순 — 최근 90일에 보거나 저장한 제품과 같은 종류 · 브랜드를 위로 올림. "
            + "로그인 안 해도 X-Anonymous-Id 헤더가 있으면 적용. 기록이 없으면 인기순과 같은 순서(sort 는 그대로 RECOMMENDED)\n"
            + "- **CALORIES_LOW** 칼로리 낮은 순 · **PROTEIN_HIGH** 단백질 많은 순 · **SUGAR_LOW** 당류 적은 순 — "
            + "100g(음료 100mL)당 값 기준. 카드 sortValue.text 에 「100g당 단백질 21g」처럼 옴(이 세 정렬에서만 — 카드 태그 자리에 tags 대신 이 값 하나)\n\n"
            + "점수 없는 제품과 정렬할 값이 없는 제품은 늘 맨 뒤. 이 밖의 값은 400 INVALID_QUERY_PARAM.";

    /** 인기 점수. */
    static final String POPULARITY = "(p.view_count + " + SAVE_WEIGHT + " * p.save_count)";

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

    /**
     * ORDER BY 절. 별칭: p(products) · pn(product_nutrients) · pg(product_grades) · cl(coupang_links)
     * · rcc · rcb(내 기록의 중분류 · 브랜드 비중).
     */
    public String orderBy() {
        String tail = "pg.score DESC, p.name, p.id";
        return switch (this) {
            case SCORE -> "(pg.score IS NULL), " + tail;
            case POPULAR -> "(pg.score IS NULL), " + POPULARITY + " DESC, " + tail;
            case RECOMMENDED -> "(pg.score IS NULL), (pg.score"
                    + " + " + REC_CATEGORY_BOOST + " * COALESCE(rcc.share, 0)"
                    + " + " + REC_BRAND_BOOST + " * COALESCE(rcb.share, 0)) DESC, "
                    + POPULARITY + " DESC, " + tail;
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

    public static ListSort from(String raw) {
        if (raw == null || raw.isBlank()) return SCORE;
        try {
            return valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM,
                    "sort는 SCORE·POPULAR·RECOMMENDED·CALORIES_LOW·PROTEIN_HIGH·SUGAR_LOW 중 하나여야 합니다.");
        }
    }
}