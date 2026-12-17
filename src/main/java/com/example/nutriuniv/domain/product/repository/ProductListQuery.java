package com.example.nutriuniv.domain.product.repository;

import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import com.example.nutriuniv.domain.ingredient.service.IngredientFlagService;
import com.example.nutriuniv.domain.product.enums.FilterChip;
import com.example.nutriuniv.domain.product.enums.ListSort;
import com.example.nutriuniv.domain.product.enums.Seller;
import com.example.nutriuniv.domain.sort.BrandSpread;
import com.example.nutriuniv.domain.sort.SortAction;
import com.example.nutriuniv.domain.sort.SortContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 제품 목록 조회 공용 SQL (검색 · 랭킹 · 더 맞는 제품 · 필터 개수). 조회할 때 계산한다 — 필터 조합이 자유로워 미리 만든 순위 표로는 안 된다.
 * <ul>
 *   <li>Scope: 어떤 제품 묶음인가 (검색어 · 칩 · 중분류)</li>
 *   <li>rankable: 순위에 드는 제품만 — 분석 완료 · 생산 중 · 현행 · 숨긴 분류(「기타」) 아님 (등급 없음 · 단종 · 생산 중단 · 현행 아님 · 점수 제외 · 분류 못 정함 제외)</li>
 *   <li>필터: 탭끼리 AND, 탭 안 값끼리 OR (SRCH_008). 원재료 탭만 「무○○」끼리 AND(필터 명세 12-11)</li>
 * </ul>
 */
@Repository
@RequiredArgsConstructor
public class ProductListQuery {

    /** 화면 브랜드 줄 — 브랜드, 없으면 「제조 ○○」 (ProductResultService.brandLine 과 같은 값). */
    public static final String BRAND_LINE = "COALESCE(NULLIF(TRIM(b.name), ''), '제조 ' || NULLIF(TRIM(p.maker), ''))";

    /** 추천순 브랜드 나누기에서 앞부분을 다시 놓으려고 읽는 줄 수 — 첫 12칸을 채우다 건너뛴 제품까지 여유 있게. */
    public static final int SPREAD_WINDOW = 300;

    private static final String FROM = """
             FROM products p
             LEFT JOIN brands b ON b.id = p.brand_id
             LEFT JOIN product_nutrients pn ON pn.product_id = p.id
             LEFT JOIN coupang_links cl ON cl.product_id = p.id
            """;
    private static final String RANKABLE = "p.status = 'ANALYZED' AND p.is_discontinued = FALSE AND p.is_current = TRUE"
            + " AND NOT EXISTS (SELECT 1 FROM categories hc WHERE hc.id = p.category_id AND hc.is_hidden = TRUE)";

    private final JdbcTemplate jdbcTemplate;
    private final IngredientFlagService ingredientFlags;

    /**
     * wide: 여러 중분류를 한꺼번에 보는 범위(대분류 전체 · 종류를 고르지 않은 첫 화면) — 원재료 칩은 그 칩이 뜨는 중분류의 제품에서만 찾는다.
     */
    public record Scope(String sql, List<Object> args, boolean wide) {
        public Scope(String sql, List<Object> args) {
            this(sql, args, false);
        }

        public static Scope all() {
            return new Scope("TRUE", List.of(), true);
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
                    + " JOIN categories cc ON cc.id = pcc.category_id WHERE cc.parent_id = ?))", List.of(majorId, majorId), true);
        }

        /** 같은 중분류 (더 맞는 제품). */
        public static Scope sameCategory(long categoryId) {
            return new Scope("p.category_id = ?", List.of(categoryId));
        }

