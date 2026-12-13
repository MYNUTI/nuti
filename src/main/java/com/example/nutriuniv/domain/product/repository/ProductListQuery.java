package com.example.nutriuniv.domain.product.repository;

import com.example.nutriuniv.common.security.Owner;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.product.enums.FilterChip;
import com.example.nutriuniv.domain.product.enums.ListSort;
import com.example.nutriuniv.domain.product.enums.Seller;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 제품 목록 조회 공용 SQL (검색 · 랭킹 · 더 맞는 제품 · 필터 개수). 조회할 때 계산한다 — 필터 조합이 자유로워 미리 만든 순위 표로는 안 된다.
 * <ul>
 *   <li>Scope: 어떤 제품 묶음인가 (검색어 · 칩 · 중분류)</li>
 *   <li>rankable: 순위에 드는 제품만 — 분석 완료 · 생산 중 · 현행 · 숨긴 분류(「기타」) 아님 (등급 없음 · 단종 · 생산 중단 · 현행 아님 · 점수 제외 · 분류 못 정함 제외)</li>
 *   <li>필터: 탭끼리 AND, 탭 안 값끼리 OR (SRCH_008)</li>
 * </ul>
 */
@Repository
@RequiredArgsConstructor
public class ProductListQuery {

    /** 화면 브랜드 줄 — 브랜드, 없으면 「제조 ○○」 (ProductResultService.brandLine 과 같은 값). */
    public static final String BRAND_LINE = "COALESCE(NULLIF(TRIM(b.name), ''), '제조 ' || NULLIF(TRIM(p.maker), ''))";

    /** 추천순이 보는 최근 본 제품 기간(일). */
    public static final int REC_VIEW_DAYS = 90;
    /** 추천 비중에서 저장 1건 = 본 제품 몇 개. */
    public static final int REC_SAVE_WEIGHT = 3;

    private static final String FROM = """
             FROM products p
             LEFT JOIN brands b ON b.id = p.brand_id
             LEFT JOIN product_nutrients pn ON pn.product_id = p.id
             LEFT JOIN coupang_links cl ON cl.product_id = p.id
            """;
    private static final String RANKABLE = "p.status = 'ANALYZED' AND p.is_discontinued = FALSE AND p.is_current = TRUE"
            + " AND NOT EXISTS (SELECT 1 FROM categories hc WHERE hc.id = p.category_id AND hc.is_hidden = TRUE)";

    private final JdbcTemplate jdbcTemplate;

    public record Scope(String sql, List<Object> args) {
        public static Scope all() {
            return new Scope("TRUE", List.of());
        }

        /**
         * 칩(중분류 · 합산 칩)에 보이는 제품 — 그 중분류 제품 + 「같이 보이는 곳」으로 그 칩을 단 제품.
         * 「같이 보이는 곳」 id 는 ARRAY(...) 로 먼저 한 번 구해 두고(InitPlan) 두 조건을 OR 로 잇는다 —
         * category_id 인덱스와 id 인덱스를 BitmapOr 로 합쳐 products 를 한 번만 읽는다.
         * <ul>
         *   <li>OR 뒤에 상관 서브쿼리(EXISTS)를 두면 인덱스를 못 써 products 전체를 훑는다(칩마다 2~3초)</li>
         *   <li>id IN (중분류 제품 UNION 같이 보이는 곳) 은 같은 행을 두 번 읽는다 — 칩 제품 수천 개를 다시 하나씩 찾는다
         *       (11-30 운영 DB 스낵 칩 개수 세기 354ms → 이 모양 19ms)</li>
         * </ul>
         */
        public static Scope chip(long categoryId) {
            return new Scope("p.category_id = ?"
                    + " OR p.id = ANY (ARRAY(SELECT pcc.product_id FROM product_category_chips pcc WHERE pcc.category_id = ?))",
                    List.of(categoryId, categoryId));
        }

