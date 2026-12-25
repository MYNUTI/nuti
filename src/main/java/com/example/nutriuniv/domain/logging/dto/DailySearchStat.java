package com.example.nutriuniv.domain.logging.dto;

import java.time.LocalDate;

/**
 * 관리자 검색 통계 (GET /admin/stats/searches) 일별 집계 결과.
 * AdminMetricsRepository 가 만든다.
 */
public record DailySearchStat(
        LocalDate date,
        long searchCount,
        long uniqueKeywordCount
) {
}