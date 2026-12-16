package com.example.nutriuniv.domain.sort;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

/** 추천순 첫 12칸 브랜드 나누기 (정렬 명세 12-07). */
class BrandSpreadTest {

    private static BrandSpread.Row r(long id, Long brand) {
        return new BrandSpread.Row(id, brand, 0);
    }

    private static BrandSpread.Row r(long id, Long brand, int group) {
        return new BrandSpread.Row(id, brand, group);
    }

    @Test
    void 한_브랜드는_첫_12칸에_3칸까지_건너뛴_제품은_13번째부터_원래_순서() {
        List<BrandSpread.Row> rows = new ArrayList<>();
        for (long i = 1; i <= 6; i++) rows.add(r(i, 1L));          // 브랜드 1 이 위 6개
        for (long i = 7; i <= 20; i++) rows.add(r(i, i));          // 나머지는 브랜드가 다 다르다
        List<Long> out = BrandSpread.arrange(rows);

        assertEquals(List.of(1L, 2L, 3L, 7L, 8L, 9L, 10L, 11L, 12L, 13L, 14L, 15L), out.subList(0, 12));
        assertEquals(List.of(4L, 5L, 6L), out.subList(12, 15), "건너뛴 제품은 13번째부터 원래 순서");
        assertEquals(List.of(16L, 17L, 18L, 19L, 20L), out.subList(15, 20), "그 뒤는 원래 순서 그대로");
        assertEquals(rows.size(), out.size());
    }

    @Test
    void 브랜드_값이_없는_제품은_브랜드_수에_넣지_않는다() {
        List<BrandSpread.Row> rows = new ArrayList<>();
        for (long i = 1; i <= 14; i++) rows.add(r(i, null));
        assertEquals(LongStream.rangeClosed(1, 14).boxed().toList(), BrandSpread.arrange(rows));
    }

    @Test
    void 다른_브랜드가_모자라면_남는_칸은_건너뛴_제품으로_원래_순서대로() {
        List<BrandSpread.Row> rows = new ArrayList<>();
        for (long i = 1; i <= 10; i++) rows.add(r(i, 1L));
        rows.add(r(11, 2L));
        List<Long> out = BrandSpread.arrange(rows);
        assertEquals(List.of(1L, 2L, 3L, 11L, 4L, 5L, 6L, 7L, 8L, 9L, 10L), out);
    }

    @Test
    void 단종_점수_없음_묶음의_자리는_바꾸지_않고_그_앞_빈칸은_건너뛴_제품이_채운다() {
        List<BrandSpread.Row> rows = new ArrayList<>();
        for (long i = 1; i <= 5; i++) rows.add(r(i, 1L));          // ② 브랜드 1 다섯 개
        rows.add(r(6, 2L));                                          // ② 브랜드 2
        rows.add(r(7, 1L, 1));                                       // ③ 단종 — 브랜드 1이어도 세지 않는다
        rows.add(r(8, 3L, 2));                                       // ④ 점수 없음
        List<Long> out = BrandSpread.arrange(rows);
        assertEquals(List.of(1L, 2L, 3L, 6L, 4L, 5L, 7L, 8L), out, "② 가 끝나면 건너뛴 4, 5 가 먼저, ③ · ④ 는 그 뒤");
    }

    @Test
    void 열두_칸을_넘어선_뒤에는_다시_놓지_않는다() {
        List<BrandSpread.Row> rows = new ArrayList<>();
        for (long i = 1; i <= 12; i++) rows.add(r(i, i));
        for (long i = 13; i <= 20; i++) rows.add(r(i, 1L));          // 13번째부터 같은 브랜드가 몰려도 그대로
        assertEquals(LongStream.rangeClosed(1, 20).boxed().toList(), BrandSpread.arrange(rows));
    }

    @Test
    void 빈_목록() {
        assertTrue(BrandSpread.arrange(List.of()).isEmpty());
    }
}