package com.example.nutriuniv.domain.saved.service;

import com.example.nutriuniv.common.security.Owner;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RecentlyUnsavedTest {

    private static final LocalDateTime SAVED_AT = LocalDateTime.of(2026, 12, 1, 9, 0);

    /** 시계를 앞으로 돌릴 수 있는 테스트용 시계. */
    private static final class MovableClock extends Clock {
        private Instant now = Instant.parse("2026-12-23T00:00:00Z");
        void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void 푼_지_10분_안에_되돌리면_원래_저장_시각을_한_번만_돌려준다() {
        MovableClock clock = new MovableClock();
        RecentlyUnsaved r = new RecentlyUnsaved(clock);
        Owner owner = Owner.ofUser(7L);

        r.remember(owner, 101L, SAVED_AT);
        clock.advance(Duration.ofSeconds(5));

        assertEquals(Optional.of(SAVED_AT), r.take(owner, 101L));
        assertEquals(Optional.empty(), r.take(owner, 101L), "한 번 쓰면 지운다");
    }

    @Test
    void 십분이_지나면_원래_자리를_잃는다() {
        MovableClock clock = new MovableClock();
        RecentlyUnsaved r = new RecentlyUnsaved(clock);
        Owner owner = Owner.ofAnonymous("11111111-1111-1111-1111-111111111111");

        r.remember(owner, 101L, SAVED_AT);
        clock.advance(RecentlyUnsaved.KEEP.plusSeconds(1));

        assertEquals(Optional.empty(), r.take(owner, 101L));
    }

    @Test
    void 사람과_제품이_다르면_섞이지_않는다() {
        RecentlyUnsaved r = new RecentlyUnsaved(new MovableClock());
        r.remember(Owner.ofUser(7L), 101L, SAVED_AT);

        assertEquals(Optional.empty(), r.take(Owner.ofUser(8L), 101L));
        assertEquals(Optional.empty(), r.take(Owner.ofUser(7L), 102L));
        assertEquals(Optional.of(SAVED_AT), r.take(Owner.ofUser(7L), 101L));
    }
}
