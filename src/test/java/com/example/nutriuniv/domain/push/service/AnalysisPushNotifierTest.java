package com.example.nutriuniv.domain.push.service;

import com.example.nutriuniv.common.security.Owner;
import com.example.nutriuniv.domain.analysis.entity.AnalysisRequestFinished;
import com.example.nutriuniv.domain.analysis.entity.AnalysisRequestStatus;
import com.example.nutriuniv.domain.analysis.repository.AnalysisRequestEventRepository;
import com.example.nutriuniv.domain.push.entity.PushSubscription;
import com.example.nutriuniv.domain.push.repository.PushSubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** RTN_008 — 보낸 계정 · 기기의 구독에만 보내고, 만료 구독(404 · 410)은 지운다. */
@ExtendWith(MockitoExtension.class)
class AnalysisPushNotifierTest {

    private static final String DEVICE = "3f2b8c1e-9d4a-4b6f-8e2a-1c5d7f9a0b3e";

    @Mock AnalysisRequestEventRepository eventRepository;
    @Mock PushSubscriptionRepository subscriptionRepository;
    @Mock WebPushSender sender;
    @Mock VapidKeys vapidKeys;

    private PushSubscription sub(long id, Owner owner, String endpoint) {
        PushSubscription s = PushSubscription.of(owner, endpoint, "p", "a", LocalDateTime.now());
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }

    @Test
    void 보낸_계정과_기기의_구독에_보내고_만료된_구독은_지운다() {
        AnalysisPushNotifier notifier = new AnalysisPushNotifier(eventRepository, subscriptionRepository, sender, vapidKeys,
                JsonMapper.builder().build());
        when(eventRepository.findRequesters(eq(12L), eq(AnalysisPushNotifier.USER_CHANNELS)))
                .thenReturn(List.of(new Object[]{7L, null}, new Object[]{null, DEVICE}));
        PushSubscription phone = sub(1, Owner.ofUser(7L), "https://fcm.googleapis.com/fcm/send/phone");
        PushSubscription laptop = sub(2, Owner.ofUser(7L), "https://updates.push.services.mozilla.com/wpush/v2/laptop");
        PushSubscription tablet = sub(3, Owner.ofAnonymous(DEVICE), "https://web.push.apple.com/tablet");
        when(subscriptionRepository.findByUserIdIn(Set.of(7L))).thenReturn(List.of(phone, laptop));
        when(subscriptionRepository.findByAnonymousIdIn(Set.of(DEVICE))).thenReturn(List.of(tablet));
        when(sender.send(eq(phone), any())).thenReturn(WebPushSender.Result.SENT);
        when(sender.send(eq(laptop), any())).thenReturn(WebPushSender.Result.GONE);
        when(sender.send(eq(tablet), any())).thenReturn(WebPushSender.Result.FAILED);

        notifier.notifyRequesters(new AnalysisRequestFinished(12L, AnalysisRequestStatus.DONE, 345L));

        verify(subscriptionRepository).markSent(eq(1L), any());
        verify(subscriptionRepository).deleteByEndpoint(laptop.getEndpoint());
        verify(subscriptionRepository, never()).deleteByEndpoint(tablet.getEndpoint());   // 일시 실패는 남긴다
        verify(sender, times(3)).send(any(), any());
    }

    @Test
    void 보낸_사람에게_구독이_없으면_보내지_않는다() {
        AnalysisPushNotifier notifier = new AnalysisPushNotifier(eventRepository, subscriptionRepository, sender, vapidKeys,
                JsonMapper.builder().build());
        when(eventRepository.findRequesters(eq(5L), any())).thenReturn(List.of());

        notifier.notifyRequesters(new AnalysisRequestFinished(5L, AnalysisRequestStatus.FAILED, null));

        assertEquals(0, notifier.targets(5L).size());
        verifyNoInteractions(sender);
    }
}
