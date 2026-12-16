package com.example.nutriuniv.domain.analysis.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * PATCH /admin/analysis-requests/{requestId} 입력 — status: ANALYZING | REVIEWING | DONE | FAILED (옛 값도 받는다).
 * productId: 새 제품 요청을 DONE 으로 바꿀 때 등록된 제품 (선택 — 바코드 요청이면 비워도 그 바코드의 제품을 찾아 넣는다).
 */
@Getter
@NoArgsConstructor
public class AdminAnalysisRequestStatusRequest {
    private String status;
    private Long productId;
}
