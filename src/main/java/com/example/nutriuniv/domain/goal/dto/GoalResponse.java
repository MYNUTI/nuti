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
    private boolean goalAccountConsented;   // 「목표 계정 저장」 동의 — false 면 목표는 기기에만 둔다

    @Schema(nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime appliedAt;   // 미설정이면 null
}
