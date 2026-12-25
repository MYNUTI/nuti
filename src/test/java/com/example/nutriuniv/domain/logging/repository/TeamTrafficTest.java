package com.example.nutriuniv.domain.logging.repository;

import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 팀 기록 빼기 조건 — 제외 기기 · 관리자 계정 · 관리자 계정으로 이어진 기기. 재방문은 첫 방문과 다시 온 방문 양쪽에 건다. */
class TeamTrafficTest {

    @Test
    void 세_가지를_뺀다() {
        String sql = TeamTraffic.EXCLUDE;
        assertTrue(sql.contains("sort_excluded_devices tx WHERE tx.anonymous_id = LOWER(l.anonymous_id)"), sql);
        assertTrue(sql.contains("tu.id = l.user_id AND tu.role = 'ADMIN'"), sql);
        assertTrue(sql.contains("ta.anonymous_id = l.anonymous_id AND tm.role = 'ADMIN'"), sql);
    }

    @Test
    void 재방문은_양쪽에_건다() throws Exception {
        String sql = VisitSessionRepository.class.getMethod("findRetentionW2").getAnnotation(Query.class).value();
        assertEquals(3, sql.split(java.util.regex.Pattern.quote(TeamTraffic.EXCLUDE), -1).length, sql);
    }
}
