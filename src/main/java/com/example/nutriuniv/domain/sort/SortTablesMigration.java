package com.example.nutriuniv.domain.sort;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 정렬 새벽 계산 표를 부팅 때 만든다 — 수동 SQL 없이 배포만으로 동작하게(여러 번 돌아도 같은 결과).
 * 엔티티를 두지 않는다: 쓰기 · 읽기 모두 JDBC 이고, 판(snapshot_id)마다 통째로 넣고 지운다.
 * <ul>
 *   <li>sort_snapshots: 계산 판 — RUNNING · DONE · FAILED. 목록은 가장 최근 DONE 을 쓰고, 바로 앞 DONE 하나를 더 남긴다</li>
 *   <li>sort_actions: 사람마다 내 기록에 쓸 행동 목록(제품, 행동, 날짜). 같은 사람 · 제품 · 행동 · 날은 한 줄</li>
 *   <li>sort_popularity: 제품별 인기 행동 합(행동한 사람 3명 이상만)</li>
 *   <li>sort_neighbors: 행동이 있었던 제품마다 같은 중분류에서 영양 성분이 비슷한 제품(자기 자신 = 1)</li>
 *   <li>sort_meta: 한 번 정하면 바뀌지 않는 값 — events_started_on(제품 번호를 실은 첫 행동 이벤트가 들어온 날)</li>
 *   <li>sort_excluded_devices: 집계에서 뺄 팀 시험 기기(운영자가 고친다). 운영자 계정은 users.role = ADMIN 으로 뺀다</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SortTablesMigration implements ApplicationRunner {

    static final List<String> DDL = List.of(
            """
            CREATE TABLE IF NOT EXISTS sort_snapshots (
                id            BIGSERIAL PRIMARY KEY,
                base_date     DATE        NOT NULL,
                status        VARCHAR(10) NOT NULL,
                started_at    TIMESTAMP   NOT NULL,
                finished_at   TIMESTAMP,
                action_rows   INTEGER,
                popular_rows  INTEGER,
                neighbor_rows INTEGER,
                error         VARCHAR(500)
            )""",
            """
            CREATE TABLE IF NOT EXISTS sort_actions (
                snapshot_id  BIGINT      NOT NULL,
                user_id      BIGINT,
                anonymous_id VARCHAR(36),
                person_key   VARCHAR(40) NOT NULL,
                product_id   BIGINT      NOT NULL,
                action       VARCHAR(10) NOT NULL,
                day          DATE        NOT NULL
            )""",
            "CREATE INDEX IF NOT EXISTS idx_sort_actions_user ON sort_actions (snapshot_id, user_id)",
            "CREATE INDEX IF NOT EXISTS idx_sort_actions_anon ON sort_actions (snapshot_id, anonymous_id)",
            """
            CREATE TABLE IF NOT EXISTS sort_popularity (
                snapshot_id BIGINT  NOT NULL,
                product_id  BIGINT  NOT NULL,
                action_sum  INTEGER NOT NULL,
                people      INTEGER NOT NULL,
                PRIMARY KEY (snapshot_id, product_id)
            )""",
            """
            CREATE TABLE IF NOT EXISTS sort_neighbors (
                snapshot_id BIGINT           NOT NULL,
                product_id  BIGINT           NOT NULL,
                neighbor_id BIGINT           NOT NULL,
                sim         DOUBLE PRECISION NOT NULL,
                PRIMARY KEY (snapshot_id, product_id, neighbor_id)
            )""",
            """
            CREATE TABLE IF NOT EXISTS sort_meta (
                k          VARCHAR(40)  PRIMARY KEY,
                v          VARCHAR(200) NOT NULL,
                updated_at TIMESTAMP    NOT NULL DEFAULT now()
            )""",
            """
            CREATE TABLE IF NOT EXISTS sort_excluded_devices (
                anonymous_id VARCHAR(36)  PRIMARY KEY,
                memo         VARCHAR(200),
                created_at   TIMESTAMP    NOT NULL DEFAULT now()
            )""");

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            DDL.forEach(jdbcTemplate::execute);
        } catch (Exception e) {
            log.error("[SORT] 정렬 계산 표 만들기 실패 — 추천순 · 인기순은 내 기록 · 인기 없이 돈다", e);
        }
    }
}