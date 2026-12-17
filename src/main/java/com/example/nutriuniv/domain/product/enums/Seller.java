package com.example.nutriuniv.domain.product.enums;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;

/**
 * 판매처 7곳 (v3 SRCH_008 · SRCH_006) — 필터 탭과 홈 「판매처별로 보기」가 같은 목록 · 순서.
 * <ul>
 *   <li>쿠팡: 쿠팡 상품 연결로 지금 살 수 있는 제품</li>
 *   <li>올리브영 · 컬리: 그 판매처에서 수집한 제품(products.source) — 다른 출처로 들어온 같은 제품은 들지 않는다</li>
 *   <li>편의점 4곳: 판매처 자료가 들어오면 sql 을 바꾼다(그 전까지 0개)</li>
 * </ul>
 */
public enum Seller {
    COUPANG("쿠팡", true),
    CU("CU", false),
    GS25("GS25", false),
    SEVEN_ELEVEN("세븐일레븐", false),
    EMART24("이마트24", false),
    OLIVE_YOUNG("올리브영", true),
    KURLY("컬리", true);

    private final String label;
    private final boolean available;

    Seller(String label, boolean available) {
        this.label = label;
        this.available = available;
    }

    public String label() { return label; }

    /** 판매처 자료가 붙어 있는가. false 면 거르면 0개. */
    public boolean available() { return available; }

    /** 수집 출처(products.source)로 거르는 판매처인가 — 대상이 작아(전체의 2~3%) 출처 제품을 먼저 모으는 쿼리를 쓴다. */
    public boolean bySource() { return this == OLIVE_YOUNG || this == KURLY; }

    /** 쿠팡에서 지금 살 수 있는 연결 — 판매 상태를 확인 못 한 연결은 뺀다(품절과 같게 · DATA_006). 별칭 cl = coupang_links. */
    public static final String COUPANG_ON_SALE = "(cl.link_status = 'LINKED' AND COALESCE(cl.affiliate_url, '') <> ''"
            + " AND COALESCE(cl.missed_refreshes, 0) < " + com.example.nutriuniv.domain.coupang.entity.CoupangLink.SALE_UNKNOWN_AFTER + ")";

    /** 수집 출처(products.source) 값 — 적재 CSV 의 source 열 그대로. */
    static final String SOURCE_OLIVE_YOUNG = "oliveyoung";
    static final String SOURCE_KURLY = "kurly";

    /** WHERE 조각 (별칭 p = products · cl = coupang_links). */
    public String sql() {
        return switch (this) {
            case COUPANG -> COUPANG_ON_SALE;
            case OLIVE_YOUNG -> "p.source = '" + SOURCE_OLIVE_YOUNG + "'";
            case KURLY -> "p.source = '" + SOURCE_KURLY + "'";
            default -> "FALSE";
        };
    }

    public static Seller from(String raw) {
        try {
            return valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM,
                    "sellers는 COUPANG·CU·GS25·SEVEN_ELEVEN·EMART24·OLIVE_YOUNG·KURLY 중에서 고릅니다.");
        }
    }
}