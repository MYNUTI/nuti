package com.example.nutriuniv.domain.auth.controller;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 소셜 콜백 → 프론트 주소 — state 전달(로그인 CSRF 방어) · 취소 error 전달 · URL 인코딩. */
class OAuthCallbackUrlTest {

    private static final String FRONT = "https://nutriuniv.co.kr/login/callback";

    @Test
    void code_와_state_를_넘긴다() {
        assertEquals(FRONT + "?code=abc&state=s-1&provider=KAKAO",
                AuthController.callbackUrl(FRONT, "KAKAO", "abc", "s-1", null, null));
    }

    @Test
    void state_가_없으면_빼고_넘긴다() {
        assertEquals(FRONT + "?code=abc&provider=GOOGLE",
                AuthController.callbackUrl(FRONT, "GOOGLE", "abc", null, null, null));
    }

    @Test
    void 취소하면_code_없이_error_를_넘긴다() {
        assertEquals(FRONT + "?error=access_denied&error_description=user+cancel&state=s-1&provider=NAVER",
                AuthController.callbackUrl(FRONT, "NAVER", null, "s-1", "access_denied", "user cancel"));
        assertEquals(FRONT + "?error=invalid_request&provider=NAVER",
                AuthController.callbackUrl(FRONT, "NAVER", null, null, null, null), "code 도 error 도 없으면");
    }

    @Test
    void 값은_URL_인코딩한다() {
        assertEquals(FRONT + "?code=a%2Fb%3Dc%26d&state=%ED%95%9C&provider=GOOGLE",
                AuthController.callbackUrl(FRONT, "GOOGLE", "a/b=c&d", "한", null, null));
    }

    @Test
    void 프론트_주소에_이미_쿼리가_있으면_이어_붙인다() {
        assertEquals("https://x.kr/cb?from=app&code=abc&provider=KAKAO",
                AuthController.callbackUrl("https://x.kr/cb?from=app", "KAKAO", "abc", null, null, null));
    }
}