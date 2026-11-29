package com.example.nutriuniv.domain.ranking.service;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 랭킹 조회 결과 캐시 — 사람마다 같은 값(id · 개수)만 둔다. 카드(♡ 등 사람마다 다른 값)는 매번 붙인다.
 * 칩 통계가 다시 세지면(10분 · 적재 뒤) 그 전에 만든 값은 버린다 — 순위 대상 · 점수가 바뀌었을 수 있다.
 * 키가 너무 많아지면(필터 조합) 통째로 비운다.
 */
final class RankingCache {

    private static final int MAX = 2000;

    private record Entry(Instant version, Object value) {}

    private final Map<Object, Entry> map = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    <T> T get(Object key, Instant version, Supplier<T> compute) {
        Entry e = map.get(key);
        if (e != null && Objects.equals(e.version(), version)) return (T) e.value();
        T value = compute.get();
        if (map.size() >= MAX) map.clear();
        if (value != null) map.put(key, new Entry(version, value));
        return value;
    }
}
