package com.example.nutriuniv.domain.push.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.GeneralSecurityException;
import java.security.interfaces.ECPrivateKey;
import java.time.Instant;

/**
 * VAPID 키 (RFC 8292) — webpush.public-key · webpush.private-key(base64url), webpush.subject(https URL 또는 mailto · 비면 app.frontend-url).
 * 키가 없거나 읽을 수 없으면 웹 푸시를 끈다(구독 API 503 · 발송 안 함). 키 값은 로그에 남기지 않는다.
 */
@Slf4j
@Component
public class VapidKeys {

    private final String publicKey;
    private final ECPrivateKey privateKey;
    private final String subject;

    public VapidKeys(@Value("${webpush.public-key:}") String publicKey,
                     @Value("${webpush.private-key:}") String privateKey,
                     @Value("${webpush.subject:}") String subject,
                     @Value("${app.frontend-url:}") String frontendUrl) {
        String pub = null;
        ECPrivateKey priv = null;
        if (!publicKey.isBlank() && !privateKey.isBlank()) {
            try {
                WebPushCrypto.publicKey(WebPushCrypto.decode(publicKey));   // 곡선 위의 점인지 확인
                priv = WebPushCrypto.privateKey(WebPushCrypto.decode(privateKey));
                pub = WebPushCrypto.encode(WebPushCrypto.decode(publicKey));
            } catch (GeneralSecurityException | IllegalArgumentException e) {
                log.error("[PUSH] VAPID 키를 읽지 못해 웹 푸시를 끕니다: {}", e.getMessage());
                pub = null;
                priv = null;
            }
        }
        this.publicKey = pub;
        this.privateKey = priv;
        String sub = subject == null || subject.isBlank() ? frontendUrl : subject;   // 비어 있으면 서비스 주소
        this.subject = sub == null || sub.isBlank() ? null : sub.trim();
        if (enabled() && this.subject == null) log.warn("[PUSH] webpush.subject 가 비어 있습니다 — Apple 푸시가 거절할 수 있습니다.");
        log.info("[PUSH] 웹 푸시 {}", enabled() ? "켜짐" : "꺼짐(VAPID 키 없음)");
    }

    public boolean enabled() {
        return publicKey != null && privateKey != null;
    }

    /** 프론트의 applicationServerKey. 꺼져 있으면 null. */
    public String publicKey() {
        return publicKey;
    }

    String authorization(String endpoint) {
        return WebPushCrypto.vapidAuthorization(endpoint, privateKey, publicKey, subject, Instant.now());
    }
}
