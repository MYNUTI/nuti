package com.example.nutriuniv.domain.push.service;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * 구독 endpoint 검사 — 서버가 이 주소로 직접 요청을 보내므로 알려진 브라우저 푸시 서비스의 https 주소만 받는다(내부 주소로 보내게 만드는 요청 차단).
 * Chrome · Edge(신) · 삼성 인터넷 = FCM, Firefox = Mozilla, Safari = Apple, Edge(구) = Windows.
 */
public final class PushEndpoints {

    static final List<String> ALLOWED_HOSTS = List.of(
            "fcm.googleapis.com", "push.services.mozilla.com", "push.apple.com", "notify.windows.com");

    private PushEndpoints() {}

    public static boolean allowed(String endpoint) {
        if (endpoint == null || endpoint.length() > 1024) return false;
        try {
            URI uri = URI.create(endpoint.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) return false;
            if (uri.getPort() != -1 && uri.getPort() != 443) return false;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            return ALLOWED_HOSTS.stream().anyMatch(d -> host.equals(d) || host.endsWith("." + d));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
