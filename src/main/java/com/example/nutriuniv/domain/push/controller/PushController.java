package com.example.nutriuniv.domain.push.controller;

import com.example.nutriuniv.common.response.CommonResponse;
import com.example.nutriuniv.common.security.Actor;
import com.example.nutriuniv.domain.push.dto.PushDtos;
import com.example.nutriuniv.domain.push.service.PushSubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "WebPush", description = "분석 완료 알림 — PWA 웹 푸시 (RTN_008)")
@RestController
@RequiredArgsConstructor
public class PushController {

    private final PushSubscriptionService pushSubscriptionService;

    @Operation(summary = "웹 푸시 설정",
            description = "publicKey 를 pushManager.subscribe 의 applicationServerKey 로 씁니다(base64url → Uint8Array). " +
                    "enabled 가 false(서버에 키 없음)면 알림 켜기를 막습니다. 로그인 없이 부를 수 있습니다.")
    @GetMapping("/meta/web-push")
    public ResponseEntity<CommonResponse<PushDtos.WebPushConfig>> config() {
        return ResponseEntity.ok(CommonResponse.success(pushSubscriptionService.config()));
    }

    @Operation(summary = "알림 켜기 — 구독 저장",
            description = "브라우저 PushSubscription.toJSON() 을 그대로 보냅니다({endpoint, keys: {p256dh, auth}}). " +
                    "Bearer 또는 X-Anonymous-Id 필수(없으면 400 ANONYMOUS_ID_REQUIRED). 같은 endpoint 면 소유자 · 키만 바꿔 200(멱등). " +
                    "로그인하면 기기 구독이 계정으로 옮겨지고, 로그아웃 · 계정 삭제 때 그 계정 구독은 서버가 지웁니다(로그아웃 뒤 기기로 받으려면 다시 구독). " +
                    "알려진 푸시 서비스(FCM · Mozilla · Apple · Windows)의 https 주소가 아니거나 키 길이가 맞지 않으면 400 PUSH_SUBSCRIPTION_INVALID, " +
                    "서버에 키가 없으면 503 PUSH_UNAVAILABLE. 그 요청을 보낸 사람에게 분석 요청이 완료 · 분석 못 함으로 바뀌면 알림 1건 — " +
                    "payload {type: ANALYSIS_REQUEST, title, body, tag, requestId, status: DONE | FAILED, productId(완료된 새 제품 요청만, 그 밖 null)}.")
    @PostMapping("/me/push-subscriptions")
    public ResponseEntity<CommonResponse<PushDtos.SubscriptionResult>> subscribe(
            Actor actor, @Valid @RequestBody PushDtos.SubscribeRequest request) {
        return ResponseEntity.ok(CommonResponse.success(pushSubscriptionService.subscribe(actor, request)));
    }

    @Operation(summary = "알림 끄기 — 구독 삭제",
            description = "endpoint 로 지웁니다(브라우저 쪽 unsubscribe 도 함께). 없어도 200(멱등). 로그인 · 기기 ID 없이도 됩니다.")
    @DeleteMapping("/me/push-subscriptions")
    public ResponseEntity<CommonResponse<PushDtos.SubscriptionResult>> unsubscribe(
            @Parameter(description = "구독 endpoint (URL 인코딩)") @RequestParam String endpoint) {
        return ResponseEntity.ok(CommonResponse.success(pushSubscriptionService.unsubscribe(endpoint)));
    }
}
