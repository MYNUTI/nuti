package com.example.nutriuniv.domain.logging.dto;

import java.time.LocalDate;

/**
 * 관리자 조회 통계 (GET /admin/stats/views) 일별 집계 결과.
 * AdminMetricsRepository 가 만든다.
 */
public record DailyViewStat(
        LocalDate date,
        long viewCount,
        long uniqueProductCount
) {
}