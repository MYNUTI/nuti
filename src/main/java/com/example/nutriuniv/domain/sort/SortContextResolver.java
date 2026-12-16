package com.example.nutriuniv.domain.sort;

import com.example.nutriuniv.common.security.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 요청 하나의 정렬 재료 — 계산 판 · 인기순이 바뀌었나 · 내 기록을 찾을 계정과 기기.
 * <p>이어 받는 페이지(page &gt; 0)는 첫 페이지 응답의 snapshotId · sortVersion 을 다시 받아 같은 판 · 같은 규칙으로 정한다 —
 * 내려 보는 사이에 새벽 계산이 끝나거나 인기순 바꾸는 날이 되어도 겹치거나 빠지는 제품이 없다(정렬 명세 12-07).
 * 받은 판이 이미 지워졌으면(하루 넘게 지남) 지금 판으로 이어 준다. 첫 페이지는 늘 지금 판 · 지금 규칙.
 */
@Component
@RequiredArgsConstructor
public class SortContextResolver {

    private final SortSnapshotService snapshots;

    public SortContext resolve(Actor actor) {
        return resolve(actor, 0, null, null);
    }

    public SortContext resolve(Actor actor, int page, Long snapshotParam, Integer sortVersionParam) {
        boolean continuing = page > 0;
        var snapshot = (continuing && snapshotParam != null ? snapshots.find(snapshotParam) : java.util.Optional.<SortSnapshotService.Snapshot>empty())
                .or(snapshots::current);
        boolean switched = continuing && sortVersionParam != null
                ? sortVersionParam >= com.example.nutriuniv.domain.product.enums.ListSort.RULE_VERSION_POPULAR_SWITCHED
                : snapshots.popularSwitched();
        return new SortContext(
                snapshot.map(SortSnapshotService.Snapshot::id).orElse(-1L),
                snapshot.map(SortSnapshotService.Snapshot::baseDate).orElse(null),
                switched,
                actor == null ? null : actor.userId(),
                actor == null ? null : actor.anonymousId());
    }
}