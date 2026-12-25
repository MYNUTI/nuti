package com.example.nutriuniv.domain.admin.repository;

import com.example.nutriuniv.domain.logging.dto.DailySearchStat;
import com.example.nutriuniv.domain.logging.dto.DailyViewStat;
import com.example.nutriuniv.domain.logging.repository.TeamTraffic;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 관리자 지표 집계 SQL — 재방문(9.2, 모수=동의한 사용자)·데이터 현황(10.5). */
@Repository
@RequiredArgsConstructor
public class AdminMetricsRepository {

    private final JdbcTemplate jdbcTemplate;

    public record RetentionCounts(long baseCount, long revisitCount) {}

    public record DataTotals(long totalProducts, long analyzedCount, long barcodeCount, LocalDateTime lastLoadedAt) {}

    public record CategoryRow(long categoryId, String name, long totalCount, long analyzedCount, long aCount, long dCount) {}

    /**
     * 모수 = 0~6일차에 유효 방문한 기기(익명 ID) 중 첫 방문이 [from, to) 인 기기.
     * 재방문 = 그중 7~27일차에 유효 방문 1회 이상. v3 부터 기기 ID 는 동의 없이 쓰므로 모든 기기를 센다(헤더는 UUID 모양만 받는다).
     * 팀 시험 기기 · 관리자 계정은 뺀다({@link TeamTraffic}).
     */
    public RetentionCounts retention(LocalDateTime fromInclusive, LocalDateTime toExclusive) {
        String sql = """
                SELECT COUNT(DISTINCT base.anonymous_id) AS base_count,
                       COUNT(DISTINCT ret.anonymous_id)  AS revisit_count
                FROM (
                    SELECT l.anonymous_id, MIN(l.session_start) AS first_start
                    FROM   visit_sessions l
                    WHERE  l.qualified = TRUE AND l.days_since_first BETWEEN 0 AND 6
                """ + TeamTraffic.EXCLUDE + """
                    GROUP BY l.anonymous_id
                ) base
                LEFT JOIN (
                    SELECT DISTINCT l.anonymous_id
                    FROM   visit_sessions l
                    WHERE  l.qualified = TRUE AND l.days_since_first BETWEEN 7 AND 27
                """ + TeamTraffic.EXCLUDE + """
                ) ret ON ret.anonymous_id = base.anonymous_id
                WHERE  base.first_start >= ? AND base.first_start < ?
                """;
        return jdbcTemplate.queryForObject(sql, (rs, i) -> new RetentionCounts(rs.getLong("base_count"), rs.getLong("revisit_count")),
                Timestamp.valueOf(fromInclusive), Timestamp.valueOf(toExclusive));
    }

    /** 일별 조회수 · 고유 제품 수 [start, end). 팀 시험 기기 · 관리자 계정은 뺀다. */
    public List<DailyViewStat> dailyViews(LocalDateTime start, LocalDateTime end) {
        String sql = """
                SELECT CAST(l.created_at AS date) AS d, COUNT(*) AS cnt, COUNT(DISTINCT l.product_id) AS uniq
                FROM   product_view_logs l
                WHERE  l.created_at >= ? AND l.created_at < ?
                """ + TeamTraffic.EXCLUDE + """
                GROUP BY CAST(l.created_at AS date)
                ORDER BY d
                """;
        return jdbcTemplate.query(sql, (rs, i) -> new DailyViewStat(rs.getObject("d", LocalDate.class), rs.getLong("cnt"), rs.getLong("uniq")),
                Timestamp.valueOf(start), Timestamp.valueOf(end));
    }