        public Scope and(String sql, List<Object> args) {
            List<Object> a = new ArrayList<>(this.args);
            a.addAll(args);
            return new Scope("(" + this.sql + ") AND (" + sql + ")", a, wide);
        }
    }

    public record Filters(List<String> brands, List<FilterChip> nutrients, List<Seller> sellers, List<IngredientChip> ingredients) {
        public static final Filters NONE = new Filters(List.of(), List.of(), List.of(), List.of());

        public Filters {
            brands = brands == null ? List.of() : List.copyOf(brands);
            nutrients = nutrients == null ? List.of() : List.copyOf(nutrients);
            sellers = sellers == null ? List.of() : List.copyOf(sellers);
            ingredients = ingredients == null ? List.of() : List.copyOf(ingredients);
        }

        public Filters(List<String> brands, List<FilterChip> nutrients, List<Seller> sellers) {
            this(brands, nutrients, sellers, List.of());
        }

        public boolean isEmpty() {
            return brands.isEmpty() && nutrients.isEmpty() && sellers.isEmpty() && ingredients.isEmpty();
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
        return page(scope, rankable, f, goal, slot, sort, SortContext.NONE, excludeId, limit, offset);
    }

    /**
     * ctx: 새벽 계산 판 · 인기순이 바뀌었나 · 내 기록을 찾을 계정과 기기 (SortContextResolver).
     * 판이 없거나 기록이 없으면 내 기록 · 인기는 0 — 추천순은 목표 점수로만 정한다(명세 「못 구한 값은 0」).
     */
    public Page page(Scope scope, boolean rankable, Filters f, GoalType goal, int slot, ListSort sort, SortContext ctx,
                     Long excludeId, int limit, int offset) {
        SortContext c = ctx == null ? SortContext.NONE : ctx;
        List<Long> ids = sort == ListSort.RECOMMENDED && c.spreadBrands()
                ? spreadIds(scope, rankable, f, goal, slot, c, excludeId, limit, offset)
                : ids(scope, rankable, f, goal, slot, sort, c, excludeId, limit, offset);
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
        return ids(scope, true, f, goal, slot, ListSort.SCORE, SortContext.NONE, null, limit, 0);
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
        if (narrowBySource(f)) return topPerChipFromSource(chipIds, f, goal, slot, n);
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

    /** 판매처 필터가 모두 출처 기준(올리브영 · 컬리)인가 — 대상 제품이 적어 먼저 모으는 쪽이 빠르다. */
    static boolean narrowBySource(Filters f) {
        return !f.sellers().isEmpty() && f.sellers().stream().allMatch(Seller::bySource);
    }

    /**
     * topPerChip 의 출처 판매처용 — 결과(칩마다 점수 높은 순 → 이름순 → id 순 상위 n 개, 같이 보이는 곳 포함)는 같다.
     * <p>점수 순으로 칩마다 내려가는 방식은 필터에 맞는 제품이 드물면(올리브영 1.7% · 컬리 2.8%) 칩 끝까지 훑는다.
     * 여기서는 필터에 맞는 순위 대상 제품(source 인덱스로 수천 개)을 먼저 모으고, 소속 중분류와 같이 보이는 곳으로 칩에 나눈 뒤 칩마다 n 개를 자른다.
     */
    private Map<Long, List<Long>> topPerChipFromSource(Collection<Long> chipIds, Filters f, GoalType goal, int slot, int n) {
        List<Object> args = new ArrayList<>(List.of(goal.name(), slot));
        String where = where(Scope.all(), true, f, null, args);
        String in = String.join(",", Collections.nCopies(chipIds.size(), "?"));
        args.addAll(chipIds);
        args.addAll(chipIds);
        args.add(n);
        String sql = "WITH cand AS (SELECT p.id, p.name, p.category_id, pg.score" + FROM
                + " JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?"
                + " WHERE " + where + "),"
                + " mem AS (SELECT x.category_id AS chip, x.id, x.name, x.score FROM cand x WHERE x.category_id IN (" + in + ")"
                + " UNION"
                + " SELECT pcc.category_id, x.id, x.name, x.score FROM cand x"
                + " JOIN product_category_chips pcc ON pcc.product_id = x.id WHERE pcc.category_id IN (" + in + "))"
                + " SELECT chip, id FROM (SELECT chip, id, name, score,"
                + " ROW_NUMBER() OVER (PARTITION BY chip ORDER BY score DESC, name, id) AS rn FROM mem) t"
                + " WHERE rn <= ? ORDER BY chip, score DESC, name, id";
        Map<Long, List<Long>> out = new HashMap<>();
        jdbcTemplate.query(sql, rs -> { out.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)); }, args.toArray());
        return out;
    }

    /** 필터 시트 숫자 — 전체 · 필터에 맞는 수 · 영양 칩별 · 판매처별(자료 있는 곳만)을 쿼리 한 번으로. */
    public record SheetCounts(long total, long matched, Map<FilterChip, Long> chips, Map<Seller, Long> sellers) {}

    public SheetCounts sheetCounts(Scope scope, Filters f) {
        List<Object> args = new ArrayList<>();
        List<String> parts = filterParts(f, scope.wide(), args);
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

        /** 점수가 있는 같은 중분류 순위 대상 수 — 단종 제품이 1위일 때 보일 다음 순위 제품 수(RSLT_010). */
        public long ownCount() {
            return own.length;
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

    private List<Long> ids(Scope scope, boolean rankable, Filters f, GoalType goal, int slot, ListSort sort, SortContext ctx,
                           Long excludeId, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        String sql = listSql("p.id", scope, rankable, f, goal, slot, sort, ctx, excludeId, args) + " LIMIT ? OFFSET ?";
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql, (rs, i) -> rs.getLong(1), args.toArray());
    }

    /**
     * 추천순 — 앞 {@link #SPREAD_WINDOW}줄을 읽어 첫 12칸 브랜드 나누기(BrandSpread)로 다시 놓고 그 안에서 자른다.
     * 그 뒤는 다시 놓지 않으므로 원래 순서 그대로 SQL 로 잇는다.
     */
    private List<Long> spreadIds(Scope scope, boolean rankable, Filters f, GoalType goal, int slot, SortContext ctx,
                                 Long excludeId, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        String sql = listSql("p.id, p.brand_id, " + ListSort.GROUP, scope, rankable, f, goal, slot, ListSort.RECOMMENDED,
                ctx, excludeId, args) + " LIMIT ?";
        args.add(SPREAD_WINDOW);
        List<BrandSpread.Row> window = jdbcTemplate.query(sql, (rs, i) -> {
            long brand = rs.getLong(2);
            Long brandId = rs.wasNull() ? null : brand;
            return new BrandSpread.Row(rs.getLong(1), brandId, rs.getInt(3));
        }, args.toArray());
        List<Long> arranged = BrandSpread.arrange(window);

        List<Long> out = new ArrayList<>(limit);
        int end = offset + limit;
        if (offset < arranged.size()) out.addAll(arranged.subList(offset, Math.min(end, arranged.size())));
        if (end > arranged.size() && window.size() == SPREAD_WINDOW) {
            int from = Math.max(offset, arranged.size());
            out.addAll(ids(scope, rankable, f, goal, slot, ListSort.RECOMMENDED, ctx, excludeId, end - from, from));
        }
        return out;
    }

    /** SELECT … ORDER BY (LIMIT 없이). args 에 인자를 채운다. */
    private String listSql(String select, Scope scope, boolean rankable, Filters f, GoalType goal, int slot,
                           ListSort sort, SortContext ctx, Long excludeId, List<Object> args) {
        args.add(goal.name());
        args.add(slot);
        StringBuilder joins = new StringBuilder(
                " LEFT JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?");
        if (sort.usesPopularity(ctx.popularSwitched())) {
            joins.append(" LEFT JOIN sort_popularity sp ON sp.snapshot_id = ? AND sp.product_id = p.id");
            args.add(ctx.snapshotId());
        }
        if (sort == ListSort.RECOMMENDED) {
            joins.append(mineJoin(ctx, args));
        }
        String where = where(scope, rankable, f, excludeId, args);
        return "SELECT " + select + FROM + joins
                + " WHERE " + where
                + " ORDER BY " + sort.orderBy(ctx.popularSwitched());
    }

    // ── 추천순 내 기록 (정렬 명세 12-07) ─────────────────────────────────────────

    /**
     * 내 기록 합 s 를 제품마다 붙인다(별칭 sm). 내 기록 = s ÷ (s + 5) 는 ListSort.REC_VALUE 가 한다.
     * <ul>
     *   <li>행동 목록: 새벽 계산 판의 sort_actions — 로그인한 사람은 계정 기록 + 이 기기에서 로그인하지 않고 한 기록.
     *       같은 제품 · 같은 행동 · 같은 날은 한 번(DISTINCT)</li>
     *   <li>행동마다 행동 무게 × 최근 무게(0.5 ^ (지난 날수 ÷ 14)) × 비슷함(sort_neighbors, 자기 자신 1)을 이웃 제품에 더한다</li>
     *   <li>판이 없거나 계정 · 기기가 없으면 행이 없다 — 내 기록 0</li>
     * </ul>
     */
    private static String mineJoin(SortContext ctx, List<Object> args) {
        LocalDate base = ctx.baseDate() == null ? LocalDate.now() : ctx.baseDate();
        args.add(Date.valueOf(base));
        args.add(ctx.snapshotId());
        String who;
        if (ctx.userId() != null && ctx.deviceId() != null) {
            who = "(a.user_id = ? OR a.anonymous_id = ?)";
            args.add(ctx.userId());
            args.add(ctx.deviceId());
        } else if (ctx.userId() != null) {
            who = "a.user_id = ?";
            args.add(ctx.userId());
        } else if (ctx.deviceId() != null) {
            who = "a.anonymous_id = ?";
            args.add(ctx.deviceId());
        } else {
            who = "FALSE";
        }
        args.add(ctx.snapshotId());
        return " LEFT JOIN (SELECT n.neighbor_id AS product_id,"
                + " SUM(" + SortAction.weightSql("a.action") + " * POWER(0.5, (?::date - a.day) / 14.0) * n.sim) AS s"
                + " FROM (SELECT DISTINCT a.product_id, a.action, a.day FROM sort_actions a"
                + " WHERE a.snapshot_id = ? AND " + who + ") a"
                + " JOIN sort_neighbors n ON n.snapshot_id = ? AND n.product_id = a.product_id"
                + " GROUP BY n.neighbor_id) sm ON sm.product_id = p.id";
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

    /** 브랜드 사전의 이름 전부 — 검색어가 브랜드 이름과 같으면 추천순 브랜드 나누기를 하지 않는다(정렬 명세 12-07). */
    public List<String> brandNames() {
        return jdbcTemplate.query("SELECT name FROM brands WHERE name IS NOT NULL", (rs, i) -> rs.getString(1));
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
    /** better: 같은 중분류에서 점수가 더 높은 순위 대상 수 · sameCategory: 단종 제품만 — 같은 중분류 순위 대상 수(다음 순위 제품 · RSLT_010), 그 밖은 0. */
    public record BetterCount(long better, long sameCategory) {}

    public Map<Long, BetterCount> betterCounts(Collection<Long> ids, GoalType goal, int slot) {
        if (ids == null || ids.isEmpty()) return Collections.emptyMap();
        String in = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>(List.of(goal.name(), slot, goal.name(), slot, goal.name(), slot));
        args.addAll(ids);
        String sql = """
                SELECT x.id,
                       (SELECT COUNT(*) FROM products p
                          JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?
                         WHERE p.category_id = x.category_id AND p.is_active = TRUE AND %s AND pg.score > xg.score) AS better,
                       CASE WHEN x.is_discontinued THEN
                       (SELECT COUNT(*) FROM products p
                          JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?
                         WHERE p.category_id = x.category_id AND p.is_active = TRUE AND %s AND p.id <> x.id)
                       ELSE 0 END AS same_category
                  FROM products x
                  JOIN product_grades xg ON xg.product_id = x.id AND xg.goal = ? AND xg.eer_band = ?
                 WHERE x.category_id IS NOT NULL AND x.id IN (%s)
                """.formatted(RANKABLE, RANKABLE, in);
        Map<Long, BetterCount> out = new HashMap<>();
        jdbcTemplate.query(sql, rs -> { out.put(rs.getLong(1), new BetterCount(rs.getLong(2), rs.getLong(3))); }, args.toArray());
        return out;
    }

    /** 같은 중분류에서 점수가 score 보다 높은 순위 대상 제품 — 점수 높은 순 → 이름순. */
    public Page better(long categoryId, GoalType goal, int slot, java.math.BigDecimal score, long excludeId, int limit, int offset) {
        return sameCategory(categoryId, goal, slot, score, excludeId, limit, offset);
    }

    /**
     * 같은 중분류 순위 대상, 점수 높은 순. above 가 있으면 그보다 점수가 높은 제품만(더 맞는 제품 · COMP_001),
     * null 이면 전부(단종 제품이 1위일 때의 다음 순위 제품 · RSLT_010).
     */
    public Page sameCategory(long categoryId, GoalType goal, int slot, java.math.BigDecimal above, long excludeId, int limit, int offset) {
        String base = " FROM products p JOIN product_grades pg ON pg.product_id = p.id AND pg.goal = ? AND pg.eer_band = ?"
                + " WHERE p.is_active = TRUE AND " + RANKABLE + " AND p.category_id = ? AND p.id <> ?"
                + (above == null ? "" : " AND pg.score > ?");
        Object[] args = above == null
                ? new Object[]{goal.name(), slot, categoryId, excludeId}
                : new Object[]{goal.name(), slot, categoryId, excludeId, above};
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*)" + base, Long.class, args);
        List<Object> pageArgs = new ArrayList<>(List.of(args));
        pageArgs.add(limit);
        pageArgs.add(offset);
        List<Long> ids = jdbcTemplate.query("SELECT p.id" + base + " ORDER BY pg.score DESC, p.name, p.id LIMIT ? OFFSET ?",
                (rs, i) -> rs.getLong(1), pageArgs.toArray());
        return new Page(ids, total == null ? 0 : total);
    }

    // ── 조건 ─────────────────────────────────────────────────────────────────────

    private String where(Scope scope, boolean rankable, Filters f, Long excludeId, List<Object> args) {
        List<String> parts = new ArrayList<>();
        parts.add("p.is_active = TRUE");
        parts.add("(" + scope.sql() + ")");
        args.addAll(scope.args());
        if (rankable) parts.add(RANKABLE);
        if (excludeId != null) {
            parts.add("p.id <> ?");
            args.add(excludeId);
        }
        parts.addAll(filterParts(f, scope.wide(), args));
        return String.join(" AND ", parts);
    }

    /** 필터 조건만 (탭끼리 AND · 탭 안 OR). */
    private List<String> filterParts(Filters f, boolean wide, List<Object> args) {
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
        if (!f.ingredients().isEmpty()) {
            parts.add(ingredientSql(f.ingredients(), wide ? ingredientFlags.index() : null));
        }
        return parts;
    }

    /**
     * 원재료 탭 (필터 명세 12-11) — 판정은 원재료 판정 배치가 product_ingredient_flags 에 미리 해 둔다.
     * <ul>
     *   <li>「무○○」 칩끼리는 그리고 — 고른 원료가 모두 미포함인 제품(원재료가 빠짐없이 적힌 제품만 미포함이 된다)</li>
     *   <li>감미료 「포함」 줄 안 · 단백질 종류 칸 안 · 유기농은 또는(포함), 줄 · 칸끼리는 그리고</li>
     *   <li>index 가 있으면(대분류 전체 · 첫 화면) 고른 칩마다 그 칩이 뜨는 중분류의 제품에서만 찾는다
     *       (첫 화면 「무MSG」가 MSG 를 원래 쓰지 않는 주스 · 생수로 채워지지 않게)</li>
     * </ul>
     * 마스크 · 분류 id 는 서버 값이라 SQL 에 바로 넣는다(인자 없음). 판정 표가 비어 있으면 0개.
     */
    static String ingredientSql(List<IngredientChip> chips, IngredientFlagService.Index index) {
        int free = 0;
        Map<String, Integer> anyOf = new LinkedHashMap<>();
        for (IngredientChip c : chips) {
            if (c.free()) free |= c.mask();
            else anyOf.merge(c.section().name(), c.mask(), (a, b) -> a | b);
        }
        List<String> conds = new ArrayList<>();
        if (free != 0) conds.add("(pif.excluded_mask & " + free + ") = " + free);
        anyOf.values().forEach(m -> conds.add("(pif.included_mask & " + m + ") <> 0"));
        StringBuilder sql = new StringBuilder("(EXISTS (SELECT 1 FROM product_ingredient_flags pif WHERE pif.product_id = p.id AND ")
                .append(String.join(" AND ", conds)).append(")");
        if (index != null) {
            for (IngredientChip c : chips) {
                List<Long> cats = index.categoriesShowing(c);
                sql.append(cats.isEmpty() ? " AND FALSE"
                        : " AND p.category_id IN (" + String.join(",", cats.stream().map(String::valueOf).toList()) + ")");
            }
        }
        return sql.append(")").toString();
    }
}