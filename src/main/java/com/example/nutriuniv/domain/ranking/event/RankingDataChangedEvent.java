package com.example.nutriuniv.domain.ranking.event;

/**
 * 랭킹 결과에 닿는 데이터를 관리자가 바꿨다 — 쿠팡 연결 · 판매 상태(판매처 필터), 제품 · 브랜드 · 분류 수정.
 * 칩 통계(ChipStatsService)가 이걸 듣고 버전을 올려 랭킹 · 홈 캐시를 다시 만든다. 트랜잭션 안이면 커밋 뒤에 전달된다.
 */
public record RankingDataChangedEvent(String reason) {}
