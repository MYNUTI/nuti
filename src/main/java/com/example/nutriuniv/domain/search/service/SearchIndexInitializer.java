package com.example.nutriuniv.domain.search.service;

import com.example.nutriuniv.common.util.SearchNormalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 부팅 시 검색 준비 — 수동 SQL 없이 배포만으로 동작하게 한다.
 * <ol>
 *   <li>search_settings 기본값·동의어 사전 예시 시드(비어 있을 때만)</li>
 *   <li>products.name_normalized/name_chosung 가 비어 있는 행 백필 (컬럼 신설 직후). 이후는 엔티티 콜백이 저장 시마다 채운다</li>
 *   <li>이름 검색 GIN 인덱스가 없으면 만든다 — Hibernate 는 GIN 을 못 만든다. 없으면 검색마다 products 전체를 훑는다
 *       (v2 스키마를 새로 만들며 빠져 12-09 운영 검색 2~3초). CONCURRENTLY 라 만드는 동안에도 읽기 · 쓰기가 막히지 않는다.
 *       <ul>
 *         <li>trgm(세 글자 단위) — 비슷한 이름(%) · 세 글자 이상 LIKE</li>
 *         <li>bigm(두 글자 단위, pg_bigm) — 「우유」 「농심」 같은 두 글자 LIKE. trgm 은 두 글자에서 인덱스를 거의 못 쓴다
 *             (12-09 운영 「우유」 3.1초 → bigm 0.16초). pg_bigm 을 못 켜면 건너뛴다(검색은 trgm 으로 동작)</li>
 *       </ul></li>
 * </ol>
 * 백필은 초성 변환이 필요해 Java 에서 계산하고 2,000행씩 배치 UPDATE 한다(WHERE id). 기동을 막지 않도록 별도 스레드.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SearchIndexInitializer implements ApplicationRunner {

    private static final int BATCH = 2_000;

    record SearchIndex(String name, String column, String opclass) {}

    /** 06_search.sql 과 같은 이름 — 운영에서 손으로 먼저 만들었으면 건너뛴다. */
    static final List<SearchIndex> TRGM_INDEXES = List.of(
            new SearchIndex("idx_products_name_normalized_trgm", "name_normalized", "gin_trgm_ops"),
            new SearchIndex("idx_products_name_trgm", "name", "gin_trgm_ops"),
            new SearchIndex("idx_products_name_chosung_trgm", "name_chosung", "gin_trgm_ops"));

    static final List<SearchIndex> BIGM_INDEXES = List.of(
            new SearchIndex("idx_products_name_normalized_bigm", "name_normalized", "gin_bigm_ops"),
            new SearchIndex("idx_products_name_chosung_bigm", "name_chosung", "gin_bigm_ops"));

    private final SearchSettingService settingService;
    private final SearchDictionaryService dictionaryService;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            settingService.ensureDefaults();
            dictionaryService.ensureStarterSeed();
        } catch (Exception e) {
            log.error("[SEARCH] 설정·사전 시드 실패 — 코드 기본값으로 동작", e);
        }
        try {
            Long missing = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM products WHERE name_normalized IS NULL", Long.class);
            if (missing != null && missing > 0) {
                log.info("[SEARCH] 검색 색인 백필 시작 — {}행", missing);
                Thread t = new Thread(this::backfill, "search-index-backfill");
                t.setDaemon(true);
                t.start();
            }
        } catch (Exception e) {
            log.error("[SEARCH] 색인 백필 판단 실패", e);
        }
        Thread t = new Thread(this::ensureSearchIndexes, "search-index");
        t.setDaemon(true);
        t.start();
    }

    void ensureSearchIndexes() {
        TRGM_INDEXES.forEach(this::ensureIndex);
        try {
            jdbcTemplate.execute("CREATE EXTENSION IF NOT EXISTS pg_bigm SCHEMA public");
        } catch (Exception e) {
            log.warn("[SEARCH] pg_bigm 을 켜지 못함 — 두 글자 검색이 느릴 수 있음: {}", e.getMessage());
            return;
        }
        BIGM_INDEXES.forEach(this::ensureIndex);
    }

    private void ensureIndex(SearchIndex ix) {
        try {
            Integer found = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM pg_indexes WHERE schemaname = current_schema() AND indexname = ?",
                    Integer.class, ix.name());
            if (found != null && found > 0) return;
            log.info("[SEARCH] 이름 검색 인덱스 만드는 중 — {}", ix.name());
            jdbcTemplate.execute("CREATE INDEX CONCURRENTLY IF NOT EXISTS " + ix.name()
                    + " ON products USING gin (" + ix.column() + " " + ix.opclass() + ")");
            log.info("[SEARCH] 이름 검색 인덱스 완료 — {}", ix.name());
        } catch (Exception e) {
            log.error("[SEARCH] 이름 검색 인덱스 만들기 실패 — {} (06_search.sql 로 직접 만드세요)", ix.name(), e);
        }
    }

    void backfill() {
        long total = 0;
        try {
            while (true) {
                List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                        "SELECT id, name FROM products WHERE name_normalized IS NULL ORDER BY id LIMIT " + BATCH);
                if (rows.isEmpty()) break;
                List<Object[]> params = new ArrayList<>(rows.size());
                for (Map<String, Object> r : rows) {
                    String name = (String) r.get("name");
                    params.add(new Object[]{
                            SearchNormalizer.normalize(name),
                            SearchNormalizer.chosung(name),
                            ((Number) r.get("id")).longValue()
                    });
                }
                jdbcTemplate.batchUpdate("UPDATE products SET name_normalized = ?, name_chosung = ? WHERE id = ?", params);
                total += rows.size();
                if (rows.size() < BATCH) break;
            }
            log.info("[SEARCH] 검색 색인 백필 완료 — {}행", total);
        } catch (Exception e) {
            log.error("[SEARCH] 검색 색인 백필 실패 ({}행 처리 후) — 다음 부팅에서 이어서 처리", total, e);
        }
    }
}
