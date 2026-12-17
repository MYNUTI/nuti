package com.example.nutriuniv.domain.push.service;

import com.example.nutriuniv.domain.push.entity.PushSubscription;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 구독 하나에 푸시 한 건 (RFC 8030 · 8291 · 8292). 결과만 돌려주고 구독 정리는 호출부가 한다.
 * 404 · 410 은 만료(브라우저가 구독을 끊음) — GONE. 그 밖의 실패는 다음 발송 때 다시 시도되도록 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebPushSender {

    public enum Result { SENT, GONE, FAILED }

    static final int TTL_SECONDS = 24 * 60 * 60;   // 하루 안에 기기가 켜지지 않으면 버린다

    private final VapidKeys vapidKeys;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public Result send(PushSubscription s, byte[] payload) {
        if (!vapidKeys.enabled() || !PushEndpoints.allowed(s.getEndpoint())) return Result.FAILED;
        try {
            byte[] body = WebPushCrypto.encrypt(payload, WebPushCrypto.decode(s.getP256dh()), WebPushCrypto.decode(s.getAuth()));
            HttpRequest request = HttpRequest.newBuilder(URI.create(s.getEndpoint()))
                    .timeout(Duration.ofSeconds(10))
                    .header("TTL", String.valueOf(TTL_SECONDS))
                    .header("Urgency", "normal")
                    .header("Content-Encoding", "aes128gcm")
                    .header("Content-Type", "application/octet-stream")
                    .header("Authorization", vapidKeys.authorization(s.getEndpoint()))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();
            HttpResponse<String> res = http.send(request, HttpResponse.BodyHandlers.ofString());
            return classify(s, res.statusCode(), res.body());
        } catch (IOException | RuntimeException e) {
            log.warn("[PUSH] 발송 실패 subscriptionId={}: {}", s.getId(), e.toString());
            return Result.FAILED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.FAILED;
        }
    }

    static Result classify(PushSubscription s, int status, String body) {
        if (status >= 200 && status < 300) return Result.SENT;
        if (status == 404 || status == 410) return Result.GONE;
        log.warn("[PUSH] 발송 거절 subscriptionId={} status={} body={}", s == null ? null : s.getId(), status,
                body == null ? "" : body.substring(0, Math.min(body.length(), 200)));
        return Result.FAILED;
    }
}
