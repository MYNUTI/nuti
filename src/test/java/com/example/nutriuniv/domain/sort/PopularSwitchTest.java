package com.example.nutriuniv.domain.sort;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** 인기순 바꾸는 날 — 행동 기록이 쌓이기 시작한 날 + 28일 0시(한국 시간)부터. 설정 없이 서버가 정한다. */
class PopularSwitchTest {

    @Test
    void 시작일_더하기_28일() {
        LocalDate started = LocalDate.of(2027, 1, 1);
        assertEquals(LocalDate.of(2027, 1, 29), SortSnapshotService.switchDate(started));
        assertNull(SortSnapshotService.switchDate(null), "기록이 아직 없으면 바꾸는 날도 없다");
    }

    @Test
    void 바꾸는_날_당일부터_바뀐다() {
        LocalDate d = LocalDate.of(2027, 1, 29);
        assertFalse(SortSnapshotService.switchedOn(d, d.minusDays(1)));
        assertTrue(SortSnapshotService.switchedOn(d, d));
        assertTrue(SortSnapshotService.switchedOn(d, d.plusDays(1)));
        assertFalse(SortSnapshotService.switchedOn(null, LocalDate.of(2030, 1, 1)));
    }

    @Test
    void 정렬_규칙_판() {
        assertEquals(1, new SortContext(-1, null, false, null, null).ruleVersion());
        assertEquals(2, new SortContext(-1, null, true, null, null).ruleVersion());
        assertFalse(SortContext.NONE.hasSnapshot());
        assertFalse(SortContext.NONE.hasViewer());
        assertFalse(SortContext.NONE.popularSwitched());
    }
}