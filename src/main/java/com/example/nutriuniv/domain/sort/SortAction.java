package com.example.nutriuniv.domain.sort;

/**
 * 추천순 · 인기순이 세는 행동 4가지 (정렬 명세 12-07) — 행동 무게(가중치)와 sort_actions.action 값.
 * <ul>
 *   <li>SAVE 즐겨찾기 4 — user_favorites 의 지금 상태(풀린 즐겨찾기는 세지 않는다)</li>
 *   <li>COUPANG 쿠팡에서 보기 3 — app_events purchase_link_tap</li>
 *   <li>COMPARE 비교함 담기 2 — app_events compare_add (removed = true 는 빼기라 세지 않는다)</li>
 *   <li>VIEW 결과 열기 1 — app_events result_view, view_id 마다 가장 큰 dwell_ms 가 3000 이상인 것</li>
 * </ul>
 */
public enum SortAction {
    SAVE(4),
    COUPANG(3),
    COMPARE(2),
    VIEW(1);

    /** 한 사람이 한 제품에 주는 인기 몫의 상한 — 네 행동 무게의 합. */
    public static final int MAX_PER_PERSON = 10;

    private final int weight;

    SortAction(int weight) {
        this.weight = weight;
    }

    public int weight() {
        return weight;
    }

    /** SQL CASE 식 — col 은 action 컬럼. */
    public static String weightSql(String col) {
        StringBuilder sb = new StringBuilder("(CASE ").append(col);
        for (SortAction a : values()) {
            sb.append(" WHEN '").append(a.name()).append("' THEN ").append(a.weight);
        }
        return sb.append(" ELSE 0 END)").toString();
    }
}