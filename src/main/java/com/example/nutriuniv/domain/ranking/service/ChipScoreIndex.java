package com.example.nutriuniv.domain.ranking.service;

import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.product.repository.ProductListQuery;
import com.example.nutriuniv.domain.product.repository.ProductListQuery.ChipScores;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 칩마다 순위 대상 점수 목록을 들고 있다가 결과 화면의 「칩 안 ○위」 · 「더 맞는 제품 n개」를 바로 센다.
 * 상세를 열 때마다 칩 제품(수천 개)에 등급을 붙여 세면 0.6초가 걸렸다. 첫 조회 뒤로는 DB 를 타지 않는다.
 * 랭킹 데이터 버전(ChipStatsService.version — 적재 · 등급 재계산 · 최대 1시간)이 바뀌면 다시 읽는다.
 */
@Service
@RequiredArgsConstructor
public class ChipScoreIndex {

    private final ProductListQuery listQuery;
    private final ChipStatsService chipStats;

    private record Key(long chipId, GoalType goal, int slot) {}

    private record Entry(Instant version, ChipScores scores) {}

    private final Map<Key, Entry> entries = new ConcurrentHashMap<>();

    public ChipScores get(long chipId, GoalType goal, int slot) {
        Instant version = chipStats.version();
        Key key = new Key(chipId, goal, slot);
        Entry e = entries.get(key);
        if (e != null && Objects.equals(e.version(), version)) return e.scores();
        ChipScores scores = listQuery.chipScores(chipId, goal, slot);
        entries.put(key, new Entry(version, scores));
        return scores;
    }
}
