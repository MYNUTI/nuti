package com.example.nutriuniv.domain.push.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 웹 푸시 (RTN_008) 요청 · 응답. */
public final class PushDtos {

    private PushDtos() {}

    /** GET /meta/web-push — enabled 가 false 면 알림 켜기를 막는다(서버에 VAPID 키 없음). */
    public record WebPushConfig(boolean enabled,
                                @Schema(nullable = true) String publicKey) {}   // applicationServerKey 로 쓰는 VAPID 공개 키(base64url). 꺼져 있으면 null

    /** POST /me/push-subscriptions — 브라우저 PushSubscription.toJSON() 그대로(expirationTime 은 쓰지 않는다). */
    public record SubscribeRequest(
            @NotBlank @Schema(description = "푸시 서비스 주소 (https · FCM · Mozilla · Apple · Windows)") String endpoint,
            @NotNull @Valid Keys keys) {}

    public record Keys(@NotBlank @Schema(description = "브라우저 공개 키 (base64url · 65바이트)") String p256dh,
                       @NotBlank @Schema(description = "인증 비밀 (base64url · 16바이트)") String auth) {}

    public record SubscriptionResult(boolean subscribed) {}
}