        /** 대분류 전체 — 그 아래 칩들 중 하나에라도 보이는 제품. chip 과 같은 이유로 아래 칩 id · 같이 보이는 곳 id 를 먼저 구해 OR. */
        public static Scope major(long majorId) {
            return new Scope("p.category_id = ANY (ARRAY(SELECT c.id FROM categories c WHERE c.parent_id = ?))"
                    + " OR p.id = ANY (ARRAY(SELECT pcc.product_id FROM product_category_chips pcc"
                    + " JOIN categories cc ON cc.id = pcc.category_id WHERE cc.parent_id = ?))", List.of(majorId, majorId));
        }

        /** 같은 중분류 (더 맞는 제품). */
        public static Scope sameCategory(long categoryId) {
            return new Scope("p.category_id = ?", List.of(categoryId));
        }

        public Scope and(String sql, List<Object> args) {
            List<Object> a = new ArrayList<>(this.args);
            a.addAll(args);
            return new Scope("(" + this.sql + ") AND (" + sql + ")", a);
        }
    }

    public record Filters(List<String> brands, List<FilterChip> nutrients, List<Seller> sellers) {
        public static final Filters NONE = new Filters(List.of(), List.of(), List.of());

        public Filters {
            brands = brands == null ? List.of() : List.copyOf(brands);
            nutrients = nutrients == null ? List.of() : List.copyOf(nutrients);
            sellers = sellers == null ? List.of() : List.copyOf(sellers);
        }

        public boolean isEmpty() {
            return brands.isEmpty() && nutrients.isEmpty() && sellers.isEmpty();
        }
    }

    public record Page(List<Long> ids, long total) {}

    public record BrandCount(String name, boolean confirmed, long count) {}

    // ── 목록 ─────────────────────────────────────────────────────────────────────

    public long count(Scope scope, boolean rankable, Filters f) {
        return count(scope, rankable, f, null);
    }

    public long count(Scope scope, boolean rankable, Filters f, Long excludeId) {
        List<Object> args = new ArrayList<>();
        String where = where(scope, rankable, f, excludeId, args);
        Long n = jdbcTemplate.queryForObject("SELECT COUNT(*)" + FROM + "WHERE " + where, Long.class, args.toArray());
        return n == null ? 0 : n;
    }

    public Page page(Scope scope, boolean rankable, Filters f, GoalType goal, int slot, ListSort sort,
                     Long excludeId, int limit, int offset) {
        return page(scope, rankable, f, goal, slot, sort, null, excludeId, limit, offset);
    }

    /** owner: 추천순에서 볼 사람(계정 또는 기기). 없거나 본 · 저장한 기록이 없으면 추천순은 인기순으로 돈다. */
    public Page page(Scope scope, boolean rankable, Filters f, GoalType goal, int slot, ListSort sort, Owner owner,
                     Long excludeId, int limit, int offset) {
        List<Long> ids = ids(scope, rankable, f, goal, slot, sort, owner, excludeId, limit, offset);
        long total = (offset == 0 && ids.size() < limit) ? ids.size() : count(scope, rankable, f, excludeId);
        return new Page(ids, total);
    }

    /**
     * 점수가 score 보다 높은 순위 대상 제품 수 — 공동 순위(1, 1, 3)의 순위 번호는 이 값 + 1 (SRCH_007 · 11-27).
     * 보이는 점수(소수 첫째 자리)가 같으면 같은 순위다.
     */
    public long higherCount(Scope scope, Filters f, GoalType goal, int slot, java.math.BigDecimal score) {
        List<Object> args = new ArrayList<>(List.of(goal.name(), slot));
        String where = where(scope, true, f, null, args);
        args.add(score);
        Long n = jdbcTemplate.queryForObject("SELECT COUNT(*)" + FROM
                + " JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?"
                + " WHERE " + where + " AND pg.score > ?", Long.class, args.toArray());
        return n == null ? 0 : n;
    }

