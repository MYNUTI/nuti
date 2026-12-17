package com.example.nutriuniv.domain.ingredient.calc;

import com.example.nutriuniv.domain.ingredient.calc.IngredientParser.Item;
import com.example.nutriuniv.domain.ingredient.calc.IngredientParser.Parsed;
import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import com.example.nutriuniv.domain.ingredient.enums.Verdict;

import java.text.Normalizer;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * 제품 하나의 원재료 칩 판정 (필터 명세 12-11) — 순수 함수. 배치(IngredientFlagService)가 제품마다 부른다.
 * <ul>
 *   <li>빠짐없이 적힘: 가장 안쪽 이름마다 생략(「외」 · 「등」) · 속을 안 밝힌 섞은 원재료 · 섞은 원재료 끝말 ·
 *       드문 이름(분석 완료 제품 전체에서 {@value IngredientDictionary#RARE_BELOW}개 미만)이 하나라도 있으면 아니다.
 *       통과 목록 · 당알코올 · 「환원…」은 먼저 통과. 원재료 글이 없거나 못 읽으면 아니다</li>
 *   <li>감미료 · 첨가물 · 단백질 칩: 원재료 글 안에 찾는 이름이 있으면 포함</li>
 *   <li>무설탕 · 무MSG · 무팜유 · 무쇼트닝·마가린: 원재료 이름을 하나씩(괄호 속까지) 본다</li>
 *   <li>유기농: 제품 이름으로 본다(「함유」가 든 이름은 뺀다)</li>
 * </ul>
 */
public final class IngredientJudge {

    private IngredientJudge() {}

    /** complete: 원재료가 빠짐없이 적혔나. verdicts: 칩 21개 모두. */
    public record Result(boolean complete, Map<IngredientChip, Verdict> verdicts) {
        public Verdict get(IngredientChip c) {
            return verdicts.get(c);
        }

        /** 포함인 칩의 비트 합 (product_ingredient_flags.included). */
        public int includedMask() {
            return mask(Verdict.INCLUDED);
        }

        /** 미포함인 칩의 비트 합 (product_ingredient_flags.excluded). 둘 다 아닌 칩은 판단 불가. */
        public int excludedMask() {
            return mask(Verdict.EXCLUDED);
        }

        private int mask(Verdict v) {
            int m = 0;
            for (var e : verdicts.entrySet()) if (e.getValue() == v) m |= e.getKey().mask();
            return m;
        }
    }

    /**
     * @param nameCount 이름 → 그 이름이 나오는 분석 완료 제품 수. null 이면 드문 이름 규칙을 쓰지 않는다(테스트 · 미리보기)
     */
    public static Result judge(String productName, String ingredients, ToIntFunction<String> nameCount) {
        Parsed p = IngredientParser.parse(ingredients);
        boolean complete = complete(p, nameCount);
        List<Item> all = p.all();
        String text = p.text();

        Map<IngredientChip, Verdict> out = new EnumMap<>(IngredientChip.class);
        for (IngredientChip c : IngredientChip.values()) {
            out.put(c, switch (c) {
                case ORGANIC -> organic(productName) ? Verdict.INCLUDED : Verdict.EXCLUDED;
                case NO_SUGAR -> Verdict.of(all.stream().anyMatch(i -> sugar(bare(i.name()))), complete, false);
                case NO_MSG -> Verdict.of(all.stream().anyMatch(i -> msg(bare(i.name()))), complete,
                        all.stream().anyMatch(i -> i.leaf() && bare(i.name()).equals("향미증진제")));
                case NO_TAR_COLOR -> Verdict.of(containsAny(text, c) || IngredientDictionary.TAR_COLOR.matcher(text).find(), complete,
                        all.stream().anyMatch(i -> i.leaf() && IngredientDictionary.COLOR_USE_ONLY.contains(bare(i.name()))));
                case NO_ASPARTAME, NO_SACCHARIN, NO_ERYTHRITOL, NO_MALTITOL -> Verdict.of(containsAny(text, c), complete,
                        all.stream().anyMatch(i -> i.leaf() && bareSweetener(bare(i.name()))));
                case NO_PALM_OIL -> Verdict.of(all.stream().anyMatch(i -> hasAny(bare(i.name()), IngredientDictionary.PALM)), complete,
                        all.stream().anyMatch(IngredientJudge::oilUnspecified));
                case NO_SHORTENING -> Verdict.of(all.stream().anyMatch(i -> hasAny(bare(i.name()), IngredientDictionary.SHORTENING)), complete,
                        all.stream().anyMatch(IngredientJudge::oilUnspecified));
                default -> Verdict.of(containsAny(text, c), complete, false);
            });
        }
        return new Result(complete, out);
    }

    // ── 빠짐없이 적힘 ───────────────────────────────────────────────────────────

    static boolean complete(Parsed p, ToIntFunction<String> nameCount) {
        if (p.blank() || !p.readable() || p.items().isEmpty()) return false;
        for (Item leaf : p.leaves()) {
            if (!leafOk(leaf.name(), nameCount)) return false;
        }
        return true;
    }

    static boolean leafOk(String name, ToIntFunction<String> nameCount) {
        if (name.indexOf(IngredientParser.OMIT) >= 0) return false;            // 「효모 외」
        if (IngredientDictionary.PASS.contains(name)) return true;
        if (IngredientDictionary.SUGAR_ALCOHOL_NAME.matcher(name).matches() || name.startsWith("환원")) return true;
        for (String m : IngredientDictionary.MIXED) if (name.endsWith(m)) return false;
        for (String e : IngredientDictionary.MIXED_ENDINGS) if (name.endsWith(e)) return false;
        return nameCount == null || nameCount.applyAsInt(name) >= IngredientDictionary.RARE_BELOW;
    }

    // ── 칩별 ───────────────────────────────────────────────────────────────────

    private static boolean containsAny(String text, IngredientChip c) {
        List<String> words = IngredientDictionary.CONTAINS.get(c);
        return words != null && hasAny(text, words);
    }

    private static boolean hasAny(String s, List<String> words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private static String bare(String name) {
        return name.replace(String.valueOf(IngredientParser.OMIT), "");
    }

    /** 물질 이름 없이 「감미료」만 — 개별 감미료 4칩은 판단 불가. */
    private static boolean bareSweetener(String name) {
        return name.endsWith("감미료") && IngredientDictionary.USE_NAMES.contains(name);
    }

    /** 무설탕 — 이름 끝말로. 당알코올 · 「환원…」은 건너뛴다. 이름 중간에 우연히 든 말(「사과당근주스」의 과당)은 보지 않는다. */
    static boolean sugar(String name) {
        if (name.isEmpty() || IngredientDictionary.sugarAlcoholLike(name)) return false;
        if (IngredientDictionary.FRUIT_CONCENTRATE.matcher(name).find()
                || IngredientDictionary.CONCENTRATED_FRUIT_JUICE.matcher(name).find()) return true;
        String stripped = IngredientDictionary.SUGAR_SUFFIX.matcher(name).replaceAll("");
        for (String e : IngredientDictionary.SUGAR_ENDINGS) {
            if (name.endsWith(e) || stripped.endsWith(e)) return true;
        }
        return false;
    }

    static boolean msg(String name) {
        return name.equals("msg") || hasAny(name, IngredientDictionary.MSG);
    }

    /** 바탕 기름을 밝히지 않은 기름 — 이름 앞에 바탕 기름이 있거나 괄호 속에 기름 이름이 있으면 밝힌 것. */
    static boolean oilUnspecified(Item item) {
        String n = bare(item.name());
        for (String f : IngredientDictionary.FLAVOR_OILS) {
            if (n.endsWith(f)) return !bracketHasOil(item);
        }
        for (String o : IngredientDictionary.OIL_CONTAINING) {
            if (n.endsWith(o)) return !bracketHasOil(item);
        }
        for (String g : IngredientDictionary.GENERIC_OILS) {
            if (n.endsWith(g)) {
                String prefix = n.substring(0, n.length() - g.length());
                return !hasAny(prefix, IngredientDictionary.BASE_OILS) && !bracketHasOil(item);
            }
        }
        return false;
    }

    private static boolean bracketHasOil(Item item) {
        for (Item k : item.children()) {
            String n = bare(k.name());
            boolean oil = IngredientDictionary.OIL_NAME.matcher(n).matches() && !IngredientDictionary.NOT_OILS.contains(n);
            if (oil || bracketHasOil(k)) return true;
        }
        return false;
    }

    static boolean organic(String productName) {
        if (productName == null) return false;
        String n = Normalizer.normalize(productName, Normalizer.Form.NFKC).toLowerCase().replaceAll("\\s+", "");
        return !n.contains("함유") && hasAny(n, IngredientDictionary.ORGANIC);
    }
}