package com.example.nutriuniv.domain.coupang.service;

import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Candidate;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Choice;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Keywords;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Search;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Subject;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Verdict;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 저장해 둔 쿠팡 검색 응답으로 규칙을 다시 돌려 본다 — 규칙을 고친 뒤 결과가 어떻게 바뀌는지 보는 용도. 평소에는 건너뛴다.
 *
 * <pre>
 * COUPANG_REPLAY=쿠팡응답_재현자료.json.gz ./gradlew test --tests '*CoupangMatchRulesReplayTest*'
 * </pre>
 * 결과는 build/coupang-replay.tsv (제품마다 판정 · 고른 쿠팡 상품 · 까닭 · 검색어). 자료 꼴은 전달 폴더의 읽어주세요 참고.
 */
@EnabledIfEnvironmentVariable(named = "COUPANG_REPLAY", matches = ".+")
class CoupangMatchRulesReplayTest {

    record Item(String productId, String itemId, String name, String category) {}

    private static final Function<Item, Candidate> CANDIDATE = i -> new Candidate(i.name(), i.category());

    @Test
    void 저장된_쿠팡_응답으로_다시_판정한다() throws Exception {
        Path in = Path.of(System.getenv("COUPANG_REPLAY"));
        Path out = Path.of(System.getenv().getOrDefault("COUPANG_REPLAY_OUT", "build/coupang-replay.tsv"));
        JsonNode root;
        try (InputStream is = new GZIPInputStream(Files.newInputStream(in))) {
            root = new ObjectMapper().readTree(is);
        }
        List<String> lines = new ArrayList<>();
        lines.add("id\tverdict\tcoupang_product_id\titem_id\treason\tkeyword\tmain_keywords\tfallback_keyword");
        Map<Verdict, Integer> count = new EnumMap<>(Verdict.class);
        // 함량 형제 확인 — 서버는 DB 의 같은 브랜드(없으면 같은 제조사) 제품을 보지만, 재현에서는 재현 자료 안의 제품만 본다
        Map<String, List<String>> family = new HashMap<>();
        for (JsonNode p : root) family.computeIfAbsent(familyKey(p), k -> new ArrayList<>()).add(p.path("name").asText());
        for (JsonNode p : root) {
            Subject s = new Subject(p.path("name").asText(), blankToNull(p.path("brand").asText()), blankToNull(p.path("maker").asText()));
            List<Search<Item>> main = new ArrayList<>();
            Search<Item> fallback = null;
            for (JsonNode call : p.path("calls")) {
                if (!"ok".equals(call.path("status").asText())) continue;
                List<Item> items = new ArrayList<>();
                for (JsonNode c : call.path("cands")) {
                    items.add(new Item(c.path("pid").asText(), c.path("item").asText(), c.path("name").asText(), c.path("cat").asText()));
                }
                Search<Item> search = new Search<>(call.path("query").asText(), items);
                if ("q5".equals(call.path("step").asText())) fallback = search;
                else main.add(search);
            }
            Choice<Item> choice = CoupangMatchRules.decide(s, main, CANDIDATE);
            if (choice.verdict() == Verdict.NONE && fallback != null) {
                List<Search<Item>> all = new ArrayList<>(main);
                all.add(fallback);
                choice = CoupangMatchRules.decide(s, all, CANDIDATE);
            }
            String probe = CoupangMatchRules.siblingProbe(s.name());
            if (probe != null && familyKey(p) != null) {
                // 서버 조회와 같은 형식 — 띄어쓰기를 뗀 소문자 이름에 조회 글자가 든 같은 브랜드(없으면 같은 제조사) 제품
                List<String> sib = family.get(familyKey(p)).stream()
                        .filter(n -> !n.equals(s.name()) && CoupangMatchRules.siblingKey(n).contains(probe)).toList();
                if (CoupangMatchRules.hasContentSibling(s.name(), sib)) choice = CoupangMatchRules.holdContentSibling(choice);
            }
            Keywords k = CoupangMatchRules.keywords(s);
            Item it = choice.item();
            lines.add(String.join("\t", p.path("id").asText(), choice.verdict().name(),
                    it == null ? "" : it.productId(), it == null ? "" : it.itemId(),
                    clean(choice.reason()), clean(choice.keyword()), clean(String.join(" | ", k.main())), clean(k.fallback())));
            count.merge(choice.verdict(), 1, Integer::sum);
        }
        if (out.toAbsolutePath().getParent() != null) Files.createDirectories(out.toAbsolutePath().getParent());
        Files.write(out, lines, StandardCharsets.UTF_8);
        System.out.println("[CoupangMatchRulesReplay] 제품 " + (lines.size() - 1) + " · " + count + " → " + out.toAbsolutePath());
        assertFalse(count.isEmpty());
    }

    private static String familyKey(JsonNode p) {
        String brand = blankToNull(p.path("brand").asText());
        if (brand != null) return "b:" + brand;
        String maker = blankToNull(p.path("maker").asText());
        return maker == null ? null : "m:" + maker;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ');
    }
}
