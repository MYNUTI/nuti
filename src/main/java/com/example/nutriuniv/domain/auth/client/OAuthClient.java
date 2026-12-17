package com.example.nutriuniv.domain.auth.client;

/**
 * OAuth 프로바이더별 클라이언트 인터페이스.
 * Google, Kakao, Naver, Apple 각 구현체는 이 인터페이스를 구현한다.
 */
public interface OAuthClient {

    OAuthProvider getProvider();

    /**
     * 인가 코드(authorization code)를 프로바이더 access token으로 교환한다.
     */
    String getAccessToken(String code);

    /**
     * state 를 같이 보내는 교환 — 인가 요청에 쓴 state 를 토큰 요청에도 넣는 프로바이더(네이버)만 재정의한다.
     * state 가 없으면(프론트가 아직 보내지 않으면) code 만으로 교환한다.
     */
    default String getAccessToken(String code, String state) {
        return getAccessToken(code);
    }

    /**
     * 프로바이더 access token으로 유저 정보를 조회한다.
     */
    OAuthUserInfo getUserInfo(String accessToken);
}