    /** 순위 대상 상위 limit 개 id 만 — 전체 수를 세지 않는다(랭킹 첫 화면의 칩별 1위). */
    public List<Long> top(Scope scope, Filters f, GoalType goal, int slot, int limit) {
        return ids(scope, true, f, goal, slot, ListSort.SCORE, null, null, limit, 0);
    }

    /**
     * 칩마다 순위 대상 상위 n 개 id 를 한 번에 (랭킹 첫 화면 · 대분류 전체). 순서는 top(칩, n) 과 같다(점수 높은 순 → 이름순).
     * 칩마다 top 을 따로 날리면 칩 수만큼 쿼리가 나가 수십 초 걸린다. 순위 대상이 없는 칩은 키가 없다.
     * <p>칩마다 product_grades 를 점수 높은 순(idx_product_grades_slot_score)으로 내려가다 그 칩 제품 n 개를 만나면 멈춘다.
     * 칩 제품 전체(28만 줄)를 모아 정렬하던 방식은 이 DB 에서 10초가 넘었다. 동점은 같은 점수끼리만 이름순으로 정렬한다.
     * 소속 중분류 제품과 「같이 보이는 곳」 제품을 각각 n 개씩 뽑아 합친다(겹치면 하나만). 점수가 없는 제품은 들지 않는다.
     */
    public Map<Long, List<Long>> topPerChip(Collection<Long> chipIds, Filters f, GoalType goal, int slot, int n) {
        if (chipIds == null || chipIds.isEmpty() || n < 1) return Collections.emptyMap();
        String grades = " JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?";
        String order = " ORDER BY pg.score DESC, p.name, p.id LIMIT " + n;
        List<Object> args = new ArrayList<>(List.of(goal.name(), slot));
        String where1 = where(Scope.all(), true, f, null, args);
        args.add(goal.name());
        args.add(slot);
        String where2 = where(Scope.all(), true, f, null, args);
        args.addAll(chipIds);
        String sql = "SELECT c.id, t.id FROM categories c CROSS JOIN LATERAL ("
                + "SELECT DISTINCT ON (u.score, u.name, u.id) u.id, u.score, u.name FROM ("
                + "(SELECT p.id, p.name, pg.score" + FROM + grades
                + " WHERE p.category_id = c.id AND " + where1 + order + ")"
                + " UNION ALL "
                + "(SELECT p.id, p.name, pg.score" + FROM
                + " JOIN product_category_chips pcc ON pcc.product_id = p.id AND pcc.category_id = c.id" + grades
                + " WHERE " + where2 + order + ")"
                + ") u ORDER BY u.score DESC, u.name, u.id LIMIT " + n + ") t"
                + " WHERE c.id IN (" + String.join(",", Collections.nCopies(chipIds.size(), "?")) + ")"
                + " ORDER BY c.id, t.score DESC, t.name, t.id";
        Map<Long, List<Long>> out = new HashMap<>();
        jdbcTemplate.query(sql, rs -> { out.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)); }, args.toArray());
        return out;
    }

    /** 필터 시트 숫자 — 전체 · 필터에 맞는 수 · 영양 칩별 · 판매처별(자료 있는 곳만)을 쿼리 한 번으로. */
    public record SheetCounts(long total, long matched, Map<FilterChip, Long> chips, Map<Seller, Long> sellers) {}

    public SheetCounts sheetCounts(Scope scope, Filters f) {
        List<Object> args = new ArrayList<>();
        List<String> parts = filterParts(f, args);
        StringBuilder sel = new StringBuilder("SELECT COUNT(*), COUNT(*) FILTER (WHERE ")
                .append(parts.isEmpty() ? "TRUE" : String.join(" AND ", parts)).append(")");
        for (FilterChip c : FilterChip.values()) {
            sel.append(", COUNT(*) FILTER (WHERE ").append(c.sql()).append(")");
        }
        List<Seller> available = java.util.Arrays.stream(Seller.values()).filter(Seller::available).toList();
        for (Seller s : available) {
            sel.append(", COUNT(*) FILTER (WHERE ").append(s.sql()).append(")");
        }
        String where = where(scope, true, Filters.NONE, null, args);
        Map<FilterChip, Long> chips = new EnumMap<>(FilterChip.class);
        Map<Seller, Long> sellers = new EnumMap<>(Seller.class);
        long[] totals = new long[2];
        jdbcTemplate.query(sel + FROM + "WHERE " + where, rs -> {
            totals[0] = rs.getLong(1);
            totals[1] = rs.getLong(2);
            int i = 3;
            for (FilterChip c : FilterChip.values()) chips.put(c, rs.getLong(i++));
            for (Seller s : available) sellers.put(s, rs.getLong(i++));
        }, args.toArray());
        for (Seller s : Seller.values()) sellers.putIfAbsent(s, 0L);
        return new SheetCounts(totals[0], totals[1], chips, sellers);
    }

    /**
     * 칩 하나의 순위 대상 점수 목록 (결과 화면의 칩 안 순위 · 더 맞는 제품 수, RSLT_002 · COMP_001).
     * total: 칩의 순위 대상 수(점수 없는 제품 포함) · all: 칩 전체 점수 · own: 그 중분류 소속 제품 점수(같이 보이는 곳 제외). 둘 다 오름차순.
     */
    public record ChipScores(long total, double[] all, double[] own) {

        /** 점수가 score 보다 높은 칩 전체 제품 수. score 가 없으면 0. */
        public long higher(java.math.BigDecimal score) {
            return score == null ? 0 : above(all, score.doubleValue());
        }

        /** 점수가 score 보다 높은 같은 중분류 제품 수. score 가 없으면 0. */
        public long ownHigher(java.math.BigDecimal score) {
            return score == null ? 0 : above(own, score.doubleValue());
        }

        private static long above(double[] sorted, double s) {
            int lo = 0, hi = sorted.length;               // s 보다 큰 첫 위치
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (sorted[mid] <= s) lo = mid + 1; else hi = mid;
            }
            return sorted.length - lo;
        }
    }

    public ChipScores chipScores(long categoryId, GoalType goal, int slot) {
        List<Object> args = new ArrayList<>(List.of(categoryId, goal.name(), slot));
        String where = where(Scope.chip(categoryId), true, Filters.NONE, null, args);
        List<Double> all = new ArrayList<>();
        List<Double> own = new ArrayList<>();
        long[] total = new long[1];
        jdbcTemplate.query("SELECT pg.score, (p.category_id = ?) AS own FROM products p"
                        + " LEFT JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?"
                        + " WHERE " + where,
                rs -> {
                    total[0]++;
                    java.math.BigDecimal s = rs.getBigDecimal(1);
                    if (s == null) return;
                    all.add(s.doubleValue());
                    if (rs.getBoolean(2)) own.add(s.doubleValue());
                }, args.toArray());
        return new ChipScores(total[0], sorted(all), sorted(own));
    }

    private static double[] sorted(List<Double> values) {
        double[] a = values.stream().mapToDouble(Double::doubleValue).toArray();
        java.util.Arrays.sort(a);
        return a;
    }

    private List<Long> ids(Scope scope, boolean rankable, Filters f, GoalType goal, int slot, ListSort sort, Owner owner,
                           Long excludeId, int limit, int offset) {
        if (sort == ListSort.RECOMMENDED && !hasHistory(owner)) {
            sort = ListSort.POPULAR;                       // 기록이 없으면 추천할 근거가 없다 — 인기순
        }
        List<Object> args = new ArrayList<>(List.of(goal.name(), slot));
        StringBuilder joins = new StringBuilder(
                " LEFT JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?");
        if (sort == ListSort.RECOMMENDED) {
            joins.append(affinityJoin("category_id", "rcc", owner, args));
            joins.append(affinityJoin("brand_id", "rcb", owner, args));
        }
        String where = where(scope, rankable, f, excludeId, args);
        args.add(limit);
        args.add(offset);
        String sql = "SELECT p.id" + FROM + joins
                + " WHERE " + where
                + " ORDER BY " + sort.orderBy()
                + " LIMIT ? OFFSET ?";
        return jdbcTemplate.query(sql, (rs, i) -> rs.getLong(1), args.toArray());
    }

    // ── 추천순 (내 기록) ─────────────────────────────────────────────────────────

    /** 추천할 근거가 있는가 — 최근 {@link #REC_VIEW_DAYS}일 안에 본 제품이나 저장한 제품이 하나라도 있으면. */
    public boolean hasHistory(Owner owner) {
        if (owner == null) return false;
        Boolean b = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM view_history WHERE " + who(owner) + " AND viewed_at >= ?)"
                        + " OR EXISTS (SELECT 1 FROM user_favorites WHERE " + who(owner) + ")",
                Boolean.class, ownerId(owner), recSince(), ownerId(owner));
        return Boolean.TRUE.equals(b);
    }

    /**
     * 내 기록(최근 본 제품 1 · 저장 {@link #REC_SAVE_WEIGHT})을 col(category_id | brand_id) 별 비중(합 1)으로 붙인다. 별칭 alias(k, share).
     * 같은 제품을 여러 번 본 것은 한 번으로 센다. 분류 · 브랜드가 없는 제품은 비중에 넣지 않는다.
     */
    private static String affinityJoin(String col, String alias, Owner owner, List<Object> args) {
        args.add(ownerId(owner));
        args.add(recSince());
        args.add(ownerId(owner));
        return " LEFT JOIN (SELECT h.k, SUM(h.w) / SUM(SUM(h.w)) OVER () AS share FROM ("
                + "SELECT pp." + col + " AS k, 1.0 AS w FROM (SELECT DISTINCT product_id FROM view_history"
                + " WHERE " + who(owner) + " AND viewed_at >= ?) v JOIN products pp ON pp.id = v.product_id"
                + " UNION ALL"
                + " SELECT pp." + col + ", " + REC_SAVE_WEIGHT + ".0 FROM user_favorites f JOIN products pp ON pp.id = f.product_id"
                + " WHERE f." + who(owner)
                + ") h WHERE h.k IS NOT NULL GROUP BY h.k) " + alias + " ON " + alias + ".k = p." + col;
    }

    private static String who(Owner owner) {
        return owner.isUser() ? "user_id = ?" : "anonymous_id = ?";
    }

    private static Object ownerId(Owner owner) {
        return owner.isUser() ? owner.userId() : owner.anonymousId();
    }

    private static Timestamp recSince() {
        return Timestamp.valueOf(LocalDateTime.now().minusDays(REC_VIEW_DAYS));
    }

    // ── 필터 시트 (SRCH_008) ──────────────────────────────────────────────────────

    /** 브랜드 줄별 제품 수 (순위에 드는 제품). confirmed = 브랜드 사전에 있는 이름(「제조 ○○」 아님). */
    public List<BrandCount> brandCounts(Scope scope) {
        List<Object> args = new ArrayList<>();
        String where = where(scope, true, Filters.NONE, null, args);
        String sql = "SELECT " + BRAND_LINE + " AS line, (NULLIF(TRIM(b.name), '') IS NOT NULL) AS confirmed, COUNT(*) AS n"
                + FROM + "WHERE " + where + " AND " + BRAND_LINE + " IS NOT NULL"
                + " GROUP BY 1, 2 ORDER BY 3 DESC, 1";
        return jdbcTemplate.query(sql, (rs, i) -> new BrandCount(rs.getString(1), rs.getBoolean(2), rs.getLong(3)), args.toArray());
    }

    /** 판매처별 제품 수. 자료가 없는 판매처는 0. */
    public Map<Seller, Long> sellerCounts(Scope scope, boolean rankable) {
        Map<Seller, Long> out = new EnumMap<>(Seller.class);
        for (Seller s : Seller.values()) {
            out.put(s, s.available() ? count(scope, rankable, new Filters(null, null, List.of(s))) : 0L);
        }
        return out;
    }

    // ── 더 맞는 제품 (COMP_001) ───────────────────────────────────────────────────

    /** 제품마다 같은 중분류에서 그 목표 점수가 더 높은 순위 대상 제품 수. 점수 · 중분류가 없는 제품은 키가 없다. */
    public Map<Long, Long> betterCounts(Collection<Long> ids, GoalType goal, int slot) {
        if (ids == null || ids.isEmpty()) return Collections.emptyMap();
        String in = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>(List.of(goal.name(), slot, goal.name(), slot));
        args.addAll(ids);
        String sql = """
                SELECT x.id,
                       (SELECT COUNT(*) FROM products p
                          JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?
                         WHERE p.category_id = x.category_id AND p.is_active = TRUE AND %s AND pg.score > xg.score) AS better
                  FROM products x
                  JOIN product_grades xg ON xg.product_id = x.id AND xg.goal = ? AND xg.eer_band = ?
                 WHERE x.category_id IS NOT NULL AND x.id IN (%s)
                """.formatted(RANKABLE, in);
        Map<Long, Long> out = new HashMap<>();
        jdbcTemplate.query(sql, rs -> { out.put(rs.getLong(1), rs.getLong(2)); }, args.toArray());
        return out;
    }

    /** 같은 중분류에서 점수가 score 보다 높은 순위 대상 제품 — 점수 높은 순 → 이름순. */
    public Page better(long categoryId, GoalType goal, int slot, java.math.BigDecimal score, long excludeId, int limit, int offset) {
        String base = " FROM products p JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?"
                + " WHERE p.is_active = TRUE AND " + RANKABLE + " AND p.category_id = ? AND p.id <> ? AND pg.score > ?";
        Object[] args = {goal.name(), slot, categoryId, excludeId, score};
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*)" + base, Long.class, args);
        List<Object> pageArgs = new ArrayList<>(List.of(args));
        pageArgs.add(limit);
        pageArgs.add(offset);
        List<Long> ids = jdbcTemplate.query("SELECT p.id" + base + " ORDER BY pg.score DESC, p.name, p.id LIMIT ? OFFSET ?",
                (rs, i) -> rs.getLong(1), pageArgs.toArray());
        return new Page(ids, total == null ? 0 : total);
    }

    // ── 조건 ─────────────────────────────────────────────────────────────────────

    private static String where(Scope scope, boolean rankable, Filters f, Long excludeId, List<Object> args) {
        List<String> parts = new ArrayList<>();
        parts.add("p.is_active = TRUE");
        parts.add("(" + scope.sql() + ")");
        args.addAll(scope.args());
        if (rankable) parts.add(RANKABLE);
        if (excludeId != null) {
            parts.add("p.id <> ?");
            args.add(excludeId);
        }
        parts.addAll(filterParts(f, args));
        return String.join(" AND ", parts);
    }

    /** 필터 조건만 (탭끼리 AND · 탭 안 OR). */
    private static List<String> filterParts(Filters f, List<Object> args) {
        List<String> parts = new ArrayList<>();
        if (!f.brands().isEmpty()) {
            parts.add(BRAND_LINE + " IN (" + String.join(",", Collections.nCopies(f.brands().size(), "?")) + ")");
            args.addAll(f.brands());
        }
        if (!f.nutrients().isEmpty()) {
            parts.add("(" + String.join(" OR ", f.nutrients().stream().map(FilterChip::sql).toList()) + ")");
        }
        if (!f.sellers().isEmpty()) {
            parts.add("(" + String.join(" OR ", f.sellers().stream().map(Seller::sql).toList()) + ")");
        }
        return parts;
    }
}