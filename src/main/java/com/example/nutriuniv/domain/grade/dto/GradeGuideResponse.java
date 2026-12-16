package com.example.nutriuniv.domain.grade.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.grade.entity.Grade;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * GET /grades/guide 출력 (기능명세서 4.1 「화면에 보여줄 등급 설명 문구도 서버가 준다」).
 * 재산출(4.2)로 기준이 바뀌면 클라 배포 없이 여기 내용이 바뀐다.
 */
@Getter
@Builder
public class GradeGuideResponse {

    private String version;                     // 현행 기준 버전 (grade_recalibrations.version)

    @Schema(nullable = true) @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime updatedAt;            // 적용 시점

    @Schema(implementation = GoalType.class) private String appliedGoal;

    @Schema(nullable = true) @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dataDate;                 // 성분 데이터 기준일 — 마지막으로 끝난 제품 적재일 (DATA_000 · RSLT_008). 첫 적재 전이면 null

    private List<Section> sections;             // 산정 단계 · 성분별 비중(기준값 포함) · 목표별 배점 차이 · 식이섬유 안내

    private List<GradeScale> gradeScale;        // A~E 라벨·설명

    @Getter
    @Builder
    public static class Section {
        @Schema(nullable = true) private String title;
        private String body;
    }

    @Getter
    @Builder
    public static class GradeScale {
        @Schema(implementation = Grade.class) private String grade;
        private String label;
        @Schema(nullable = true) private String description;
    }
}
