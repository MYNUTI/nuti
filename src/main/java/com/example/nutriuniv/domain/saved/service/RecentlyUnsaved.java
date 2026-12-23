package com.example.nutriuniv.domain.saved.service;

import com.example.nutriuniv.common.security.Owner;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 방금 푼 즐겨찾기의 원래 저장 시각 (COMP_006 · 12-18 사용자 결정) — 「되돌리기」로 다시 저장하면 원래 자리로 돌아오게.
 * <p>토스트가 떠 있는 몇 초 동안만 쓰는 값이라 DB 대신 메모리에 10분만 둔다(서버 한 대). 재시작으로 잃으면 맨 앞에 다시 저장될 뿐이다.
 */
@Component
public class RecentlyUnsaved {

    static final Duration KEEP = Duration.ofMinutes(10);
    private static final int MAX_ENTRIES = 10_000;

    private record Entry(LocalDateTime savedAt, Instant removedAt) {}

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Clock clock;

    public RecentlyUnsaved() {
        this(Clock.systemDefaultZone());
    }

    RecentlyUnsaved(Clock clock) {
        this.clock = clock;
    }

    /** 저장을 풀 때 원래 저장 시각을 남긴다. */
    public void remember(Owner owner, Long productId, LocalDateTime savedAt) {
        if (savedAt == null) return;
        Instant now = clock.instant();
        if (entries.size() >= MAX_ENTRIES) {
            entries.values().removeIf(e -> e.removedAt().plus(KEEP).isBefore(now));
            if (entries.size() >= MAX_ENTRIES) entries.clear();       // 비정상적으로 많으면 비운다 — 되돌리기 위치만 잃는다
        }
        entries.put(key(owner, productId), new Entry(savedAt, now));
    }

    /** 되돌리기 — 10분 안에 푼 것이면 원래 저장 시각을 꺼낸다(한 번 쓰면 지운다). */
    public Optional<LocalDateTime> take(Owner owner, Long productId) {
        Entry e = entries.remove(key(owner, productId));
        if (e == null || e.removedAt().plus(KEEP).isBefore(clock.instant())) return Optional.empty();
        return Optional.of(e.savedAt());
    }

    private static String key(Owner owner, Long productId) {
        return (owner.isUser() ? "u:" + owner.userId() : "a:" + owner.anonymousId()) + ":" + productId;
    }
}
