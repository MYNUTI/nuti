package com.example.nutriuniv.domain.ranking.service;

import com.example.nutriuniv.domain.body.service.KcalBandResolver;
import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.common.security.Actor;
import com.example.nutriuniv.common.security.Owner;
import com.example.nutriuniv.domain.category.entity.Category;
import com.example.nutriuniv.domain.category.repository.CategoryRepository;
import com.example.nutriuniv.domain.consent.service.OwnerResolver;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.grade.calc.EerBand;
import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import com.example.nutriuniv.domain.ingredient.service.IngredientFlagService;
import com.example.nutriuniv.domain.product.dto.ProductCard;
import com.example.nutriuniv.domain.product.enums.FilterChip;
import com.example.nutriuniv.domain.product.enums.ListSort;
import com.example.nutriuniv.domain.product.enums.Seller;
import com.example.nutriuniv.domain.product.repository.ProductListQuery;
import com.example.nutriuniv.domain.product.repository.ProductListQuery.Filters;
import com.example.nutriuniv.domain.product.repository.ProductListQuery.Scope;
import com.example.nutriuniv.domain.product.service.ProductCardService;
import com.example.nutriuniv.domain.ranking.dto.RankingDtos.*;
import com.example.nutriuniv.domain.sort.SortContext;
import com.example.nutriuniv.domain.sort.SortContextResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 랭킹 (v3 SRCH_006 · SRCH_007 · SRCH_008) — 조회할 때 계산한다(필터 조합이 자유로워 미리 만든 순위 표를 쓰지 않는다).
 * <ul>
 *   <li>순위 대상: 분석 완료 · 생산 중. 광고 · 제휴 · 노출비는 순서에 넣지 않는다</li>
 *   <li>칩(중분류 · 합산 칩)은 분석 완료 300개 이상일 때만 연다. 대분류 15개는 늘 보인다</li>
 *   <li>숨긴 대분류 「기타」와 그 중분류는 어디에도 보이지 않는다(DATA_005). 그 제품은 순위 대상도 아니다(ProductListQuery)</li>
 *   <li>탭 순서: 그 칩에 보이는 제품(소속 + 같이 보이는 제품)이 많은 순, 같으면 시드 순서</li>
 *   <li>필터: 판매처 · 브랜드 · 영양성분 · 원재료 탭끼리 AND, 탭 안 값끼리 OR. 원재료 「무○○」끼리는 AND(ProductListQuery.ingredientSql)</li>
 *   <li>목표는 요청으로만 받는다(저장 · 기록하지 않음). 없으면 감량</li>
 *   <li>정렬을 고르지 않으면 점수 높은 순(ListSort.RANKING_DEFAULT). 응답에 정렬 규칙 판(sortVersion) · 새벽 계산 판(snapshotId)을 같이 준다</li>
 *   <li>인기순은 바꾸는 날 전에는 {@link #POPULAR_REFRESH_MINUTES}분마다, 바꾸는 날부터는 새벽 계산 판이 바뀔 때 다시 센다. 추천순은 사람마다 달라 캐시에 두지 않는다</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class RankingService {

    public static final int MAX_PAGE_SIZE = 50;
    public static final int OVERVIEW_TOP = 3;
    /** 랭킹 첫 화면 — 대분류마다 1위를 보일 중분류 수. */
    public static final int LEADER_CHIPS = 3;
    public static final int TOP_BRANDS = 8;
    /** 인기순(바꾸는 날 전)은 쿠팡 판매 상태가 바뀌므로 랭킹 데이터 버전과 별개로 이 주기마다 다시 센다. */
    public static final long POPULAR_REFRESH_MINUTES = 10;

    private final KcalBandResolver kcalBandResolver;
    private final CategoryRepository categoryRepository;
    private final ChipStatsService chipStats;
    private final ProductListQuery listQuery;
    private final ProductCardService cardService;
    private final OwnerResolver ownerResolver;
    private final SortContextResolver sortContextResolver;
    private final IngredientFlagService ingredientFlags;

    /** 목록 · 대분류 전체 · 필터 시트 결과(id · 개수) — 칩 통계가 다시 세질 때까지 든다. */
    private final RankingCache cache = new RankingCache();

    // ── GET /rankings/categories ──────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public CategoriesResponse categories() {
        Tree tree = tree();
        List<Major> majors = tree.majors().stream()
                .map(m -> new Major(m.getCode(), m.getName(),
                        tabs(tree, m).stream().map(this::chip).filter(Chip::open).toList()))
                .toList();
        return new CategoriesResponse(majors, chipStats.updatedAt());
    }

    @Transactional(readOnly = true)
    public List<AdminChip> adminCategories() {
        Tree tree = tree();
        List<AdminChip> out = new ArrayList<>();
        for (Category m : tree.majors()) {
            for (Category c : tabs(tree, m)) {
                ChipStatsService.Stat s = chipStats.stat(c.getId());
                out.add(new AdminChip(c.getCode(), c.getName(), m.getCode(), c.isAggregate(), s.total(), s.analyzed(),
                        s.open(), RankingGate.failureReason(s.analyzed())));
            }
        }
        return out;
    }

    // ── GET /rankings ─────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public RankingResponse ranking(String code, String goalParam, String sortParam, Filters filters,
                                   int page, int size, Actor actor) {
        return ranking(code, goalParam, sortParam, filters, page, size, null, null, actor);
    }

    /** snapshot · sortVersion: 다음 페이지를 받을 때 첫 페이지 응답 값 — 같은 새벽 계산 판 · 같은 규칙으로 이어 정한다. */
    @Transactional(readOnly = true)
    public RankingResponse ranking(String code, String goalParam, String sortParam, Filters filters,
                                   int page, int size, Long snapshot, Integer sortVersion, Actor actor) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM, "page는 0 이상, size는 1~" + MAX_PAGE_SIZE + "이어야 합니다.");
        }
        Category chip = openChip(code);
        GoalType goal = goal(goalParam);
        EerBand band = kcalBandResolver.resolve(actor);
        ListSort sort = ListSort.from(sortParam, ListSort.RANKING_DEFAULT);
        Owner owner = ownerResolver.resolveOrNull(actor);
        SortContext ctx = sortContextResolver.resolve(actor, page, snapshot, sortVersion);

        int slot = EerBand.slot(goal, band);
        ProductListQuery.Page hits = sort.personal()
                ? listQuery.page(Scope.chip(chip.getId()), true, filters, goal, slot, sort, ctx, null, size, page * size)
                : cache.get(List.of("ranking", chip.getId(), goal, slot, sort, filters, page, size, freshness(sort, ctx)), chipStats.version(),
                () -> listQuery.page(Scope.chip(chip.getId()), true, filters, goal, slot, sort, ctx, null, size, page * size));
        List<ProductCard> cards = cardService.cards(hits.ids(), goal, band, owner, sort);
        return new RankingResponse(info(chip), goal.name(), band.kcal(), sort.name(), sort.label(), coverage(chip),
                hits.total(), page, size, (long) (page + 1) * size < hits.total(),
                ranked(cards, page * size, sort, goal, () -> scoreRankBase(chip, filters, goal, band, cards)),
                ctx.ruleVersion(), ctx.snapshotIdOrNull());
    }

    // ── GET /rankings/overview ────────────────────────────────────────────────────

    /** 대분류 전체 — 열린 칩마다 필터에 맞는 상위 3개, 칩 탭 순서대로. 0개인 칩은 뺀다(열린 칩이 없으면 groups 빈 배열). */
    @Transactional(readOnly = true)
    public OverviewResponse overview(String majorCode, String goalParam, Filters filters, Actor actor) {
        Tree tree = tree();
        Category major = tree.majors().stream().filter(m -> m.getCode().equals(majorCode)).findFirst()
                .orElseThrow(() -> new CustomException(ErrorCode.RESOURCE_NOT_FOUND, "없는 대분류입니다."));
        GoalType goal = goal(goalParam);
        EerBand band = kcalBandResolver.resolve(actor);
        Owner owner = ownerResolver.resolveOrNull(actor);
        int slot = EerBand.slot(goal, band);

        List<Category> open = openTabs(tree, major);
        Map<Long, List<Long>> tops = overviewTops(major, open, goal, slot, filters);

        List<Group> groups = new ArrayList<>();
        for (Category c : open) {
            List<Long> ids = tops.getOrDefault(c.getId(), List.of());
            if (ids.isEmpty()) continue;
            groups.add(new Group(info(c), coverage(c), ranked(cardService.cards(ids, goal, band, owner, ListSort.SCORE), 0, ListSort.SCORE, goal, () -> 0L)));
        }
        return new OverviewResponse(major.getCode(), major.getName(), goal.name(), band.kcal(), groups);
    }

    /** 열린 칩 전부의 상위 3개를 쿼리 한 번으로 (칩마다 목록 + 개수를 돌리면 간편식처럼 칩이 많은 대분류는 10초를 넘었다). */
    private Map<Long, List<Long>> overviewTops(Category major, List<Category> open, GoalType goal, int slot, Filters filters) {
        return cache.get(List.of("overview", major.getId(), goal, slot, filters), chipStats.version(),
                () -> listQuery.topPerChip(open.stream().map(Category::getId).toList(), filters, goal, slot, OVERVIEW_TOP));
    }

    private List<Category> openTabs(Tree tree, Category major) {
        return tabs(tree, major).stream().filter(c -> chipStats.stat(c.getId()).open()).toList();
    }

    /**
     * 필터 없는 대분류 화면 전부(대분류 × 목표, 칼로리 구간 하나)를 미리 계산해 캐시에 둔다 (LeaderWarmer).
     * 처음 여는 사람이 0.7~1.6초 기다리던 것을 없앤다. 이미 같은 버전으로 들고 있으면 건너뛴다.
     */
    @Transactional(readOnly = true)
    public int warmOverviews(EerBand band) {
        Tree tree = tree();
        int n = 0;
        for (Category major : tree.majors()) {
            List<Category> open = openTabs(tree, major);
            for (GoalType goal : GoalType.values()) {
                overviewTops(major, open, goal, EerBand.slot(goal, band), Filters.NONE);
                n++;
            }
        }
        return n;
    }

    // ── 홈 판매처 개수 ────────────────────────────────────────────────────────────

    /** 홈(HOME_001)의 판매처별 순위 대상 제품 수 — 제품 전체를 세 0.7~1.4초라 랭킹 데이터 버전이 바뀔 때만 다시 센다. */
    public Map<Seller, Long> homeSellerCounts() {
        return cache.get(List.of("home-sellers"), chipStats.version(),
                () -> listQuery.sellerCounts(Scope.all(), true));
    }

    // ── GET /rankings/leaders ─────────────────────────────────────────────────────

    /**
     * 랭킹 첫 화면 (SRCH_007 · 11-24) — 대분류 15마다 순위가 열린 중분류 가운데 앞 3개(탭 순서)의 1위 제품을 한 번에.
     * 필터가 켜져 있으면 필터에 맞는 제품이 있는 중분류만 센다. 합산 칩은 넣지 않는다(중분류만). 1위가 없는 대분류 묶음은 뺀다.
     * 서로 다른 중분류끼리 순위를 매기지 않는다 — 각 줄은 그 중분류 안의 1위다.
     */
    @Transactional(readOnly = true)
    public LeadersResponse leaders(String goalParam, Filters filters, Actor actor) {
        Tree tree = tree();
        GoalType goal = goal(goalParam);
        EerBand band = kcalBandResolver.resolve(actor);
        int slot = EerBand.slot(goal, band);
        Owner owner = ownerResolver.resolveOrNull(actor);

        Map<Category, List<Pick>> byMajor = leaderPicks(tree, goal, slot, filters);
        List<Long> ids = new ArrayList<>();
        byMajor.values().forEach(picks -> picks.forEach(p -> ids.add(p.productId())));

        if (ids.isEmpty()) {
            return new LeadersResponse(goal.name(), band.kcal(), chipStats.updatedAt(), List.of());
        }
        Map<Long, ProductCard> cards = new HashMap<>();
        for (ProductCard card : cardService.cards(ids.stream().distinct().toList(), goal, band, owner, ListSort.SCORE)) {
            cards.put(card.productId(), card);
        }
        List<LeaderGroup> groups = new ArrayList<>();
        byMajor.forEach((major, picks) -> {
            List<Leader> items = picks.stream()
                    .filter(p -> cards.containsKey(p.productId()))
                    .map(p -> new Leader(info(p.chip()), cards.get(p.productId())))
                    .toList();
            if (!items.isEmpty()) groups.add(new LeaderGroup(major.getCode(), major.getName(), items));
        });
        return new LeadersResponse(goal.name(), band.kcal(), chipStats.updatedAt(), groups);
    }

    private record Pick(Category chip, long productId) {}

    private record LeaderKey(GoalType goal, int slot, Filters filters) {}

    /** 캐시에는 엔티티 대신 id 만 둔다 — 요청마다 새로 읽은 분류 트리에서 다시 찾는다. */
    private record CachedPick(long majorId, long chipId, long productId) {}

    private record LeaderEntry(java.time.Instant version, List<CachedPick> picks) {}

    /**
     * 칩별 1위 제품 — 열린 칩 전부를 쿼리 한 번으로 뽑지만 제품 전체를 훑어 가볍지는 않다. 카드(♡ 등 사람마다 다른 값)는 매번 붙인다.
     * <ul>
     *   <li>필터 없는 조합(목표 2 × 칼로리 구간 4): LeaderWarmer 가 서버 시작 때와 주기마다 미리 만든다.
     *       요청은 늘 들고 있는 값을 쓰고 직접 계산하지 않는다(아직 없을 때만 계산)</li>
     *   <li>필터 조합: 처음 요청에서 계산하고 칩 통계와 같은 주기(10분 · 적재 때 비움)로 들고 있는다</li>
     * </ul>
     */
    private final Map<LeaderKey, LeaderEntry> leaderCache = new java.util.concurrent.ConcurrentHashMap<>();

    private static final int LEADER_CACHE_MAX = 500;

    /** 필터 없는 조합을 새로 계산해 바꿔 넣는다 (LeaderWarmer). */
    @Transactional(readOnly = true)
    public void warmLeaders(GoalType goal, EerBand band) {
        int slot = EerBand.slot(goal, band);
        java.time.Instant version = chipStats.version();
        List<CachedPick> picks = computeLeaderPicks(tree(), goal, slot, Filters.NONE);
        leaderCache.put(new LeaderKey(goal, slot, Filters.NONE), new LeaderEntry(version, picks));
    }

    private Map<Category, List<Pick>> leaderPicks(Tree tree, GoalType goal, int slot, Filters filters) {
        java.time.Instant version = chipStats.version();
        LeaderKey key = new LeaderKey(goal, slot, filters);
        LeaderEntry hit = leaderCache.get(key);
        List<CachedPick> cached;
        if (hit != null && (filters.isEmpty() || java.util.Objects.equals(hit.version(), version))) {
            cached = hit.picks();
        } else {
            cached = computeLeaderPicks(tree, goal, slot, filters);
            if (leaderCache.size() >= LEADER_CACHE_MAX) {
                leaderCache.keySet().removeIf(k -> !k.filters().isEmpty());   // 미리 만든 기본 조합은 남긴다
            }
            leaderCache.put(key, new LeaderEntry(version, cached));
        }

        Map<Long, Category> byId = new HashMap<>();
        tree.all().forEach(c -> byId.put(c.getId(), c));
        Map<Category, List<Pick>> byMajor = new LinkedHashMap<>();
        for (CachedPick p : cached) {
            Category major = byId.get(p.majorId()), chip = byId.get(p.chipId());
            if (major == null || chip == null) continue;
            byMajor.computeIfAbsent(major, m -> new ArrayList<>()).add(new Pick(chip, p.productId()));
        }
        return byMajor;
    }

    private List<CachedPick> computeLeaderPicks(Tree tree, GoalType goal, int slot, Filters filters) {
        // 열린 중분류 전부의 1위를 쿼리 한 번으로 뽑고, 대분류마다 탭 순서로 앞 3개를 고른다(1위가 없는 칩은 다음 칩이 채운다)
        Map<Category, List<Category>> candidates = new LinkedHashMap<>();
        List<Long> chipIds = new ArrayList<>();
        for (Category major : tree.majors()) {
            List<Category> chips = tabs(tree, major).stream()
                    .filter(c -> !c.isAggregate() && chipStats.stat(c.getId()).open())
                    .toList();
            candidates.put(major, chips);
            chips.forEach(c -> chipIds.add(c.getId()));
        }
        Map<Long, List<Long>> tops = listQuery.topPerChip(chipIds, filters, goal, slot, 1);

        List<CachedPick> out = new ArrayList<>();
        candidates.forEach((major, chips) -> {
            int n = 0;
            for (Category c : chips) {
                List<Long> top = tops.get(c.getId());
                if (top == null || top.isEmpty()) continue;
                out.add(new CachedPick(major.getId(), c.getId(), top.get(0)));
                if (++n == LEADER_CHIPS) break;
            }
        });
        return List.copyOf(out);
    }

    // ── GET /rankings/filters · /rankings/brands ──────────────────────────────────

    /** code 가 없으면(첫 화면 · 종류를 고르지 않았을 때) 순위에 보이는 제품 전체에서 센다. */
    @Transactional(readOnly = true)
    public FilterSheetResponse filters(String code, Filters filters) {
        Scope scope = scope(code);
        String key = cacheKey(code);
        // 전체 · 필터에 맞는 수 · 영양 칩 · 판매처를 쿼리 한 번으로, 브랜드는 따로 한 번 (예전에는 4번 이상)
        ProductListQuery.SheetCounts counts = cache.get(List.of("sheet", key, filters), chipStats.version(),
                () -> listQuery.sheetCounts(scope, filters));
        List<NutrientChip> nutrients = new ArrayList<>();
        for (FilterChip c : FilterChip.values()) {
            long n = counts.chips().getOrDefault(c, 0L);
            boolean hidden = n < FilterChip.HIDE_BELOW_COUNT || (counts.total() > 0 && (double) n / counts.total() > FilterChip.HIDE_ABOVE_RATIO);
            nutrients.add(new NutrientChip(c.name(), c.label(), c.rule(), n, hidden));
        }

        List<ProductListQuery.BrandCount> brands = brandCounts(key, scope);
        List<BrandItem> top = brands.stream().filter(ProductListQuery.BrandCount::confirmed).limit(TOP_BRANDS)
                .map(b -> new BrandItem(b.name(), b.count())).toList();

        List<SellerCount> sellers = new ArrayList<>();
        for (Seller s : Seller.values()) {
            sellers.add(new SellerCount(s.name(), s.label(), counts.sellers().getOrDefault(s, 0L), s.available()));
        }
        return new FilterSheetResponse(counts.matched(), nutrients, new Brands(top, brands.size()), sellers,
                ingredientSections(ingredientChips(code)));
    }

    /** 그 범위에 띄울 원재료 칩(화면 순서) — 칩 코드면 그 칩, 대분류 코드면 대분류 전체, 없으면 첫 화면. 판정 전이면 빈 목록. */
    private List<IngredientFlagService.Shown> ingredientChips(String code) {
        IngredientFlagService.Index index = ingredientFlags.index();
        if (code == null || code.isBlank()) return index.all();
        Category c = tree().byCode(code.trim());
        if (c == null) return List.of();
        return c.getParent() == null ? index.major(c.getId()) : index.chip(c.getId());
    }

    /** 칸 → 줄 → 칩. 띄울 칩이 없는 줄 · 칸은 빼고, 다 빠지면 빈 목록(프론트가 원재료 탭과 2-2 칩 「원재료」를 숨긴다). */
    static List<IngredientSection> ingredientSections(List<IngredientFlagService.Shown> shown) {
        Map<IngredientChip.Section, Map<IngredientChip.Row, List<IngredientChipItem>>> grouped = new java.util.EnumMap<>(IngredientChip.Section.class);
        for (IngredientFlagService.Shown s : shown) {
            IngredientChip c = s.chip();
            grouped.computeIfAbsent(c.section(), k -> new java.util.EnumMap<>(IngredientChip.Row.class))
                    .computeIfAbsent(c.row(), k -> new ArrayList<>())
                    .add(new IngredientChipItem(c.name(), c.label(), c.rule()));
        }
        List<IngredientSection> out = new ArrayList<>();
        grouped.forEach((section, rows) -> {
            List<IngredientRow> rs = new ArrayList<>();
            rows.forEach((row, chips) -> rs.add(new IngredientRow(row.name(), row.label(), List.copyOf(chips))));
            out.add(new IngredientSection(section.name(), section.label(), List.copyOf(rs)));
        });
        return out;
    }

    private List<ProductListQuery.BrandCount> brandCounts(String key, Scope scope) {
        return cache.get(List.of("brands", key), chipStats.version(), () -> listQuery.brandCounts(scope));
    }

    /** code 가 없으면 순위에 보이는 제품 전체의 브랜드. */
    @Transactional(readOnly = true)
    public BrandListResponse brands(String code, String q) {
        String needle = q == null ? "" : q.trim();
        List<BrandItem> items = brandCounts(cacheKey(code), scope(code)).stream()
                .filter(b -> needle.isEmpty() || b.name().contains(needle))
                .sorted(Comparator.comparing(ProductListQuery.BrandCount::name))
                .map(b -> new BrandItem(b.name(), b.count()))
                .toList();
        return new BrandListResponse(items.size(), items);
    }

    // ── 요청 파라미터 ──────────────────────────────────────────────────────────────

    public static Filters filters(List<String> brands, List<String> nutrients, List<String> sellers) {
        return filters(brands, nutrients, sellers, null);
    }

    /** 원재료는 같은 칩을 여러 번 보내도 한 번. 순서를 맞춰 캐시 키가 고른 순서에 따라 갈리지 않게 한다. */
    public static Filters filters(List<String> brands, List<String> nutrients, List<String> sellers, List<String> ingredients) {
        return new Filters(
                brands == null ? List.of() : brands.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList(),
                nutrients == null ? List.of() : nutrients.stream().filter(s -> !s.isBlank()).map(FilterChip::from).distinct().toList(),
                sellers == null ? List.of() : sellers.stream().filter(s -> !s.isBlank()).map(Seller::from).distinct().toList(),
                ingredients == null ? List.of() : ingredients.stream().filter(s -> !s.isBlank()).map(IngredientChip::from).distinct().sorted().toList());
    }

    // ── 내부 ─────────────────────────────────────────────────────────────────────

    /** 랭킹에 보이는 분류 — 숨긴 분류(「기타」)는 처음부터 뺀다. */
    private record Tree(List<Category> all) {
        Tree {
            all = all.stream().filter(c -> !c.isHidden()).toList();
        }

        List<Category> majors() {
            return all.stream()
                    .filter(c -> c.getParent() == null && c.getCode() != null && c.getCode().length() == 2)
                    .sorted(ORDER).toList();
        }

        List<Category> chipsOf(Category major) {
            return all.stream()
                    .filter(c -> c.getParent() != null && c.getParent().getId().equals(major.getId()) && c.getCode() != null)
                    .sorted(ORDER).toList();
        }

        Category byCode(String code) {
            return all.stream().filter(c -> code.equals(c.getCode())).findFirst().orElse(null);
        }
    }

    /** 칩 탭 순서 — 그 칩에 보이는 제품이 많은 순(SRCH_007), 같으면 시드 순서. */
    private List<Category> tabs(Tree tree, Category major) {
        return tree.chipsOf(major).stream()
                .sorted(Comparator.comparingLong((Category c) -> chipStats.stat(c.getId()).total()).reversed().thenComparing(ORDER))
                .toList();
    }

    private static final Comparator<Category> ORDER =
            Comparator.comparingInt(Category::getDisplayOrder).thenComparing(Category::getCode);

    private Tree tree() {
        return new Tree(categoryRepository.findAllByIsActiveTrue());
    }

    private Category openChip(String code) {
        if (code == null || code.isBlank()) {
            throw new CustomException(ErrorCode.BAD_REQUEST, "category(칩 코드)는 필수입니다.");
        }
        Category c = tree().byCode(code.trim());
        if (c == null || c.getParent() == null) {
            throw new CustomException(ErrorCode.RESOURCE_NOT_FOUND, "없는 분류입니다.");
        }
        if (!chipStats.stat(c.getId()).open()) {
            throw new CustomException(ErrorCode.RANKING_NOT_OPEN);
        }
        return c;
    }

    /** 칩 코드면 그 칩, 대분류 코드면 대분류 전체. */
    /** 필터 시트 · 브랜드 목록의 범위 — 분류 코드가 없으면 전체. */
    private Scope scope(String code) {
        if (code == null || code.isBlank()) return Scope.all();
        Category c = tree().byCode(code.trim());
        if (c == null) throw new CustomException(ErrorCode.RESOURCE_NOT_FOUND, "없는 분류입니다.");
        return c.getParent() == null ? Scope.major(c.getId()) : Scope.chip(c.getId());
    }

    private static String cacheKey(String code) {
        return code == null || code.isBlank() ? "*" : code.trim();
    }

    private Chip chip(Category c) {
        ChipStatsService.Stat s = chipStats.stat(c.getId());
        return new Chip(c.getCode(), c.getName(), c.isAggregate(), s.total(), s.analyzed(), s.open());
    }

    private static CategoryInfo info(Category c) {
        Category m = c.getParent();
        return new CategoryInfo(c.getCode(), c.getName(), m == null ? null : m.getCode(), m == null ? null : m.getName());
    }

    private Coverage coverage(Category c) {
        ChipStatsService.Stat s = chipStats.stat(c.getId());
        return new Coverage(s.total(), s.analyzed(), chipStats.updatedAt());
    }

    /**
     * 순위 번호 — 지금 정렬을 따른다. 「점수 높은 순」이면 보이는 점수가 같은 제품은 같은 번호, 다음 번호는 건너뛴다(1, 1, 3 · 11-27).
     * 추천순 · 인기순 등 다른 정렬은 차례대로(공동 순위 없음 · SRCH_007).
     * firstHigher: 이 쪽 첫 제품보다 점수가 높은 제품 수 (앞 쪽에서 이어지는 공동 순위용, 첫 쪽이면 0).
     */
    static List<Item> ranked(List<ProductCard> cards, int offset, ListSort sort, GoalType goal,
                             java.util.function.LongSupplier firstHigher) {
        List<Item> out = new ArrayList<>(cards.size());
        if (sort != ListSort.SCORE) {
            for (int i = 0; i < cards.size(); i++) out.add(new Item(offset + i + 1, cards.get(i)));
            return out;
        }
        BigDecimal prev = null;
        int rank = 0;
        for (int i = 0; i < cards.size(); i++) {
            BigDecimal score = score(cards.get(i), goal);
            if (i == 0) {
                rank = offset == 0 ? 1 : (int) firstHigher.getAsLong() + 1;
            } else if (score == null || prev == null || score.compareTo(prev) != 0) {
                rank = offset + i + 1;
            }
            prev = score;
            out.add(new Item(rank, cards.get(i)));
        }
        return out;
    }

    private long scoreRankBase(Category chip, Filters filters, GoalType goal, EerBand band, List<ProductCard> cards) {
        BigDecimal first = cards.isEmpty() ? null : score(cards.get(0), goal);
        if (first == null) return 0;
        int slot = EerBand.slot(goal, band);
        Long n = cache.get(List.of("higher", chip.getId(), goal, slot, filters, first), chipStats.version(),
                () -> listQuery.higherCount(Scope.chip(chip.getId()), filters, goal, slot, first));
        return n;
    }

    private static BigDecimal score(ProductCard card, GoalType goal) {
        if (card.goals() == null) return null;
        return card.goals().stream().filter(g -> goal.name().equals(g.goal()))
                .map(ProductCard.GoalGrade::score).findFirst().orElse(null);
    }

    private static GoalType goal(String raw) {
        return raw == null || raw.isBlank() ? GoalType.DEFAULT : GoalType.from(raw);
    }

    /**
     * 캐시 키에 넣는 값. 인기순: 바꾸는 날 전이면 지금 {@link #POPULAR_REFRESH_MINUTES}분 구간 번호(쿠팡 판매 상태가 바뀐다),
     * 바꾸는 날부터는 새벽 계산 판 번호(판이 바뀔 때만 순서가 바뀐다). 그 밖은 0.
     */
    static String freshness(ListSort sort, SortContext ctx) {
        if (sort != ListSort.POPULAR) return "0";
        if (ctx.popularSwitched()) return "s" + ctx.snapshotId();
        return "t" + System.currentTimeMillis() / (POPULAR_REFRESH_MINUTES * 60_000);
    }
}