package com.example.nutriuniv.domain.ingredient.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 원재료 칩 판정 표를 부팅 때 만든다 — 수동 SQL 없이 배포만으로 동작하게(여러 번 돌아도 같은 결과). 엔티티 없이 JDBC 로만 쓴다.
 * <ul>
 *   <li>product_ingredient_flags: 제품마다 한 줄. included_mask · excluded_mask 는 칩 비트(IngredientChip.bit) 합 —
 *       둘 다 아닌 칩은 판단 불가. has_text = 원재료 글이 있다 · complete = 빠짐없이 적혔다. run_id 는 마지막으로 쓴 배치</li>
 *   <li>category_ingredient_chips: 범위 × 칩 숫자와 띄울지 · 순서. scope C = 칩(중분류 · 합산 칩) · M = 대분류 전체 · A = 종류를 고르지 않은 첫 화면(scope_id 0)</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IngredientTablesMigration implements ApplicationRunner {

    static final List<String> DDL = List.of(
            """
            CREATE TABLE IF NOT EXISTS product_ingredient_flags (
                product_id    BIGINT  PRIMARY KEY,
                has_text      BOOLEAN NOT NULL,
                complete      BOOLEAN NOT NULL,
                included_mask INTEGER NOT NULL,
                excluded_mask INTEGER NOT NULL,
                run_id        BIGINT  NOT NULL
            )""",
            """
            CREATE TABLE IF NOT EXISTS category_ingredient_chips (
                scope      CHAR(1)     NOT NULL,
                scope_id   BIGINT      NOT NULL,
                chip       VARCHAR(30) NOT NULL,
                analyzed   INTEGER     NOT NULL,
                with_text  INTEGER     NOT NULL,
                included   INTEGER     NOT NULL,
                excluded   INTEGER     NOT NULL,
                shown      BOOLEAN     NOT NULL,
                sort_order INTEGER     NOT NULL,
                PRIMARY KEY (scope, scope_id, chip)
            )""");

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            DDL.forEach(jdbcTemplate::execute);
        } catch (Exception e) {
            log.error("[INGREDIENT] 원재료 판정 표 만들기 실패 — 원재료 탭은 칩 없이 돈다", e);
        }
    }
}