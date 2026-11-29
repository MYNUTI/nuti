package com.example.nutriuniv.domain.grade.event;

/** product_grades 를 다시 썼다 (전량 배치 · 한 제품 재계산) — 랭킹 캐시가 이걸 듣고 버전을 올린다. 커밋 뒤에 전달된다. */
public record GradesChangedEvent(String reason) {}
