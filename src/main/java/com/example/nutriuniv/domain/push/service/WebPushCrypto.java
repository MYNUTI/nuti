package com.example.nutriuniv.domain.push.service;

import io.jsonwebtoken.Jwts;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;

/**
 * 웹 푸시 암호화 · VAPID 서명 — JDK 암호 기능과 jjwt 만 쓴다(외부 웹 푸시 라이브러리 없음).
 * <ul>
 *   <li>본문: RFC 8291(Message Encryption for Web Push) + RFC 8188 aes128gcm — 레코드 하나</li>
 *   <li>인증: RFC 8292 VAPID — Authorization: vapid t=&lt;ES256 JWT&gt;, k=&lt;공개 키&gt;</li>
 *   <li>키는 모두 P-256. 공개 키는 비압축 65바이트(0x04 || X || Y), 비밀 키는 32바이트 d, 문자열은 base64url(패딩 없음)</li>
 * </ul>
 */
public final class WebPushCrypto {

    static final int RECORD_SIZE = 4096;
    static final int PUBLIC_KEY_LENGTH = 65;
    static final int AUTH_LENGTH = 16;
    private static final int SALT_LENGTH = 16;
    private static final Duration JWT_TTL = Duration.ofHours(12);   // RFC 8292 — 24시간 이내
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ECParameterSpec P256 = p256();

    private WebPushCrypto() {}

    // ── 본문 암호화 (RFC 8291) ───────────────────────────────────────────────────

