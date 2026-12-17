package com.example.nutriuniv.domain.push.service;

import com.example.nutriuniv.domain.analysis.entity.AnalysisRequestChannel;
import com.example.nutriuniv.domain.analysis.entity.AnalysisRequestFinished;
import com.example.nutriuniv.domain.analysis.entity.AnalysisRequestStatus;
import com.example.nutriuniv.domain.analysis.repository.AnalysisRequestEventRepository;
import com.example.nutriuniv.domain.push.entity.PushSubscription;
import com.example.nutriuniv.domain.push.repository.PushSubscriptionRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 분석 요청 처리가 끝나면 보낸 사람에게 웹 푸시 (RTN_008).
 * <ul>
 *   <li>보낸 사람: 그 요청에 직접 접수한 계정 · 기기(4-3 내 기록 › 분석 요청과 같은 경로 — 결과 화면 자동 등록은 빼고)</li>
 *   <li>상태 변경이 커밋된 뒤 따로 보낸다 — 운영 화면 응답을 붙잡지 않고, 되돌려진 변경은 알리지 않는다</li>
 *   <li>발송 404 · 410(만료 구독)은 그 자리에서 지운다</li>
 * </ul>
 */
@Slf4j
@Component
public class AnalysisPushNotifier {

    static final Set<AnalysisRequestChannel> USER_CHANNELS = EnumSet.of(
            AnalysisRequestChannel.USER_BARCODE, AnalysisRequestChannel.USER_KEYWORD,
            AnalysisRequestChannel.USER_PRODUCT, AnalysisRequestChannel.USER_NAME);

    private final AnalysisRequestEventRepository eventRepository;
    private final PushSubscriptionRepository subscriptionRepository;
    private final WebPushSender sender;
    private final VapidKeys vapidKeys;
    private final ObjectMapper objectMapper;
    private final ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "web-push");
        t.setDaemon(true);
        return t;
    });

    public AnalysisPushNotifier(AnalysisRequestEventRepository eventRepository, PushSubscriptionRepository subscriptionRepository,
                                WebPushSender sender, VapidKeys vapidKeys, ObjectMapper objectMapper) {
        this.eventRepository = eventRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.sender = sender;
        this.vapidKeys = vapidKeys;
        this.objectMapper = objectMapper;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onFinished(AnalysisRequestFinished event) {
        if (!vapidKeys.enabled()) return;
        executor.execute(() -> {
            try {
                notifyRequesters(event);
            } catch (RuntimeException e) {
                log.warn("[PUSH] 분석 완료 알림 실패 requestId={}: {}", event.requestId(), e.toString());
            }
        });
    }

    void notifyRequesters(AnalysisRequestFinished event) {
        List<PushSubscription> targets = targets(event.requestId());
        if (targets.isEmpty()) return;
        byte[] payload = objectMapper.writeValueAsBytes(payload(event));
        int sent = 0, gone = 0;
        for (PushSubscription s : targets) {
            switch (sender.send(s, payload)) {
                case SENT -> {
                    subscriptionRepository.markSent(s.getId(), LocalDateTime.now());
                    sent++;
                }
                case GONE -> {
                    subscriptionRepository.deleteByEndpoint(s.getEndpoint());
                    gone++;
                }
                case FAILED -> { }
            }
        }
        log.info("[PUSH] 분석 완료 알림 requestId={} status={} 대상={} 보냄={} 만료 정리={}",
                event.requestId(), event.status(), targets.size(), sent, gone);
    }

    /** 그 요청을 직접 보낸 계정 · 기기의 구독 (endpoint 기준 중복 없음). */
    List<PushSubscription> targets(Long requestId) {
        Set<Long> userIds = new LinkedHashSet<>();
        Set<String> anonymousIds = new LinkedHashSet<>();
        for (Object[] row : eventRepository.findRequesters(requestId, USER_CHANNELS)) {
            if (row[0] != null) userIds.add((Long) row[0]);
            else if (row[1] != null) anonymousIds.add((String) row[1]);
        }
        Map<String, PushSubscription> byEndpoint = new LinkedHashMap<>();
        addAll(byEndpoint, userIds.isEmpty() ? List.of() : subscriptionRepository.findByUserIdIn(userIds));
        addAll(byEndpoint, anonymousIds.isEmpty() ? List.of() : subscriptionRepository.findByAnonymousIdIn(anonymousIds));
        return List.copyOf(byEndpoint.values());
    }

    private static void addAll(Map<String, PushSubscription> out, Collection<PushSubscription> subs) {
        subs.forEach(s -> out.putIfAbsent(s.getEndpoint(), s));
    }

    /**
     * 서비스 워커가 받는 내용. 문장 · 누르면 여는 화면은 명세 결정 대기 — 추천대로 4-3 내 기록(분석 요청)을 여는 것을 기본으로,
     * 서비스 워커가 type · requestId · productId 로 화면을 고른다.
     */
    static Map<String, Object> payload(AnalysisRequestFinished event) {
        boolean done = event.status() == AnalysisRequestStatus.DONE;
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", "ANALYSIS_REQUEST");
        p.put("title", done ? "분석이 끝났어요" : "분석하지 못했어요");
        p.put("body", done ? "요청한 제품의 점수가 나왔어요. 눌러서 확인해 보세요."
                : "요청한 제품을 분석하지 못했어요. 기록 › 분석 요청에서 확인해 보세요.");
        p.put("tag", "analysis-request-" + event.requestId());
        p.put("requestId", event.requestId());
        p.put("status", event.status().name());
        p.put("productId", event.resultProductId());
        return p;
    }

    @PreDestroy
    void shutdown() throws InterruptedException {
        executor.shutdown();
        executor.awaitTermination(10, TimeUnit.SECONDS);
    }
}
