package com.example.nutriuniv.domain.coupang.service;

import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Candidate;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Judgement;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Subject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 쌍 하나씩 판정 — 입력 TSV(번호 · 이름 · 브랜드 · 제조사 · 쿠팡 상품명 · 쿠팡 분류) → 판정 · 까닭 · 자동 연결 보류 까닭. 평소에는 건너뛴다. */
@EnabledIfEnvironmentVariable(named = "COUPANG_PAIRS", matches = ".+")
class CoupangPairJudgeTest {
    @Test
    void 쌍마다_판정한다() throws Exception {
        List<String> in = Files.readAllLines(Path.of(System.getenv("COUPANG_PAIRS")), StandardCharsets.UTF_8);
        List<String> out = new ArrayList<>();
        out.add("id\tlabel\treason\thold");
        for (String line : in.subList(1, in.size())) {
            String[] f = line.split("\t", -1);
            Subject s = new Subject(f[1], f[2].isBlank() ? null : f[2], f[3].isBlank() ? null : f[3]);
            Candidate c = new Candidate(f[4], f[5]);
            Judgement j = CoupangMatchRules.judge(s, c.name());
            String hold = (j.label() == 'A' || j.label() == 'B') ? CoupangMatchRules.holdReason(s, c, j) : "";
            out.add(String.join("\t", f[0], String.valueOf(j.label()), j.reason().replace('\t', ' '), hold == null ? "" : hold));
        }
        Files.write(Path.of(System.getenv().getOrDefault("COUPANG_PAIRS_OUT", "build/coupang-pairs.tsv")), out, StandardCharsets.UTF_8);
    }
}