    /** 구독의 p256dh(uaPublic) · auth 로 payload 를 암호화한 요청 본문. 보낼 때마다 새 임시 키와 salt. */
    public static byte[] encrypt(byte[] payload, byte[] uaPublic, byte[] authSecret) {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
            byte[] salt = new byte[SALT_LENGTH];
            RANDOM.nextBytes(salt);
            return encrypt(payload, uaPublic, authSecret, g.generateKeyPair(), salt);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("웹 푸시 암호화 실패", e);
        }
    }

    /** 임시 키 · salt 를 받는 판 — RFC 8291 부록 A 시험 벡터로 검증한다. */
    static byte[] encrypt(byte[] payload, byte[] uaPublic, byte[] authSecret, KeyPair as, byte[] salt) {
        try {
            byte[] asPublic = uncompressed((ECPublicKey) as.getPublic());
            KeyAgreement ka = KeyAgreement.getInstance("ECDH");
            ka.init(as.getPrivate());
            ka.doPhase(publicKey(uaPublic), true);
            byte[] ecdhSecret = ka.generateSecret();

            // IKM = HKDF(auth_secret, ecdh_secret, "WebPush: info" || 0x00 || ua_public || as_public, 32)
            byte[] prkKey = hmac(authSecret, ecdhSecret);
            byte[] keyInfo = concat("WebPush: info".getBytes(StandardCharsets.US_ASCII), new byte[]{0}, uaPublic, asPublic, new byte[]{1});
            byte[] ikm = hmac(prkKey, keyInfo);

            byte[] prk = hmac(salt, ikm);
            byte[] cek = Arrays.copyOf(hmac(prk, concat("Content-Encoding: aes128gcm".getBytes(StandardCharsets.US_ASCII), new byte[]{0, 1})), 16);
            byte[] nonce = Arrays.copyOf(hmac(prk, concat("Content-Encoding: nonce".getBytes(StandardCharsets.US_ASCII), new byte[]{0, 1})), 12);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
            byte[] ciphertext = cipher.doFinal(concat(payload, new byte[]{2}));   // 0x02 = 마지막 레코드 구분자, 덧붙임 없음

            // 머리: salt(16) || rs(4) || idlen(1) || keyid(임시 공개 키 65)
            return ByteBuffer.allocate(SALT_LENGTH + 4 + 1 + asPublic.length + ciphertext.length)
                    .put(salt).putInt(RECORD_SIZE).put((byte) asPublic.length).put(asPublic).put(ciphertext)
                    .array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("웹 푸시 암호화 실패", e);
        }
    }

    // ── VAPID (RFC 8292) ────────────────────────────────────────────────────────

    /** Authorization 헤더 값. aud 는 endpoint 의 origin. */
    public static String vapidAuthorization(String endpoint, ECPrivateKey vapidPrivate, String vapidPublic, String subject, Instant now) {
        URI uri = URI.create(endpoint);
        String aud = uri.getScheme() + "://" + uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
        String jwt = Jwts.builder()
                .header().add("typ", "JWT").and()
                .audience().single(aud)            // 배열이 아닌 문자열 aud (푸시 서비스가 기대하는 모양)
                .expiration(Date.from(now.plus(JWT_TTL)))
                .subject(subject)
                .signWith(vapidPrivate, Jwts.SIG.ES256)
                .compact();
        return "vapid t=" + jwt + ", k=" + vapidPublic;
    }

    // ── 키 ──────────────────────────────────────────────────────────────────────

    public static byte[] decode(String base64Url) {
        return Base64.getUrlDecoder().decode(base64Url.trim().replace('+', '-').replace('/', '_').replace("=", ""));
    }

    public static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 비압축 65바이트 → 공개 키. 곡선 위의 점이 아니면 예외. */
    public static ECPublicKey publicKey(byte[] uncompressed) throws GeneralSecurityException {
        if (uncompressed.length != PUBLIC_KEY_LENGTH || uncompressed[0] != 0x04) {
            throw new GeneralSecurityException("P-256 비압축 공개 키가 아님");
        }
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(uncompressed, 1, 33));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(uncompressed, 33, 65));
        if (!onCurve(x, y)) throw new GeneralSecurityException("P-256 곡선 위의 점이 아님");   // JDK KeyFactory 는 확인하지 않는다
        ECPoint point = new ECPoint(x, y);
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, P256));
    }

    /** 32바이트 d → 비밀 키. */
    public static ECPrivateKey privateKey(byte[] d) throws GeneralSecurityException {
        if (d.length != 32) throw new GeneralSecurityException("P-256 비밀 키가 아님");
        return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1, d), P256));
    }

    static KeyPair keyPair(byte[] d, byte[] uncompressedPublic) throws GeneralSecurityException {
        return new KeyPair(publicKey(uncompressedPublic), privateKey(d));
    }

    static byte[] uncompressed(ECPublicKey key) {
        byte[] out = new byte[PUBLIC_KEY_LENGTH];
        out[0] = 0x04;
        copyFixed(key.getW().getAffineX(), out, 1);
        copyFixed(key.getW().getAffineY(), out, 33);
        return out;
    }

    // ── 내부 ─────────────────────────────────────────────────────────────────────

    private static void copyFixed(BigInteger v, byte[] out, int offset) {
        byte[] b = v.toByteArray();
        int len = Math.min(b.length, 32);
        System.arraycopy(b, b.length - len, out, offset + 32 - len, len);
    }

    static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        ByteBuffer b = ByteBuffer.allocate(n);
        for (byte[] p : parts) b.put(p);
        return b.array();
    }

    /** y² ≡ x³ + ax + b (mod p) 이고 좌표가 0 ≤ v < p. */
    private static boolean onCurve(BigInteger x, BigInteger y) {
        BigInteger p = ((java.security.spec.ECFieldFp) P256.getCurve().getField()).getP();
        if (x.compareTo(p) >= 0 || y.compareTo(p) >= 0) return false;
        BigInteger left = y.modPow(BigInteger.TWO, p);
        BigInteger right = x.pow(3).add(P256.getCurve().getA().multiply(x)).add(P256.getCurve().getB()).mod(p);
        return left.equals(right);
    }

    private static ECParameterSpec p256() {
        try {
            AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
            params.init(new ECGenParameterSpec("secp256r1"));
            return params.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("P-256 을 쓸 수 없음", e);
        }
    }
}
