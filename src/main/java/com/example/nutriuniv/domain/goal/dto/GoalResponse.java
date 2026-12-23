package com.example.nutriuniv.domain.goal.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import io.swagger.v3.oas.annotations.media.Schema;

/** GET /me/goal 출력. 미설정도 WEIGHT_LOSS 로 정상 응답(404 아님). */
@Getter
@Builder
public class GoalResponse {

    @Schema(implementation = GoalType.class) private String goal;
    private String label;
    @Schema(deprecated = true, description = "옛 「목표 계정 저장」 동의 자리. 12-18 동의가 없어져 지금은 로그인 여부와 같다(로그인했으면 목표를 늘 계정에 저장). 곧 뺍니다.")
    private boolean goalAccountConsented;

    @Schema(nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime appliedAt;   // 미설정이면 null
}
