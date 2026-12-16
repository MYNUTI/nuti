package com.example.nutriuniv.domain.sort;

import com.example.nutriuniv.common.security.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 요청 하나의 정렬 재료 — 지금 계산 판 · 인기순이 바뀌었나 · 내 기록을 찾을 계정과 기기. */
@Component
@RequiredArgsConstructor
public class SortContextResolver {

    private final SortSnapshotService snapshots;

    public SortContext resolve(Actor actor) {
        var snapshot = snapshots.current();
        return new SortContext(
                snapshot.map(SortSnapshotService.Snapshot::id).orElse(-1L),
                snapshot.map(SortSnapshotService.Snapshot::baseDate).orElse(null),
                snapshots.popularSwitched(),
                actor == null ? null : actor.userId(),
                actor == null ? null : actor.anonymousId());
    }
}