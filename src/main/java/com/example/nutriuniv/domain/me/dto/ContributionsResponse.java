package com.example.nutriuniv.domain.me.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;
import java.util.List;
import com.example.nutriuniv.domain.analysis.entity.AnalysisRequestStatus;
import com.example.nutriuniv.domain.report.entity.ReportStatus;
import com.example.nutriuniv.domain.report.entity.ReportType;
import io.swagger.v3.oas.annotations.media.Schema;

/** GET /me/contributions — 내가 보낸 분석 요청 · 제보와 상태 (v3 CTRB_006). */
public record ContributionsResponse(Summary summary, List<RequestItem> requests, List<ReportItem> reports) {

    /** 요청: 분석 중(확인 중 포함) · 완료 · 분석 못 함. 제보: 확인 중 · 반영 · 반영하지 않음. */
    public record Summary(long requestCount, long requestInProgress, long requestDone, long requestFailed,
                          long reportCount, long reportReviewing, long reportDone, long reportRejected) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RequestItem(Long requestId,
                              @Schema(allowableValues = {"BARCODE", "KEYWORD", "NAME", "PRODUCT"}) String kind,                  // BARCODE | KEYWORD | NAME | PRODUCT
                              @Schema(nullable = true) String displayName,           // 제품 이름 · 「브랜드 이름」 · 검색어 · 바코드
                              @Schema(nullable = true) Long productId,               // 영양정보 보강 요청의 제품 · 완료된 새 제품 요청으로 등록된 제품 (없으면 빠짐)
                              @Schema(implementation = AnalysisRequestStatus.class) String status,                // ANALYZING | REVIEWING | DONE | FAILED
                              String statusLabel,
                              @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss") LocalDateTime requestedAt) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportItem(Long reportId,
                             Long productId,
                             @Schema(nullable = true) String productName,
                             @Schema(implementation = ReportType.class) String reportType,             // WRONG_PRODUCT | NAME_OR_IMAGE | NUTRITION | OTHER
                             String reportTypeLabel,
                             @Schema(implementation = ReportStatus.class) String status,                 // RECEIVED | DONE | REJECTED
                             String statusLabel,
                             @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss") LocalDateTime createdAt) {}
}
