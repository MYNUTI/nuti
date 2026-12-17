package com.example.nutriuniv.domain.push.service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/** RFC 8291 부록 A 시험 벡터 · VAPID 서명. */
class WebPushCryptoTest {

    @Test
    void RFC_8291_부록_A와_같은_본문을_만든다() throws Exception {
        byte[] plaintext = "When I grow up, I want to be a watermelon".getBytes(StandardCharsets.UTF_8);
        KeyPair as = WebPushCrypto.keyPair(
                WebPushCrypto.decode("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw"),
                WebPushCrypto.decode("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8"));
        byte[] uaPublic = WebPushCrypto.decode("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4");
        byte[] auth = WebPushCrypto.decode("BTBZMqHH6r4Tts7J_aSIgg");
        byte[] salt = WebPushCrypto.decode("DGv6ra1nlYgDCS1FRnbzlw");

        byte[] body = WebPushCrypto.encrypt(plaintext, uaPublic, auth, as, salt);

        assertEquals("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN",
                WebPushCrypto.encode(body));
    }

    @Test
    void 보낼_때마다_salt와_임시_키가_다르다() throws Exception {
        byte[] ua = WebPushCrypto.decode("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4");
        byte[] auth = WebPushCrypto.decode("BTBZMqHH6r4Tts7J_aSIgg");
        byte[] a = WebPushCrypto.encrypt("hi".getBytes(StandardCharsets.UTF_8), ua, auth);
        byte[] b = WebPushCrypto.encrypt("hi".getBytes(StandardCharsets.UTF_8), ua, auth);
        assertEquals(16 + 4 + 1 + 65 + 2 + 1 + 16, a.length);
        assertNotEquals(WebPushCrypto.encode(a), WebPushCrypto.encode(b));
    }

    @Test
    void VAPID_서명은_endpoint_origin을_aud로_ES256으로_서명한다() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair vapid = g.generateKeyPair();
        String pub = WebPushCrypto.encode(WebPushCrypto.uncompressed((ECPublicKey) vapid.getPublic()));
        // 키를 문자열로 오가도 같은 키가 된다
        ECPrivateKey priv = WebPushCrypto.privateKey(toFixed32(((ECPrivateKey) vapid.getPrivate()).getS().toByteArray()));

        String header = WebPushCrypto.vapidAuthorization("https://fcm.googleapis.com/fcm/send/abc:def", priv, pub,
                "https://nutriuniv.co.kr", Instant.now());

        assertTrue(header.startsWith("vapid t="));
        assertTrue(header.endsWith(", k=" + pub));
        String jwt = header.substring("vapid t=".length(), header.indexOf(", k="));
        Claims claims = Jwts.parser().verifyWith(WebPushCrypto.publicKey(WebPushCrypto.decode(pub))).build()
                .parseSignedClaims(jwt).getPayload();
        assertEquals(java.util.Set.of("https://fcm.googleapis.com"), claims.getAudience());
        String payloadJson = new String(java.util.Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8);
        assertTrue(payloadJson.contains("\"aud\":\"https://fcm.googleapis.com\""), payloadJson);   // 배열이 아닌 문자열
        assertEquals("https://nutriuniv.co.kr", claims.getSubject());
        assertTrue(claims.getExpiration().toInstant().isBefore(Instant.now().plusSeconds(24 * 3600)));
    }

    private static byte[] toFixed32(byte[] b) {
        byte[] out = new byte[32];
        int len = Math.min(b.length, 32);
        System.arraycopy(b, b.length - len, out, 32 - len, len);
        return out;
    }
}
