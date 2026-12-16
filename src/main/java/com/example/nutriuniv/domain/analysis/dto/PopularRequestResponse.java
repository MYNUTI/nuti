package com.example.nutriuniv.domain.analysis.dto;

import java.util.List;
import com.example.nutriuniv.domain.analysis.entity.AnalysisRequestStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** GET /analysis-requests/popular — 많이 요청됐지만 아직 분석 전인 제품 (CTRB_006). 바코드만 있는 요청은 이름이 없어 뺀다. */
public record PopularRequestResponse(List<Item> items) {

    /**
     * 「찍기」(3-7)에 넘길 값 — 있는 것만 (없으면 null): productId(영양정보 보강 요청), barcode(바코드로 들어온 요청),
     * keyword(검색어로 들어온 요청). 제품명으로만 들어온 요청은 셋 다 null 일 수 있다.
     */
    public record Item(Long requestId, String displayName, int requestCount, @Schema(implementation = AnalysisRequestStatus.class) String status, String statusLabel,
                       @Schema(nullable = true) Long productId, @Schema(nullable = true) String barcode, @Schema(nullable = true) String keyword) {}
}
