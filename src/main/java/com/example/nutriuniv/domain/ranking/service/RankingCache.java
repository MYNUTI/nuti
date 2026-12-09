package com.example.nutriuniv.domain.ranking.service;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 랭킹 조회 결과 캐시 — 사람마다 같은 값(id · 개수)만 둔다. 카드(♡ 등 사람마다 다른 값)는 매번 붙인다.
 * 랭킹 데이터 버전(ChipStatsService.version)이 바뀌면 그 전에 만든 값은 버린다 — 순위 대상 · 점수가 바뀌었을 수 있다.
 * 키가 너무 많아지면(필터 조합) 가장 오래 안 쓴 것부터 버린다. 버전이 데이터가 바뀔 때만 올라 오래 들고 있으므로,
 * 통째로 비우면 미리 만든 대분류 화면까지 같이 사라진다.
 */
final class RankingCache {

    private static final int MAX = 2000;

    private record Entry(Instant version, Object value) {}

    private final Map<Object, Entry> map = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<Object, RankingCache.Entry> eldest) {
            return size() > MAX;
        }
    });

    @SuppressWarnings("unchecked")
    <T> T get(Object key, Instant version, Supplier<T> compute) {
        Entry e = map.get(key);
        if (e != null && Objects.equals(e.version(), version)) return (T) e.value();
        T value = compute.get();
        if (value != null) map.put(key, new Entry(version, value));
        return value;
    }
}
