package com.example.nutriuniv.domain.admin.service;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.domain.admin.dto.AdminCoupangBulkSyncResponse;
import com.example.nutriuniv.domain.admin.dto.AdminCoupangLinkPageResponse;
import com.example.nutriuniv.domain.admin.dto.AdminCoupangLinkResponse;
import com.example.nutriuniv.domain.admin.dto.AdminCoupangSyncResponse;
import com.example.nutriuniv.domain.coupang.client.CoupangApiClient;
import com.example.nutriuniv.domain.coupang.dto.CoupangProductData;
import com.example.nutriuniv.domain.coupang.dto.CoupangSearchResponse;
import com.example.nutriuniv.domain.coupang.entity.CoupangLink;
import com.example.nutriuniv.domain.coupang.repository.CoupangLinkRepository;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Candidate;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Choice;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Keywords;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Search;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Subject;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Verdict;
import com.example.nutriuniv.domain.link.entity.PurchaseMatchType;
import com.example.nutriuniv.domain.product.entity.Product;
import com.example.nutriuniv.domain.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 쿠팡 연결 운영 (DATA_006 · 11-24).
 * <ul>
 *   <li>연결: 브랜드 + 이름 등 검색어 여러 개로 쿠팡을 검색하고, 이름 · 맛 · 브랜드 · 분류 규칙으로 같은 상품을 고른다.
 *       1개 용량과 개수가 같으면 같은 용량, 다르거나 모르면 다른 용량으로 잇고, 자동 연결 조건을 못 넘으면
 *       확인 대기(REVIEW)로 둔다 — {@link CoupangMatchRules} (12-23)</li>
 *   <li>확인: 운영자가 REVIEW 후보를 같은 용량 / 다른 용량 / 아님으로 정한다</li>
 *   <li>가격 새로 받기: 연결한 상품을 다시 검색해 판매가 · 조회한 날을 새로 받는다. 쿠팡 응답에 품절 칸이 없어서,
 *       검색은 됐는데 연결한 상품이 두 번 이어서 안 나오면 「판매 상태 확인 못 함」(가격 숨김 · 버튼은 쿠팡 검색 결과).
 *       API 오류는 세지 않고 직전 값을 그대로 둔다</li>
 * </ul>
 * 일괄 작업은 쿠팡 호출 앞마다 3초 쉰다(분당 50회 한도 대비 · 1분 20회).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminCoupangService {

    private static final Set<String> ALLOWED_STATUSES =
            Set.of(CoupangLink.LINKED, CoupangLink.UNLINKED, CoupangLink.FAILED, CoupangLink.REVIEW);
    private static final long THROTTLE_MS = 3000;
    /** 일괄 작업 중에도 이만큼 처리할 때마다(약 30분) 바뀐 것이 있으면 랭킹에 반영한다. */
    private static final int NOTIFY_EVERY = 600;

    private final CoupangLinkRepository coupangLinkRepository;
    private final ProductRepository productRepository;
    private final CoupangApiClient coupangApiClient;
    private final ApplicationEventPublisher events;

    /** 운영자 확인 결과. */
    public enum ReviewDecision { SAME, OTHER, REJECT }

    @FunctionalInterface
    interface Searcher {
        CoupangSearchResponse.SearchData search(String keyword) throws InterruptedException;
    }

    // ── GET /admin/coupang/links ──────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public AdminCoupangLinkPageResponse getCoupangLinks(String status, int page, int size) {
        if (page < 0 || size <= 0) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM, "page는 0 이상, size는 1 이상이어야 합니다.");
        }
        if (status != null && !ALLOWED_STATUSES.contains(status.toUpperCase())) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM, "허용되지 않는 status 값입니다. (LINKED / UNLINKED / FAILED / REVIEW)");
        }

        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "updatedAt"));
        Page<CoupangLink> linkPage = (status == null)
                ? coupangLinkRepository.findAll(pageable)
                : coupangLinkRepository.findByLinkStatus(status.toUpperCase(), pageable);

        return AdminCoupangLinkPageResponse.builder()
                .total(linkPage.getTotalElements())
                .items(linkPage.getContent().stream().map(AdminCoupangLinkResponse::from).toList())
                .build();
    }

    // ── POST /admin/coupang/sync/{productId} ──────────────────────────────────────

    @Transactional
    public AdminCoupangSyncResponse syncCoupangLink(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new CustomException(ErrorCode.RESOURCE_NOT_FOUND, "존재하지 않는 상품입니다."));
        CoupangLink link = coupangLinkRepository.findByProduct(product)
                .orElseGet(() -> coupangLinkRepository.save(CoupangLink.createDefault(product)));
        changed("sync " + productId);
        try {
            match(link, product, coupangApiClient::searchProduct, "CoupangSync");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("[CoupangSync] 쿠팡 API 연동 실패 - productId: {}, error: {}", productId, e.getMessage());
            link.syncFailed();
        }
        return AdminCoupangSyncResponse.from(link);
    }

    // ── POST /admin/coupang/sync · /admin/coupang/retry ───────────────────────────

    public AdminCoupangBulkSyncResponse bulkSyncCoupangLinks() {
        List<CoupangLink> targets = coupangLinkRepository.findAllByLinkStatus(CoupangLink.UNLINKED);
        log.info("[CoupangBulkSync] UNLINKED 연결 대상 수: {}", targets.size());
        return processBulk(targets, "CoupangBulkSync");
    }

    public AdminCoupangBulkSyncResponse retryCoupangLinks() {
        List<CoupangLink> targets = coupangLinkRepository.findAllByLinkStatus(CoupangLink.FAILED);
        log.info("[CoupangRetry] FAILED 재시도 시작 — 대상: {}건, 호출 간격: 3초", targets.size());
        return processBulk(targets, "CoupangRetry");
    }

    private AdminCoupangBulkSyncResponse processBulk(List<CoupangLink> targets, String logTag) {
        int linked = 0, review = 0, failed = 0, idx = 0, linkedSinceNotify = 0;
        for (CoupangLink link : targets) {
            idx++;
            if (idx % NOTIFY_EVERY == 0 && linked > linkedSinceNotify) {
                linkedSinceNotify = linked;
                changed(logTag + " " + idx);
            }
            Product product = link.getProduct();
            try {
                Verdict d = match(link, product, this::throttledSearch, logTag);
                if (d == Verdict.SAME || d == Verdict.OTHER) linked++;
                else if (d == Verdict.REVIEW) review++;
                else failed++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("[{}] 사용자 중단 — 진행 {}/{}, 연결 {}, 확인 대기 {}, 실패 {}", logTag, idx - 1, targets.size(), linked, review, failed);
                break;
            } catch (Exception e) {
                log.error("[{}] 예외 — productId={}, error={}", logTag, product.getId(), e.getMessage());
                link.syncFailed();
                failed++;
            }
            coupangLinkRepository.save(link);
        }
        if (linked > linkedSinceNotify) changed(logTag);
        log.info("[{}] 완료 — 전체: {}, 연결: {}, 확인 대기: {}, 실패: {}", logTag, targets.size(), linked, review, failed);
        return AdminCoupangBulkSyncResponse.builder()
                .totalCount(targets.size())
                .successCount(linked)
                .reviewCount(review)
                .failCount(failed)
                .build();
    }

    /**
     * 검색어를 차례로 모두 검색하고 {@link CoupangMatchRules} 로 고른다. 못 찾으면 짧은 제조사 이름 + 이름으로 한 번 더.
     * 고른 결과대로 링크를 바꾸고 판정을 돌려준다. 제품 하나에 검색 1–5번(쇼핑몰 제품 17,901개로 셈 · 평균 2.1번).
     */
    private Verdict match(CoupangLink link, Product product, Searcher searcher, String logTag) throws InterruptedException {
        Subject subject = subjectOf(product);
        Keywords keywords = CoupangMatchRules.keywords(subject);
        List<Search<CoupangProductData>> searches = new ArrayList<>();
        Map<String, String> landing = new HashMap<>();
        int errors = 0;
        for (String kw : keywords.main()) errors += searchInto(searcher, kw, searches, landing, logTag, product.getId());
        Choice<CoupangProductData> choice = CoupangMatchRules.decide(subject, searches, AdminCoupangService::candidateOf);
        if (choice.verdict() == Verdict.NONE && keywords.fallback() != null) {
            errors += searchInto(searcher, keywords.fallback(), searches, landing, logTag, product.getId());
            choice = CoupangMatchRules.decide(subject, searches, AdminCoupangService::candidateOf);
        }
        if ((choice.verdict() == Verdict.SAME || choice.verdict() == Verdict.OTHER) && hasContentSibling(product)) {
            choice = CoupangMatchRules.holdContentSibling(choice);
        }
        if (choice.verdict() == Verdict.NONE) {
            link.syncFailed();
            log.warn("[{}] productId={} — 같은 상품 못 찾음(결과 있는 검색어 {} · 쿠팡 오류 {}번)",
                    logTag, product.getId(), searches.stream().map(Search::keyword).toList(), errors);
            return Verdict.NONE;
        }
        CoupangProductData c = choice.item();
        String landingUrl = landing.get(choice.keyword());
        if (choice.verdict() == Verdict.REVIEW) {
            link.syncReview(String.valueOf(c.getProductId()), c.getProductName(), c.getProductUrl(), landingUrl,
                    c.getProductImage(), c.getProductPrice(), c.getIsRocket(), c.getIsFreeShipping());
        } else {
            link.syncSuccess(String.valueOf(c.getProductId()), c.getProductName(), c.getProductUrl(), landingUrl,
                    c.getProductImage(), c.getProductPrice(), c.getIsRocket(), c.getIsFreeShipping());
            // 용량을 모르는 다른 용량 연결은 자동 판정에 맡기면 「이름 검색」으로 보이므로 다른 용량이라고 적어 둔다
            if (choice.verdict() == Verdict.OTHER) link.overrideMatchType(PurchaseMatchType.OTHER_SIZE.name());
            product.updateImageUrl(c.getProductImage());
        }
        link.useKeyword(choice.keyword());
        log.info("[{}] productId={} — {} ({}, keyword='{}', 쿠팡='{}')",
                logTag, product.getId(), choice.verdict(), choice.reason(), choice.keyword(), c.getProductName());
        return choice.verdict();
    }

    /**
     * 함량만 다른 형제 제품이 DB 에 있나 — 이름에 함량 표기가 있는 제품만 찾아본다(같은 브랜드 · 브랜드가 없으면 같은 제조사).
     * 있으면 쿠팡 상품명으로는 어느 판인지 못 가리므로 자동 연결하지 않고 확인 대기로 둔다.
     */
    private boolean hasContentSibling(Product product) {
        // 조회 글자는 함량 표기 앞 이름의 가장 긴 한글 덩어리 — 띄어쓰기 · 전각 · 대소문자가 달라도 형제를 가져오고, 정확한 비교는 hasContentSibling 이 한다.
        // 한글이 없으면 빈 글자라 같은 브랜드(없으면 같은 제조사) 제품을 모두 가져온다
        String probe = CoupangMatchRules.siblingProbe(product.getName());
        if (probe == null) return false;
        String pattern = "%" + probe.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        List<String> names;
        if (product.getBrand() != null) {
            names = productRepository.findNamesForContentSibling(product.getId(), product.getBrand(), pattern);
        } else if (product.getMaker() != null && !product.getMaker().isBlank()) {
            names = productRepository.findNamesForContentSiblingByMaker(product.getId(), product.getMaker(), pattern);
        } else {
            return false;
        }
        return CoupangMatchRules.hasContentSibling(product.getName(), names);
    }

    private static Subject subjectOf(Product product) {
        String brand = product.getBrand() == null ? null : product.getBrand().getName();
        return new Subject(product.getName(), brand, product.getMaker());
    }

    private static Candidate candidateOf(CoupangProductData c) {
        return new Candidate(c.getProductName(), c.getCategoryName());
    }

    /**
     * 검색 한 번 — 결과가 있으면 searches 에 더한다. 쿠팡 API 오류는 로그만 남기고 1 을 돌려준다
     * (검색어가 여러 개라 하나가 실패해도 다른 검색 결과로 고른다). 중단(InterruptedException)은 그대로 올린다.
     */
    private static int searchInto(Searcher searcher, String keyword, List<Search<CoupangProductData>> searches,
                                  Map<String, String> landing, String logTag, Long productId) throws InterruptedException {
        CoupangSearchResponse.SearchData data;
        try {
            data = searcher.search(keyword);
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            log.warn("[{}] productId={} keyword='{}' — 쿠팡 검색 실패: {}", logTag, productId, keyword, e.getMessage());
            return 1;
        }
        if (data == null || data.getProductData() == null || data.getProductData().isEmpty()) return 0;
        searches.add(new Search<>(keyword, data.getProductData()));
        landing.put(keyword, data.getLandingUrl());
        return 0;
    }

    // ── POST /admin/coupang/links/{productId}/review ──────────────────────────────

    /** 확인 대기 후보를 운영자가 정한다 — 같은 용량 · 다른 용량이면 연결, 아니면 찾지 못함(FAILED). */
    @Transactional
    public AdminCoupangSyncResponse review(Long productId, ReviewDecision decision) {
        if (decision == null) throw new CustomException(ErrorCode.VALIDATION_FAILED, "decision 은 SAME / OTHER / REJECT 중 하나입니다.");
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new CustomException(ErrorCode.RESOURCE_NOT_FOUND, "존재하지 않는 상품입니다."));
        CoupangLink link = coupangLinkRepository.findByProduct(product)
                .filter(l -> CoupangLink.REVIEW.equals(l.getLinkStatus()))
                .orElseThrow(() -> new CustomException(ErrorCode.STATE_CONFLICT, "확인 대기(REVIEW) 중인 쿠팡 연결이 없습니다."));
        if (decision != ReviewDecision.REJECT) changed("review " + productId);
        switch (decision) {
            case SAME -> link.resolveReview(PurchaseMatchType.EXACT.name());
            case OTHER -> link.resolveReview(PurchaseMatchType.OTHER_SIZE.name());
            case REJECT -> link.resolveReview(null);
        }
        if (decision != ReviewDecision.REJECT) product.updateImageUrl(link.getCoupangImageUrl());
        return AdminCoupangSyncResponse.from(link);
    }

    // ── POST /admin/coupang/refresh · /admin/coupang/refresh/{productId} ──────────

    /** 연결된 상품 하나의 판매가를 새로 받는다. */
    @Transactional
    public AdminCoupangSyncResponse refresh(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new CustomException(ErrorCode.RESOURCE_NOT_FOUND, "존재하지 않는 상품입니다."));
        CoupangLink link = coupangLinkRepository.findByProduct(product)
                .filter(l -> CoupangLink.LINKED.equals(l.getLinkStatus()))
                .orElseThrow(() -> new CustomException(ErrorCode.STATE_CONFLICT, "연결(LINKED)된 쿠팡 상품이 없습니다."));
        boolean unknownBefore = link.saleUnknown();
        try {
            refreshOne(link, coupangApiClient.searchOrEmpty(keyword(link)));
        } catch (Exception e) {
            log.warn("[CoupangRefresh] productId={} — 쿠팡 API 실패, 직전 값 유지: {}", productId, e.getMessage());
        }
        if (link.saleUnknown() != unknownBefore) changed("refresh " + productId);
        return AdminCoupangSyncResponse.from(link);
    }

    /** 연결된 상품 전부의 판매가를 새로 받는다(호출마다 3초). 성공 = 다시 검색됨, 실패 = 검색 안 됨 · API 오류. */
    public AdminCoupangBulkSyncResponse refreshAll() {
        List<CoupangLink> targets = coupangLinkRepository.findAllByLinkStatus(CoupangLink.LINKED);
        int found = 0, missed = 0, errors = 0, unknown = 0, idx = 0;
        boolean saleChanged = false;
        for (CoupangLink link : targets) {
            if (++idx % NOTIFY_EVERY == 0 && saleChanged) {
                saleChanged = false;
                changed("refreshAll " + idx);
            }
            try {
                Thread.sleep(THROTTLE_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            boolean unknownBefore = link.saleUnknown();
            try {
                if (refreshOne(link, coupangApiClient.searchOrEmpty(keyword(link)))) found++;
                else missed++;
                if (link.saleUnknown()) unknown++;
                if (link.saleUnknown() != unknownBefore) saleChanged = true;
                coupangLinkRepository.save(link);
                productRepository.save(link.getProduct());   // 새로 받은 사진 — 트랜잭션 밖이라 명시적으로 저장
            } catch (Exception e) {
                errors++;
                log.warn("[CoupangRefresh] linkId={} — 쿠팡 API 실패, 직전 값 유지: {}", link.getId(), e.getMessage());
            }
        }
        if (saleChanged) changed("refreshAll");
        log.info("[CoupangRefresh] 완료 — 전체 {}, 다시 검색됨 {}, 안 나옴 {}(판매 상태 확인 못 함 {}), API 실패 {}",
                targets.size(), found, missed, unknown, errors);
        return AdminCoupangBulkSyncResponse.builder()
                .totalCount(targets.size())
                .successCount(found)
                .failCount(missed + errors)
                .build();
    }

    /** 판매처 필터(쿠팡 판매 중)에 닿는 변화 — 랭킹 · 홈 캐시를 다시 만들게 한다. 트랜잭션 안이면 커밋 뒤에 전달된다. */
    private void changed(String reason) {
        events.publishEvent(new com.example.nutriuniv.domain.ranking.event.RankingDataChangedEvent("coupang " + reason));
    }

    /** 검색 결과에서 연결한 쿠팡 상품(같은 상품 번호)을 찾아 값을 새로 받는다. 없으면 연속으로 안 나온 횟수를 올린다. */
    public static boolean refreshOne(CoupangLink link, CoupangSearchResponse.SearchData data) {
        List<CoupangProductData> items = data.getProductData() == null ? List.of() : data.getProductData();
        CoupangProductData same = items.stream()
                .filter(c -> c != null && c.getProductId() != null
                        && Objects.equals(String.valueOf(c.getProductId()), link.getCoupangProductId()))
                .findFirst().orElse(null);
        if (same == null) {
            link.refreshMissed();
            return false;
        }
        link.refreshFound(same.getProductName(), same.getProductUrl(), same.getProductImage(),
                same.getProductPrice(), same.getIsRocket(), same.getIsFreeShipping());
        // 제품 사진도 쿠팡 사진으로 — 화면은 products.image_url 을 쓴다. 연결(sync · review)할 때만 옮겨,
        // 엑셀로 적재한 연결은 새로 받아도 사진이 비어 있었다(12-09 운영 products 사진 0개)
        String image = same.getProductImage();
        if (image != null && !image.isBlank() && link.getProduct() != null) link.getProduct().updateImageUrl(image);
        return true;
    }

    /** 그 상품을 찾은 검색어(처음엔 제품 이름). */
    private static String keyword(CoupangLink link) {
        String kw = link.getSearchKeyword();
        return kw == null || kw.isBlank() ? link.getProduct().getName() : kw;
    }

    private CoupangSearchResponse.SearchData throttledSearch(String keyword) throws InterruptedException {
        Thread.sleep(THROTTLE_MS);
        return coupangApiClient.searchProduct(keyword);
    }
}
