package com.example.nutriuniv.domain.goal.controller;

import com.example.nutriuniv.common.response.CommonResponse;
import com.example.nutriuniv.common.security.Actor;
import com.example.nutriuniv.domain.goal.dto.GoalResponse;
import com.example.nutriuniv.domain.goal.dto.GoalUpdateRequest;
import com.example.nutriuniv.domain.goal.dto.GoalUpdateResponse;
import com.example.nutriuniv.domain.goal.service.GoalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Goal", description = "목표 API")
@RestController
@RequiredArgsConstructor
public class GoalController {

    private final GoalService goalService;

    // GET /me/goal
    @Operation(summary = "내 목표 조회 (기능명세서 2.4)",
            description = "X-Anonymous-Id 또는 Bearer. 없거나 미설정이면 WEIGHT_LOSS로 정상 응답합니다(404 아님).")
    @GetMapping("/me/goal")
    public ResponseEntity<CommonResponse<GoalResponse>> getGoal(Actor actor) {
        return ResponseEntity.ok(CommonResponse.success(goalService.getGoal(actor)));
    }

    // PUT /me/goal
    @Operation(summary = "목표 설정 + 재계산 (기능명세서 2.4)",
            description = "계정에 목표를 저장합니다 — 로그인(Bearer) 필수(없으면 401 UNAUTHORIZED), 「목표 계정 저장」(GOAL_ACCOUNT) 동의 필수(없으면 403 GOAL_CONSENT_REQUIRED). " +
                    "로그인 전 · 동의 전 목표는 기기에만 둡니다(서버에 보내지 않음). goal 허용값 외 400. " +
                    "recalcProductId가 있으면 그 제품의 전/후 등급과 이유를 한 응답에 담습니다(등급 없는 제품이면 recalculation=null). " +
                    "키·몸무게·나이·활동량은 받지 않습니다.")
    @PutMapping("/me/goal")
    public ResponseEntity<CommonResponse<GoalUpdateResponse>> setGoal(
            Actor actor,
            @Valid @RequestBody GoalUpdateRequest request) {

        return ResponseEntity.ok(CommonResponse.success(goalService.setGoal(actor, request)));
    }
}
