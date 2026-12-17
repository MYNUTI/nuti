package com.example.nutriuniv.domain.product.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 부팅 시 products.source 인덱스를 만든다 — 수동 SQL 없이 배포만으로 동작하게.
 * 판매처 올리브영 · 컬리는 수집 출처(source)로 거른다(Seller.bySource). 인덱스가 없으면 그 판매처 화면마다 products 전체를 훑는다.
 * <ul>
 *   <li>CONCURRENTLY 라 만드는 동안에도 읽기 · 쓰기가 막히지 않는다. 기동을 막지 않도록 별도 스레드</li>
 *   <li>CONCURRENTLY 가 중간에 실패하면 쓸 수 없는(INVALID) 인덱스가 남아 IF NOT EXISTS 가 건너뛴다 — 그런 인덱스는 지우고 다시 만든다</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProductSourceIndexInitializer implements ApplicationRunner {

    static final String INDEX = "idx_products_source";

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        Thread t = new Thread(this::ensureIndex, "product-source-index");
        t.setDaemon(true);
        t.start();
    }

    void ensureIndex() {
        try {
            List<Boolean> valid = jdbcTemplate.query("""
                    SELECT i.indisvalid FROM pg_index i
                      JOIN pg_class c ON c.oid = i.indexrelid
                      JOIN pg_namespace n ON n.oid = c.relnamespace
                     WHERE c.relname = ? AND n.nspname = current_schema()
                    """, (rs, k) -> rs.getBoolean(1), INDEX);
            if (!valid.isEmpty() && valid.get(0)) return;
            if (!valid.isEmpty()) {
                log.warn("[PRODUCT] 쓸 수 없는 출처 인덱스가 남아 있어 지우고 다시 만듭니다 — {}", INDEX);
                jdbcTemplate.execute("DROP INDEX CONCURRENTLY IF EXISTS " + INDEX);
            }
            log.info("[PRODUCT] 출처 인덱스 만드는 중 — {}", INDEX);
            jdbcTemplate.execute("CREATE INDEX CONCURRENTLY IF NOT EXISTS " + INDEX + " ON products (source)");
            log.info("[PRODUCT] 출처 인덱스 완료 — {}", INDEX);
        } catch (Exception e) {
            log.error("[PRODUCT] 출처 인덱스 만들기 실패 — 올리브영 · 컬리 화면이 느릴 수 있습니다", e);
        }
    }
}