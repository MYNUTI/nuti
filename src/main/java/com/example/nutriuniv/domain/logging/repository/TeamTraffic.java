package com.example.nutriuniv.domain.logging.repository;

/**
 * 이용 통계에서 우리 팀 기록을 빼는 조건. 로그 표에 별칭 {@code l} 을 붙인 네이티브 SQL 의 WHERE 뒤에 이어 붙인다.
 * 정렬 새벽 계산(SortSnapshotService)과 같은 기준이다.
 * <ul>
 *   <li>팀 시험 기기 — sort_excluded_devices(관리자 API /admin/sort/excluded-devices 로 넣고 뺀다)</li>
 *   <li>관리자 계정(users.role = ADMIN)으로 로그인한 기록</li>
 *   <li>로그인 전 기록이라도 나중에 관리자 계정으로 이어진 기기의 것</li>
 * </ul>
 * 로그는 지우지 않고 셀 때만 뺀다 — 목록에서 기기를 빼면 다시 세어진다.
 */
public final class TeamTraffic {

    public static final String EXCLUDE = """
             AND NOT EXISTS (SELECT 1 FROM sort_excluded_devices tx WHERE tx.anonymous_id = LOWER(l.anonymous_id))
             AND NOT EXISTS (SELECT 1 FROM users tu WHERE tu.id = l.user_id AND tu.role = 'ADMIN')
             AND NOT EXISTS (SELECT 1 FROM anonymous_users ta JOIN users tm ON tm.id = ta.merged_user_id
                              WHERE l.user_id IS NULL AND ta.anonymous_id = l.anonymous_id AND tm.role = 'ADMIN')
            """;

    private TeamTraffic() {
    }
}
