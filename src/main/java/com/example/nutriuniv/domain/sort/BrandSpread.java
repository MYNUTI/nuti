package com.example.nutriuniv.domain.sort;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 추천순 첫 화면 브랜드 나누기 (정렬 명세 12-07 「추천순의 첫 12개를 채울 때」 · 우리가 더한 규칙) — 순수 함수.
 * <ul>
 *   <li>첫 {@link #SLOTS}칸 중 묶음 ②(점수 있고 판매 중) 칸을 위에서부터 채우며, 같은 브랜드가 이미 {@link #PER_BRAND}칸이면
 *       그 브랜드의 다음 제품은 건너뛰고 다음 제품을 넣는다. 건너뛴 제품은 13번째부터 원래 순서로 놓는다</li>
 *   <li>묶음 ③ · ④의 자리는 바꾸지 않는다 — ② 가 끝나 ③ · ④ 가 시작되는데 칸이 남으면, 건너뛴 ② 제품으로 먼저 채운다
 *       (넣을 다른 브랜드 제품이 없으면 남는 칸은 건너뛴 제품으로 원래 순서대로)</li>
 *   <li>브랜드 값이 없는 제품은 브랜드 수에 넣지 않는다(빈 값끼리 한 브랜드로 세면 3칸에서 막힌다 · 12-07).
 *       ① 이름 전체 일치 칸은 목록 밖(검색 pinned)이라 세지 않는다</li>
 * </ul>
 */
public final class BrandSpread {

    public static final int SLOTS = 12;
    public static final int PER_BRAND = 3;

    /** 목록 한 줄 — group 0 = 묶음 ②(점수 있고 판매 중), 1 = ③, 2 = ④ (ListSort.GROUP). brandId 는 없으면 null. */
    public record Row(long id, Long brandId, int group) {}

    private BrandSpread() {}

    /** rows(원래 순서)를 다시 놓은 id 목록. 길이는 rows 와 같고, 바뀌는 것은 앞부분뿐이다. */
    public static List<Long> arrange(List<Row> rows) {
        return arrange(rows, SLOTS, PER_BRAND);
    }

    static List<Long> arrange(List<Row> rows, int slots, int perBrand) {
        List<Long> head = new ArrayList<>(slots);
        Deque<Row> skipped = new ArrayDeque<>();
        Map<Long, Integer> used = new HashMap<>();
        int i = 0;
        while (head.size() < slots && i < rows.size()) {
            Row r = rows.get(i);
            if (r.group() != 0) {
                // ② 가 끝났다 — 남는 칸은 건너뛴 ② 제품으로 먼저 채우고, ③ · ④ 는 그 뒤 원래 자리
                while (head.size() < slots && !skipped.isEmpty()) head.add(skipped.poll().id());
                if (head.size() >= slots) break;
                head.add(r.id());
                i++;
                continue;
            }
            if (r.brandId() != null && used.getOrDefault(r.brandId(), 0) >= perBrand) {
                skipped.add(r);
            } else {
                head.add(r.id());
                if (r.brandId() != null) used.merge(r.brandId(), 1, Integer::sum);
            }
            i++;
        }
        // 목록이 칸보다 짧아 다 돌았는데 칸이 남으면 건너뛴 제품으로 채운다
        while (head.size() < slots && !skipped.isEmpty()) head.add(skipped.poll().id());

        List<Long> out = new ArrayList<>(rows.size());
        out.addAll(head);
        for (Row r : skipped) out.add(r.id());
        for (; i < rows.size(); i++) out.add(rows.get(i).id());
        return out;
    }
}