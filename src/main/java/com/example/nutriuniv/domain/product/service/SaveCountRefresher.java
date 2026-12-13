package com.example.nutriuniv.domain.product.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 제품별 저장 수(products.save_count, 인기순)를 저장 표(user_favorites)에서 다시 센다.
 * <ul>
 *   <li>정렬할 때마다 저장 표를 통째로 세면 인기순 · 추천순이 점수순보다 요청마다 70ms 넘게 더 걸렸다(30만 제품 · 저장 20만 건)</li>
 *   <li>저장 · 해제 때 ±1 하지 않는다 — 로그인 병합 · 계정 삭제가 저장 행을 직접 지워 숫자가 어긋난다. 늘 원본에서 다시 센다</li>
 *   <li>값이 바뀐 제품만 고친다. 서버가 뜬 뒤 1분에 처음, 그 뒤 10분마다(랭킹 인기순 캐시 주기와 같다)</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SaveCountRefresher {

    static final String REFRESH_SQL = """
            WITH s AS (SELECT product_id, COUNT(*)::int AS n FROM user_favorites GROUP BY product_id)
            UPDATE products p SET save_count = COALESCE(s.n, 0)
              FROM products q LEFT JOIN s ON s.product_id = q.id
             WHERE q.id = p.id AND p.save_count <> COALESCE(s.n, 0)
            """;

    private final JdbcTemplate jdbcTemplate;

    @Scheduled(initialDelay = 60_000, fixedDelay = 600_000)
    public void refresh() {
        long started = System.currentTimeMillis();
        try {
            int changed = jdbcTemplate.update(REFRESH_SQL);
            if (changed > 0) {
                log.info("[POPULAR] 저장 수 갱신 — {}개 제품 ({}ms)", changed, System.currentTimeMillis() - started);
            }
        } catch (Exception e) {
            log.warn("[POPULAR] 저장 수 갱신 실패 — 다음 주기에 다시", e);
        }
    }
}