    /** 일별 검색수 · 고유 검색어 수 [start, end). 팀 시험 기기 · 관리자 계정은 뺀다. */
    public List<DailySearchStat> dailySearches(LocalDateTime start, LocalDateTime end) {
        String sql = """
                SELECT CAST(l.searched_at AS date) AS d, COUNT(*) AS cnt, COUNT(DISTINCT l.keyword) AS uniq
                FROM   search_logs l
                WHERE  l.searched_at >= ? AND l.searched_at < ?
                """ + TeamTraffic.EXCLUDE + """
                GROUP BY CAST(l.searched_at AS date)
                ORDER BY d
                """;
        return jdbcTemplate.query(sql, (rs, i) -> new DailySearchStat(rs.getObject("d", LocalDate.class), rs.getLong("cnt"), rs.getLong("uniq")),
                Timestamp.valueOf(start), Timestamp.valueOf(end));
    }

    public DataTotals totals() {
        String sql = """
                SELECT COUNT(*) FILTER (WHERE is_active)                              AS total_products,
                       COUNT(*) FILTER (WHERE is_active AND status = 'ANALYZED')      AS analyzed_count,
                       COUNT(*) FILTER (WHERE is_active AND EXISTS (SELECT 1 FROM product_barcodes b WHERE b.product_id = products.id)) AS barcode_count,
                       MAX(updated_at)                                                AS last_loaded_at
                FROM   products
                """;
        return jdbcTemplate.queryForObject(sql, (rs, i) -> new DataTotals(
                rs.getLong("total_products"), rs.getLong("analyzed_count"), rs.getLong("barcode_count"),
                rs.getTimestamp("last_loaded_at") == null ? null : rs.getTimestamp("last_loaded_at").toLocalDateTime()));
    }

    /** 감량·2000 기준 등급 분포 (A~E) — 목표를 모를 때의 기준과 같다. */
    public Map<String, Long> gradeDistribution() {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String g : List.of("A", "B", "C", "D", "E")) out.put(g, 0L);
        jdbcTemplate.query("""
                SELECT CAST(grade AS VARCHAR) AS grade, COUNT(*) AS cnt
                FROM   product_grades
                WHERE  goal = 'WEIGHT_LOSS' AND eer_band = 2000
                GROUP BY grade
                """, rs -> { out.put(rs.getString("grade"), rs.getLong("cnt")); });
        return out;
    }

    /** 대분류(parent 없음)별 제품 수·분석 완료 수·A/D 수 — 랭킹 게이트(300건 + A·D 각 1) 판정용. 하위 분류를 모두 합친다. */
    public List<CategoryRow> categoryAnalyzed() {
        String sql = """
                WITH RECURSIVE tree AS (
                    SELECT id, id AS root_id FROM categories WHERE parent_id IS NULL
                    UNION ALL
                    SELECT c.id, t.root_id FROM categories c JOIN tree t ON c.parent_id = t.id
                )
                SELECT r.id AS category_id, r.name,
                       COUNT(p.id)                                        AS total_count,
                       COUNT(p.id) FILTER (WHERE p.status = 'ANALYZED')   AS analyzed_count,
                       COUNT(pg.product_id) FILTER (WHERE pg.grade = 'A') AS a_count,
                       COUNT(pg.product_id) FILTER (WHERE pg.grade = 'D') AS d_count
                FROM   categories r
                JOIN   tree t ON t.root_id = r.id
                LEFT JOIN products p ON p.category_id = t.id AND p.is_active = TRUE
                LEFT JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = 'WEIGHT_LOSS' AND pg.eer_band = 2000
                WHERE  r.parent_id IS NULL
                GROUP BY r.id, r.name
                ORDER BY total_count DESC, r.id
                """;
        return jdbcTemplate.query(sql, (rs, i) -> new CategoryRow(rs.getLong("category_id"), rs.getString("name"),
                rs.getLong("total_count"), rs.getLong("analyzed_count"), rs.getLong("a_count"), rs.getLong("d_count")));
    }

    public long pendingAnalysisRequests() {
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM analysis_requests WHERE status IN ('ANALYZING', 'REVIEWING')", Long.class);
        return n == null ? 0 : n;
    }

    /** 확인 중(RECEIVED) 제보 수. */
    public long pendingReports() {
        Long n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM product_reports WHERE status = 'RECEIVED'", Long.class);
        return n == null ? 0 : n;
    }
}
