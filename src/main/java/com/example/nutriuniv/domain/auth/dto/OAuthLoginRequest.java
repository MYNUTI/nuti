package com.example.nutriuniv.domain.auth.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class OAuthLoginRequest {
    private String provider;
    private String code;
    /** 인가 요청에 쓴 state (선택) — 네이버 토큰 교환에 같이 보낸다. 검증은 프론트가 콜백에서 한다. */
    private String state;
}