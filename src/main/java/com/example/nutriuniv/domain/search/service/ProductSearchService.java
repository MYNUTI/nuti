package com.example.nutriuniv.domain.search.service;

import com.example.nutriuniv.domain.body.service.KcalBandResolver;
import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.common.security.Actor;
import com.example.nutriuniv.common.security.Owner;
import com.example.nutriuniv.common.util.EditDistance;
import com.example.nutriuniv.common.util.SearchNormalizer;
import com.example.nutriuniv.domain.category.entity.Category;
import com.example.nutriuniv.domain.category.repository.CategoryRepository;
import com.example.nutriuniv.domain.consent.service.OwnerResolver;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.grade.calc.EerBand;
import com.example.nutriuniv.domain.product.dto.ProductCard;
import com.example.nutriuniv.domain.product.enums.ListSort;
import com.example.nutriuniv.domain.product.repository.ProductListQuery;
import com.example.nutriuniv.domain.product.service.ProductCardService;
import com.example.nutriuniv.domain.search.dto.SearchResponse;
import com.example.nutriuniv.domain.search.repository.ProductSearchRepository;
import com.example.nutriuniv.domain.search.repository.ProductSearchRepository.Candidate;
import com.example.nutriuniv.domain.search.repository.ProductSearchRepository.Predicate;
import com.example.nutriuniv.domain.sort.SortContext;
import com.example.nutriuniv.domain.sort.SortContextResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 이름 검색 (v3 SRCH_001 · SRCH_004 · SRCH_005).
 * <ul>
 *   <li>정확 · 부분 일치(이름 · 브랜드 · 공백 무시 · 초성)와 비슷한 이름(pg_trgm) · 사전 동의어를 한 목록으로 — 정렬 6가지, 20개씩</li>
 *   <li>목표는 요청으로만 받는다(저장 · 기록하지 않음). 없으면 감량. 카드는 두 목표 점수를 다 싣는다</li>
 *   <li>단종 · 생산 중단 · 점수 없음도 결과에 넣는다(배지). 점수 없음은 맨 뒤</li>
 *   <li>정렬을 고르지 않으면 추천순(12-06). 추천순 · 인기순 규칙은 ListSort</li>
 *   <li>추천순 첫 12칸은 한 브랜드 3칸까지(BrandSpread) — 검색어가 브랜드 이름과 같으면 나누지 않는다</li>
 *   <li>다음 페이지는 첫 페이지의 snapshotId · sortVersion 을 다시 받아 같은 판 · 같은 규칙으로 정한다</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ProductSearchService {

    public static final int MAX_QUERY_LENGTH = 30;
    public static final int MAX_PAGE_SIZE = 50;
    private static final int SAME_CATEGORY_TOP = 5;
    /** 브랜드 이름 목록을 다시 읽는 주기 — 브랜드는 적재 · 운영자 수정 때만 바뀐다. */
    private static final long BRAND_NAMES_TTL_MS = 10 * 60_000;

    private final KcalBandResolver kcalBandResolver;
    private final ProductSearchRepository searchRepository;
    private final ProductListQuery listQuery;
    private final ProductCardService cardService;
    private final CategoryRepository categoryRepository;
    private final OwnerResolver ownerResolver;
    private final SearchDictionaryService dictionary;
    private final SearchSettingService settings;
    private final SortContextResolver sortContextResolver;

    private volatile Set<String> brandNames = Set.of();
    private volatile long brandNamesLoadedAt;

    @Transactional(readOnly = true)
    public SearchResponse search(String q, String goalParam, String sortParam, int page, int size, Actor actor) {
        return search(q, goalParam, sortParam, page, size, null, null, actor);
    }

    @Transactional(readOnly = true)
    public SearchResponse search(String q, String goalParam, String sortParam, int page, int size,
                                 Long snapshot, Integer sortVersion, Actor actor) {
        String raw = q == null ? "" : q.trim();
        if (raw.isEmpty()) {
            throw new CustomException(ErrorCode.BAD_REQUEST, "검색어(q)는 필수입니다.");
        }
        if (raw.length() > MAX_QUERY_LENGTH) {
            throw new CustomException(ErrorCode.BAD_REQUEST, "검색어는 " + MAX_QUERY_LENGTH + "자 이하여야 합니다.");
        }
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM, "page는 0 이상, size는 1~" + MAX_PAGE_SIZE + "이어야 합니다.");
        }
        String normalized = SearchNormalizer.normalize(raw);
        if (normalized.isEmpty()) {
            throw new CustomException(ErrorCode.BAD_REQUEST, "검색어에 글자나 숫자가 없습니다.");
        }
        String chosung = SearchNormalizer.isChosungQuery(raw) ? SearchNormalizer.chosung(raw) : null;
        GoalType goal = goalParam == null || goalParam.isBlank() ? GoalType.DEFAULT : GoalType.from(goalParam);
        EerBand band = kcalBandResolver.resolve(actor);
        int slot = EerBand.slot(goal, band);
        ListSort sort = ListSort.from(sortParam, ListSort.SEARCH_DEFAULT);
        Owner owner = ownerResolver.resolveOrNull(actor);
        SortContext sortContext = sortContextResolver.resolve(actor, page, snapshot, sortVersion);
        if (isBrandName(normalized)) sortContext = sortContext.withoutBrandSpread();

        Predicate exact = searchRepository.exactPredicate(raw, normalized, chosung);
        searchRepository.setSimilarityLimit(settings.similarityThreshold());
        ProductListQuery.Scope scope = searchRepository.matchScope(exact, normalized, dictionary.expand(normalized));

        // 이름 전체 일치 — 정렬과 상관없이 맨 위 한 칸 (묶음 ①)
        Long pinnedId = chosung == null ? searchRepository.pinnedId(normalized, goal, slot).orElse(null) : null;
        ProductListQuery.Page hits = listQuery.page(scope, false, ProductListQuery.Filters.NONE, goal, slot, sort, sortContext,
                pinnedId, size, page * size);

        List<Long> ids = new ArrayList<>(hits.ids());
        if (pinnedId != null && page == 0) ids.add(0, pinnedId);
        List<ProductCard> cards = cardService.cards(ids, goal, band, owner, sort);
        ProductCard pinned = null;
        if (pinnedId != null && page == 0 && !cards.isEmpty() && cards.get(0).productId().equals(pinnedId)) {
            pinned = cards.get(0);
            cards = cards.subList(1, cards.size());
        }
        long total = hits.total() + (pinnedId != null ? 1 : 0);

        // 0건 — 오타 교정 · 추정 종류의 점수 상위
        String didYouMean = null;
        List<ProductCard> sameCategoryTop = List.of();
        boolean noResult = total == 0;
        if (noResult) {
            Optional<Candidate> best = searchRepository.bestSimilar(normalized);
            didYouMean = didYouMean(normalized, best.orElse(null));
            if (best.isPresent() && best.get().categoryId() != null) {
                List<Long> top = searchRepository.topInCategory(best.get().categoryId(), goal, slot, SAME_CATEGORY_TOP);
                sameCategoryTop = cardService.cards(top, goal, band, owner, ListSort.SCORE);
            }
        }

        return new SearchResponse(raw, goal.name(), band.kcal(), sort.name(), sort.label(), total, page, size,
                (long) (page + 1) * size < hits.total(), pinned, categoryLink(normalized), cards,
                didYouMean, sameCategoryTop, noResult, sortContext.ruleVersion(), sortContext.snapshotIdOrNull());
    }

    /** 검색어가 브랜드 이름과 같은가 (공백 · 특수문자 무시). 이름 목록은 {@link #BRAND_NAMES_TTL_MS}마다 다시 읽는다. */
    boolean isBrandName(String normalized) {
        long now = System.currentTimeMillis();
        if (now - brandNamesLoadedAt > BRAND_NAMES_TTL_MS) {
            try {
                brandNames = listQuery.brandNames().stream().map(SearchNormalizer::normalize)
                        .filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
            } catch (RuntimeException e) {
                // 못 읽으면 직전 목록 그대로 — 브랜드 나누기를 한 번 더 할 뿐 목록은 정상
            }
            brandNamesLoadedAt = now;
        }
        return brandNames.contains(normalized);
    }

    /** 검색어가 중분류(또는 합산 칩) 이름과 같으면 그 순위로 가는 길. */
    private SearchResponse.CategoryLink categoryLink(String normalized) {
        for (Category c : categoryRepository.findAll()) {
            if (!c.isActive() || c.getCode() == null || (c.getDepth() < 2 && !c.isAggregate())) continue;
            if (normalized.equals(SearchNormalizer.normalize(c.getName()))) {
                return new SearchResponse.CategoryLink(c.getCode(), c.getName());
            }
        }
        return null;
    }

    /** 오타 교정 — 편집거리 ≤ 상한이고, 교정한 결과로 실제 검색되는 것이 있을 때만. 사전 → 가장 비슷한 제품명 순. */
    private String didYouMean(String normalized, Candidate best) {
        int maxDistance = settings.didYouMeanMaxDistance();
        for (String word : dictionary.correctionCandidates(normalized, maxDistance)) {
            if (searchRepository.count(searchRepository.exactPredicate(word, word, null)) > 0) {
                return word;
            }
        }
        if (best != null && best.nameNormalized() != null
                && EditDistance.within(normalized, best.nameNormalized(), maxDistance)) {
            return best.name();
        }
        return null;
    }
}