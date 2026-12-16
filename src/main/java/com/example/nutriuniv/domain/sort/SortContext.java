package com.example.nutriuniv.domain.sort;

import com.example.nutriuniv.domain.product.enums.ListSort;

import java.time.LocalDate;

/**
 * 목록 한 번을 정할 때 쓰는 정렬 재료 (정렬 명세 12-07).
 * <ul>
 *   <li>snapshotId · baseDate: 새벽 계산 판. 아직 없으면 -1 — 내 기록 · 인기는 0(명세 「못 구한 값은 0」).
 *       이어 받는 페이지는 첫 페이지를 정한 판을 그대로 쓴다(SortContextResolver)</li>
 *   <li>popularSwitched: 인기순이 쿠팡 우선(임시)에서 인기 행동 합 순으로 바뀌었나 — 행동 기록이 쌓이기 시작한 날 + 28일부터</li>
 *   <li>userId · deviceId: 내 기록을 찾을 계정 · 기기. 로그인한 사람은 둘 다 — 계정 기록과 이 기기 기록을 합친다</li>
 *   <li>spreadBrands: 추천순 첫 12칸 브랜드 나누기를 하나 — 검색어가 브랜드 이름과 같으면 하지 않는다</li>
 * </ul>
 */
public record SortContext(long snapshotId, LocalDate baseDate, boolean popularSwitched, Long userId, String deviceId,
                          boolean spreadBrands) {

    public static final SortContext NONE = new SortContext(-1, null, false, null, null, false);

    public SortContext(long snapshotId, LocalDate baseDate, boolean popularSwitched, Long userId, String deviceId) {
        this(snapshotId, baseDate, popularSwitched, userId, deviceId, true);
    }

    public boolean hasSnapshot() {
        return snapshotId > 0;
    }

    public boolean hasViewer() {
        return userId != null || deviceId != null;
    }

    /** 응답 snapshotId — 판이 없으면 null. 프론트가 이어 받을 때 snapshot 으로 다시 보낸다. */
    public Long snapshotIdOrNull() {
        return hasSnapshot() ? snapshotId : null;
    }

    /** 응답 sortVersion — 인기순 바꾸는 날에 판이 오른다. */
    public int ruleVersion() {
        return ListSort.ruleVersion(popularSwitched);
    }

    public SortContext withoutBrandSpread() {
        return new SortContext(snapshotId, baseDate, popularSwitched, userId, deviceId, false);
    }
}