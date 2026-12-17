package com.example.nutriuniv.domain.push.service;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.domain.analysis.entity.AnalysisRequestFinished;
import com.example.nutriuniv.domain.analysis.entity.AnalysisRequestStatus;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** RTN_008 — 구독 주소 · 키 검사, 발송 결과 판정, 알림 내용. */
class PushRulesTest {

    private static final String UA_PUBLIC = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";

    @Test
    void 알려진_푸시_서비스의_https_주소만_받는다() {
        assertTrue(PushEndpoints.allowed("https://fcm.googleapis.com/fcm/send/dXk:APA91b"));
        assertTrue(PushEndpoints.allowed("https://updates.push.services.mozilla.com/wpush/v2/gAAAA"));
        assertTrue(PushEndpoints.allowed("https://web.push.apple.com/QGx3"));
        assertTrue(PushEndpoints.allowed("https://wns2-par02p.notify.windows.com/w/?token=AwYAAAB"));

        assertFalse(PushEndpoints.allowed("http://fcm.googleapis.com/fcm/send/x"));          // https 만
        assertFalse(PushEndpoints.allowed("https://169.254.169.254/latest/meta-data"));       // 내부 주소
        assertFalse(PushEndpoints.allowed("https://localhost/x"));
        assertFalse(PushEndpoints.allowed("https://fcm.googleapis.com.evil.example/x"));      // 뒤에 붙인 주소
        assertFalse(PushEndpoints.allowed("https://evilfcm.googleapis.com/x"));
        assertFalse(PushEndpoints.allowed("https://fcm.googleapis.com:8443/x"));             // 다른 포트
        assertFalse(PushEndpoints.allowed("https://user@fcm.googleapis.com/x"));
        assertFalse(PushEndpoints.allowed("not a url"));
        assertFalse(PushEndpoints.allowed(null));
    }

    @Test
    void 구독_키는_길이와_곡선을_확인하고_패딩_없는_base64url로_맞춘다() {
        assertEquals(UA_PUBLIC, PushSubscriptionService.normalized(UA_PUBLIC, 65));
        assertEquals("BTBZMqHH6r4Tts7J_aSIgg", PushSubscriptionService.normalized("BTBZMqHH6r4Tts7J/aSIgg==", 16));   // 표준 base64 도 받음
        assertThrows(CustomException.class, () -> PushSubscriptionService.normalized("BTBZMqHH6r4Tts7J_aSIgg", 65));
        assertThrows(CustomException.class, () -> PushSubscriptionService.normalized("!!!", 16));
        byte[] offCurve = new byte[65];
        offCurve[0] = 0x04;
        offCurve[64] = 1;
        assertThrows(CustomException.class, () -> PushSubscriptionService.normalized(WebPushCrypto.encode(offCurve), 65));
    }

    @Test
    void 발송_404_410은_만료_그_밖_실패는_남긴다() {
        assertEquals(WebPushSender.Result.SENT, WebPushSender.classify(null, 201, ""));
        assertEquals(WebPushSender.Result.GONE, WebPushSender.classify(null, 410, ""));
        assertEquals(WebPushSender.Result.GONE, WebPushSender.classify(null, 404, ""));
        assertEquals(WebPushSender.Result.FAILED, WebPushSender.classify(null, 429, "slow down"));
        assertEquals(WebPushSender.Result.FAILED, WebPushSender.classify(null, 403, "bad jwt"));
    }

    @Test
    void 알림_내용() {
        Map<String, Object> done = AnalysisPushNotifier.payload(new AnalysisRequestFinished(12L, AnalysisRequestStatus.DONE, 345L));
        assertEquals("ANALYSIS_REQUEST", done.get("type"));
        assertEquals("분석이 끝났어요", done.get("title"));
        assertEquals("DONE", done.get("status"));
        assertEquals(345L, done.get("productId"));
        assertEquals("analysis-request-12", done.get("tag"));

        Map<String, Object> failed = AnalysisPushNotifier.payload(new AnalysisRequestFinished(12L, AnalysisRequestStatus.FAILED, null));
        assertEquals("분석하지 못했어요", failed.get("title"));
        assertNull(failed.get("productId"));
    }
}
