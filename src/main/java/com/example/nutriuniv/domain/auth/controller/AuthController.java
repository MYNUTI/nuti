package com.example.nutriuniv.domain.auth.controller;

import com.example.nutriuniv.common.response.CommonResponse;
import com.example.nutriuniv.common.security.Actor;
import com.example.nutriuniv.domain.auth.dto.OAuthLoginRequest;
import com.example.nutriuniv.domain.auth.dto.RefreshRequest;
import com.example.nutriuniv.domain.auth.dto.SignupRequest;
import com.example.nutriuniv.domain.auth.dto.TokenResponse;
import com.example.nutriuniv.domain.auth.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@Tag(name = "Auth", description = "인증 API")
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    /*
     * 소셜 콘솔에 등록된 redirect-uri 와 1:1 — 경로 변경 불가. 토큰 교환은 하지 않고 받은 값을 프론트로 넘긴다.
     * state 를 그대로 넘겨 프론트가 「이 브라우저에서 시작한 로그인」인지 확인하게 한다(로그인 CSRF 방어).
     * 사용자가 동의 화면에서 취소하면 code 없이 error 만 온다 — 그대로 넘겨 프론트가 처리한다.
     */

    private static final String CALLBACK_DOC = "소셜이 돌려준 code · state 를 프론트(app.frontend-url)로 넘깁니다(?code=…&state=…&provider=…). "
            + "취소 · 실패면 code 대신 error · error_description 을 넘깁니다. state 검증은 프론트가 합니다.";

    @Operation(summary = "구글 OAuth 콜백", description = CALLBACK_DOC)
    @GetMapping("/oauth/google")
    public ResponseEntity<Void> googleCallback(@RequestParam(required = false) String code,
                                               @RequestParam(required = false) String state,
                                               @RequestParam(required = false) String error,
                                               @RequestParam(value = "error_description", required = false) String errorDescription) {
        return redirect(callbackUrl(frontendUrl, "GOOGLE", code, state, error, errorDescription));
    }

    @Operation(summary = "카카오 OAuth 콜백", description = CALLBACK_DOC)
    @GetMapping("/oauth/kakao")
    public ResponseEntity<Void> kakaoCallback(@RequestParam(required = false) String code,
                                              @RequestParam(required = false) String state,
                                              @RequestParam(required = false) String error,
                                              @RequestParam(value = "error_description", required = false) String errorDescription) {
        return redirect(callbackUrl(frontendUrl, "KAKAO", code, state, error, errorDescription));
    }

    @Operation(summary = "네이버 OAuth 콜백", description = CALLBACK_DOC)
    @GetMapping("/oauth/naver")
    public ResponseEntity<Void> naverCallback(@RequestParam(required = false) String code,
                                              @RequestParam(required = false) String state,
                                              @RequestParam(required = false) String error,
                                              @RequestParam(value = "error_description", required = false) String errorDescription) {
        return redirect(callbackUrl(frontendUrl, "NAVER", code, state, error, errorDescription));
    }

    private static ResponseEntity<Void> redirect(String url) {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build();
    }

    /**
     * 프론트로 넘길 주소 — 값은 모두 URL 인코딩한다. code 가 있으면 code · state, 없으면 error(없으면 invalid_request) · error_description.
     * state 는 둘 다에 붙인다(취소여도 프론트가 저장해 둔 state 를 지울 수 있게).
     */
    static String callbackUrl(String frontendUrl, String provider, String code, String state, String error, String errorDescription) {
        Map<String, String> q = new LinkedHashMap<>();
        if (code != null && !code.isBlank()) {
            q.put("code", code);
        } else {
            q.put("error", error == null || error.isBlank() ? "invalid_request" : error);
            if (errorDescription != null && !errorDescription.isBlank()) q.put("error_description", errorDescription);
        }
        if (state != null && !state.isBlank()) q.put("state", state);
        q.put("provider", provider);
        StringBuilder url = new StringBuilder(frontendUrl).append(frontendUrl.contains("?") ? '&' : '?');
        q.forEach((k, v) -> url.append(k).append('=').append(URLEncoder.encode(v, StandardCharsets.UTF_8)).append('&'));
        url.setLength(url.length() - 1);
        return url.toString();
    }

    // POST /auth/oauth
    @Operation(summary = "소셜 로그인 (v3 ACCT_004 · ACCT_005)",
            description = "가입한 계정이면 토큰을 주고, X-Anonymous-Id(기기 ID) 기록(즐겨찾기·최근 본 제품·분석 요청·제보, 계정에 목표가 없으면 목표)을 계정으로 옮겨 " +
                    "mergedRecordCount·merged(종류별)를 돌려줍니다. 같은 제품 즐겨찾기는 하나로 합칩니다. 옮기다 실패해도 로그인은 끝납니다(다음 로그인 때 다시). " +
                    "처음 로그인한 계정이면 계정을 만들지 않고 signupRequired=true · signupToken(30분) · signupProfile 만 줍니다 — " +
                    "가입 동의 화면을 거쳐 POST /auth/signup 으로 가입합니다. 토큰 교환·유저 조회 실패 401 LOGIN_FAILED, 지원하지 않는 provider 400. " +
                    "state 는 선택 — 콜백에서 받은 값을 그대로 보내면 네이버 토큰 교환에 같이 씁니다(검증은 프론트).")
    @PostMapping("/oauth")
    public ResponseEntity<CommonResponse<TokenResponse>> login(Actor actor, @RequestBody OAuthLoginRequest request) {
        return ResponseEntity.ok(CommonResponse.success(authService.login(request, actor)));
    }

    // POST /auth/signup
    @Operation(summary = "가입 (v3 ACCT_004 「동의하고 시작하기」)",
            description = "signupToken(POST /auth/oauth 가 준 것) + 동의 6항목. 필수 AGE_14·TERMS·PRIVACY 가 하나라도 false 면 400 REQUIRED_CONSENT_MISSING(가입 안 함). " +
                    "토큰 만료·위조 401 SIGNUP_TOKEN_INVALID(다시 로그인). 약관·처리방침 판이 지금 판과 다르면 409 POLICY_VERSION_CONFLICT. " +
                    "항목마다 동의 여부·시각·판을 기록하고, goal 이 있으면 계정에 저장합니다(동의 없이 · 12-18). agreements 에 GOAL_ACCOUNT 가 와도 무시합니다. 기기 기록 병합은 로그인과 같습니다. " +
                    "몸 정보 값은 가입 뒤 PUT /me/body-profile 로 보냅니다(5-7 「저장하고 시작하기」).")
    @PostMapping("/signup")
    public ResponseEntity<CommonResponse<TokenResponse>> signup(
            Actor actor,
            @RequestBody SignupRequest request,
            @RequestHeader(value = "User-Agent", required = false) String userAgent) {
        return ResponseEntity.ok(CommonResponse.success(authService.signup(request, actor, userAgent)));
    }

    // POST /auth/refresh
    @Operation(summary = "액세스 토큰 재발급",
            description = "없는 토큰 401 INVALID_TOKEN, 만료 401 TOKEN_EXPIRED(만료 행 삭제). 재발급 시 refresh 토큰 로테이션.")
    @PostMapping("/refresh")
    public ResponseEntity<CommonResponse<TokenResponse>> refresh(@RequestBody RefreshRequest request) {
        return ResponseEntity.ok(CommonResponse.success(authService.refresh(request)));
    }

    // POST /auth/logout
    @Operation(summary = "로그아웃",
            description = "토큰 필수(본인). 이 유저의 refresh 토큰을 전부 삭제합니다. 서버는 익명 ID 를 발급하지 않습니다 — " +
                    "로그아웃 뒤 새 기기 ID 를 만들지는 클라이언트가 정합니다(명세 결정 대기, 추천: 새로 만든다).")
    @PostMapping("/logout")
    public ResponseEntity<CommonResponse<Void>> logout(Actor actor) {
        authService.logout(actor);
        return ResponseEntity.ok(CommonResponse.success(null));
    }
}