package com.example.nutriuniv.domain.me.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import io.swagger.v3.oas.annotations.media.Schema;

/** GET·PATCH /me/settings 출력 (API 명세) — 설정 화면 1회 호출 구성. notification 은 3차 보류. */
@Getter
@Builder
public class MeSettingsResponse {

    private Goal goal;
    private Policies policies;

    @Schema(nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
    private String supportUrl;

    private String appVersion;              // 플랫폼 표기 포함 (예: 2.0.0-web)

    @Getter
    @Builder
    public static class Goal {
        @Schema(implementation = GoalType.class) private String code;
        private String label;
    }

    @Getter
    @Builder
    public static class Policies {
        @Schema(nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
        private String privacyUrl;

        @Schema(nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
        private String termsUrl;
    }
}
