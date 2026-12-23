package com.example.nutriuniv.domain.app.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * GET /app/bootstrap 출력 (기능명세서 1.1). 이 한 번으로 첫 화면을 정한다.
 * 첫 실행 분기는 기기가 한다(ONB_001). 동의 값은 로그인한 계정의 선택 동의 상태(기기 ID 사용자는 false).
 * kcalBand: 몸 정보에 동의하고 저장한 계정이면 그 구간, 아니면 null(서버는 2000 으로 계산한다).
 */
@Getter
@Builder
public class BootstrapResponse {

    @JsonProperty("isLoggedIn")            // Lombok boolean getter(isLoggedIn) 를 Jackson 이 'loggedIn' 으로 줄이는 것 방지
    private boolean loggedIn;

    @Schema(deprecated = true, description = "옛 「목표 계정 저장」 동의 자리. 12-18 동의가 없어져 지금은 isLoggedIn 과 같다. 곧 뺍니다.")
    private boolean goalAccountConsented;
    private boolean bodyProfileConsented;   // 「몸 정보 수집·이용」
    private boolean marketingConsented;     // 「광고성 정보 수신」

    @Schema(nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer kcalBand;
    @Schema(implementation = GoalType.class) private String goal;                    // WEIGHT_LOSS | MUSCLE_GAIN (미설정·기기 ID 없음은 WEIGHT_LOSS)

    @Schema(nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
    private String currentPolicyVersion;    // 정책 행이 아직 없으면 null
}
