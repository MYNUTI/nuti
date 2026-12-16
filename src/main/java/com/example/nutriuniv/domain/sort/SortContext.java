package com.example.nutriuniv.domain.sort;

import com.example.nutriuniv.domain.product.enums.ListSort;

import java.time.LocalDate;

/**
 * 목록 한 번을 정할 때 쓰는 정렬 재료 (정렬 명세 12-07).
 * <ul>
 *   <li>snapshotId · baseDate: 새벽 계산 판. 아직 없으면 -1 — 내 기록 · 인기는 0(명세 「못 구한 값은 0」)</li>
 *   <li>popularSwitched: 인기순이 쿠팡 우선(임시)에서 인기 행동 합 순으로 바뀌었나 — 행동 기록이 쌓이기 시작한 날 + 28일부터</li>
 *   <li>userId · deviceId: 내 기록을 찾을 계정 · 기기. 로그인한 사람은 둘 다 — 계정 기록과 이 기기 기록을 합친다</li>
 * </ul>
 */
public record SortContext(long snapshotId, LocalDate baseDate, boolean popularSwitched, Long userId, String deviceId) {

    public static final SortContext NONE = new SortContext(-1, null, false, null, null);

    public boolean hasSnapshot() {
        return snapshotId > 0;
    }

    public boolean hasViewer() {
        return userId != null || deviceId != null;
    }

    /** 응답 sortVersion — 인기순 바꾸는 날에 판이 오른다. */
    public int ruleVersion() {
        return ListSort.ruleVersion(popularSwitched);
    }
}