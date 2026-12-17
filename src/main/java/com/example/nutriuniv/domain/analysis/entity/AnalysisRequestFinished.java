package com.example.nutriuniv.domain.analysis.entity;

/**
 * 분석 요청이 처리 중(분석 중 · 확인 중)에서 끝(완료 · 분석 못 함)으로 바뀜 — 커밋 뒤 보낸 사람에게 알린다 (RTN_008).
 * resultProductId: 완료된 새 제품 요청이면 결과 제품, 그 밖은 null.
 */
public record AnalysisRequestFinished(Long requestId, AnalysisRequestStatus status, Long resultProductId) {}
