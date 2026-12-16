package com.example.nutriuniv.domain.sort;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SortActionTest {

    @Test
    void 행동_무게는_즐겨찾기_4_쿠팡_3_비교함_2_결과_열기_1_한_사람_몫은_10() {
        assertEquals(4, SortAction.SAVE.weight());
        assertEquals(3, SortAction.COUPANG.weight());
        assertEquals(2, SortAction.COMPARE.weight());
        assertEquals(1, SortAction.VIEW.weight());
        int sum = 0;
        for (SortAction a : SortAction.values()) sum += a.weight();
        assertEquals(SortAction.MAX_PER_PERSON, sum);
    }

    @Test
    void SQL_무게_식() {
        assertEquals("(CASE a.action WHEN 'SAVE' THEN 4 WHEN 'COUPANG' THEN 3 WHEN 'COMPARE' THEN 2 WHEN 'VIEW' THEN 1 ELSE 0 END)",
                SortAction.weightSql("a.action"));
    }
}