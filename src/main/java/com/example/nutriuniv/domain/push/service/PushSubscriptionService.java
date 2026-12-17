package com.example.nutriuniv.domain.push.service;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.common.security.Actor;
import com.example.nutriuniv.common.security.Owner;
import com.example.nutriuniv.domain.consent.service.OwnerResolver;
import com.example.nutriuniv.domain.push.dto.PushDtos;
import com.example.nutriuniv.domain.push.entity.PushSubscription;
import com.example.nutriuniv.domain.push.repository.PushSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 웹 푸시 구독 저장 · 삭제 (RTN_008) — 로그인 계정 · 기기 익명 ID 모두. 같은 endpoint 면 한 줄(소유자 · 키만 바꿈).
 * 로그인하면 기기 구독이 계정으로 옮겨지고(AnonymousMergeService), 로그아웃 · 계정 삭제 때 그 계정 구독을 지운다.
 */
@Service
@RequiredArgsConstructor
public class PushSubscriptionService {

    private final PushSubscriptionRepository repository;
    private final OwnerResolver ownerResolver;
    private final VapidKeys vapidKeys;

    public PushDtos.WebPushConfig config() {
        return new PushDtos.WebPushConfig(vapidKeys.enabled(), vapidKeys.publicKey());
    }

    @Transactional
    public PushDtos.SubscriptionResult subscribe(Actor actor, PushDtos.SubscribeRequest request) {
        if (!vapidKeys.enabled()) throw new CustomException(ErrorCode.PUSH_UNAVAILABLE);
        Owner owner = ownerResolver.resolve(actor);
        String endpoint = request.endpoint().trim();
        String p256dh = normalized(request.keys().p256dh(), WebPushCrypto.PUBLIC_KEY_LENGTH);
        String auth = normalized(request.keys().auth(), WebPushCrypto.AUTH_LENGTH);
        if (!PushEndpoints.allowed(endpoint)) throw new CustomException(ErrorCode.PUSH_SUBSCRIPTION_INVALID);

        repository.findByEndpoint(endpoint).ifPresentOrElse(
                s -> s.assign(owner, p256dh, auth),
                () -> repository.save(PushSubscription.of(owner, endpoint, p256dh, auth, LocalDateTime.now())));
        return new PushDtos.SubscriptionResult(true);
    }

    /** 알림 끄기 · 브라우저 구독 해제. endpoint 를 아는 쪽이 그 브라우저라 소유자는 묻지 않는다. 없어도 200. */
    @Transactional
    public PushDtos.SubscriptionResult unsubscribe(String endpoint) {
        if (endpoint != null && !endpoint.isBlank()) repository.deleteByEndpoint(endpoint.trim());
        return new PushDtos.SubscriptionResult(false);
    }

    /** base64url 키 → 길이 확인 후 패딩 없는 base64url 로. p256dh 는 P-256 위의 점이어야 한다. */
    static String normalized(String value, int length) {
        try {
            byte[] raw = WebPushCrypto.decode(value);
            if (raw.length != length) throw new CustomException(ErrorCode.PUSH_SUBSCRIPTION_INVALID);
            if (length == WebPushCrypto.PUBLIC_KEY_LENGTH) WebPushCrypto.publicKey(raw);
            return WebPushCrypto.encode(raw);
        } catch (IllegalArgumentException | java.security.GeneralSecurityException e) {
            throw new CustomException(ErrorCode.PUSH_SUBSCRIPTION_INVALID);
        }
    }
}
