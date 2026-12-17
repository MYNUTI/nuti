package com.example.nutriuniv.domain.ingredient.calc;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 원재료 글 읽기 (필터 명세 12-11 「빠짐없이 적힘」) — 순수 함수.
 * <ol>
 *   <li>정규화: NFKC · 소문자 · 띄어쓰기 없음. 「효모 외」 · 「외 3종」 · 「...」 같은 생략은 띄어쓰기를 빼기 전에 표시해 둔다</li>
 *   <li>맨 바깥 쉼표로 나누고, 조각 안의 콜론 · 슬래시 · 세미콜론(괄호 밖)으로 다시 나눈다 — 원산지 · 함량만 남은 조각은 버린다</li>
 *   <li>조각마다 이름과 괄호 속을 가른다. 괄호 속은 같은 방식으로 끝까지 읽는다. 괄호가 닫힌 뒤 쉼표 없이 이어지는 글은 다음 원재료</li>
 *   <li>괄호 속이 원산지 · 이름 없는 함량뿐이면 괄호가 없는 것으로, 용도명뿐이면(「수크랄로스(감미료)」) 앞 이름의 용도 표시로 보고 넘어간다</li>
 *   <li>이름에서 함량(「설탕10%」)과 끝에 붙은 영문 · 숫자 제품 코드(「…믹스SN」)를 뗀다</li>
 * </ol>
 * 괄호가 맞지 않으면 못 읽은 것 — 빠짐없이 적히지 않은 것으로 보고, 칩 판정에는 괄호를 쉼표처럼 본 이름 목록을 쓴다.
 */
public final class IngredientParser {

    private IngredientParser() {}

    /** 원재료 이름 하나. children 이 비어 있으면 가장 안쪽 이름. */
    public record Item(String name, List<Item> children) {
        public boolean leaf() {
            return children.isEmpty();
        }
    }

    /** readable = false 면 괄호가 맞지 않아 못 읽었다(items 는 괄호를 쉼표처럼 본 평평한 목록). */
    public record Parsed(String text, boolean readable, List<Item> items) {

        public boolean blank() {
            return text.isEmpty();
        }

        /** 모든 이름(괄호 속까지, 바깥 이름 포함). */
        public List<Item> all() {
            List<Item> out = new ArrayList<>();
            Deque<Item> q = new ArrayDeque<>(items);
            while (!q.isEmpty()) {
                Item i = q.poll();
                out.add(i);
                q.addAll(i.children());
            }
            return out;
        }

        /** 가장 안쪽 이름들. */
        public List<Item> leaves() {
            return all().stream().filter(Item::leaf).toList();
        }
    }

    /** 생략 표시 — 「외」 · 「등」 · 「...」. 이 글자가 든 이름은 빠짐없이 적히지 않았다. */
    static final char OMIT = '\uE000';

    private static final Pattern OMISSION = Pattern.compile(
            "\\s+(외|등)(\\s*[0-9]+\\s*(종|가지))?(?=\\s*($|[,)\\]}]))|외[0-9]+(종|가지)|\\.{3,}|…");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern AMOUNT = Pattern.compile(
            "(약)?[0-9]+(\\.[0-9]+)?(%|mg|kg|g|ml|l|μg|ug|mcg|iu)(이상|이하|미만)?");
    private static final Pattern BARE_NUMBER = Pattern.compile("^[0-9.]+$");
    private static final Pattern TRAILING_CODE = Pattern.compile("^(.*[가-힣].*?)[a-z0-9]+$");
    /** 뒤에 「산」이 붙어야만 원산지인 말 — 그대로면 원재료(「대구」는 생선). */
    private static final Set<String> BARE_NOT_PLACE = Set.of("국", "대구");
    private static final Pattern EDGE_PUNCT = Pattern.compile("^[-.*※·~_+'\"]+|[-.*※·~_+'\"]+$");

    /** 정규화한 원재료 글(칩의 「글 안에 이 말이 있으면」 판정용). 생략 표시 글자를 지운다. */
    public static String normalize(String raw) {
        if (raw == null) return "";
        return prepare(raw).replace(String.valueOf(OMIT), "");
    }

    static String prepare(String raw) {
        String s = Normalizer.normalize(raw, Normalizer.Form.NFKC).toLowerCase();
        s = OMISSION.matcher(s).replaceAll(String.valueOf(OMIT));
        return SPACES.matcher(s).replaceAll("");
    }

    public static Parsed parse(String raw) {
        String text = raw == null ? "" : prepare(raw);
        if (text.isEmpty()) return new Parsed("", false, List.of());
        try {
            return new Parsed(text.replace(String.valueOf(OMIT), ""), true, list(text));
        } catch (Unreadable e) {
            String flat = text.replaceAll("[()\\[\\]{}]", ",");
            List<Item> items;
            try {
                items = list(flat);
            } catch (Unreadable never) {
                items = List.of();
            }
            return new Parsed(text.replace(String.valueOf(OMIT), ""), false, items);
        }
    }

    // ── 읽기 ───────────────────────────────────────────────────────────────────

    private static final class Unreadable extends Exception {
        Unreadable() {
            super(null, null, false, false);
        }
    }

    /** 쉼표 목록. */
    private static List<Item> list(String s) throws Unreadable {
        List<Item> out = new ArrayList<>();
        for (String piece : splitTop(s, ",")) {
            for (String sub : splitTop(piece, ":/;")) {
                out.addAll(sequence(sub));
            }
        }
        return out;
    }

    /** 괄호 밖의 구분 글자로 나눈다. 괄호가 맞지 않으면 못 읽음. */
    private static List<String> splitTop(String s, String seps) throws Unreadable {
        List<String> out = new ArrayList<>();
        Deque<Character> stack = new ArrayDeque<>();
        int from = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (open(c)) {
                stack.push(c);
            } else if (close(c)) {
                if (stack.isEmpty() || pair(stack.pop()) != c) throw new Unreadable();
            } else if (stack.isEmpty() && seps.indexOf(c) >= 0) {
                out.add(s.substring(from, i));
                from = i + 1;
            }
        }
        if (!stack.isEmpty()) throw new Unreadable();
        out.add(s.substring(from));
        return out;
    }

    /** 「이름(괄호)(괄호)이름[괄호]…」 — 괄호가 닫힌 뒤 이어지는 글은 다음 원재료. */
    private static List<Item> sequence(String s) throws Unreadable {
        List<Item> out = new ArrayList<>();
        StringBuilder name = new StringBuilder();
        List<Item> children = new ArrayList<>();
        boolean closed = false;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (open(c)) {
                int end = matching(s, i);
                children.addAll(list(s.substring(i + 1, end)));
                closed = true;
                i = end + 1;
            } else {
                if (closed) {                                  // 「면(소맥분)분말스프[…]」의 「분말스프」
                    emit(out, name.toString(), children);
                    name.setLength(0);
                    children = new ArrayList<>();
                    closed = false;
                }
                name.append(c);
                i++;
            }
        }
        emit(out, name.toString(), children);
        return out;
    }

    private static int matching(String s, int at) throws Unreadable {
        Deque<Character> stack = new ArrayDeque<>();
        for (int i = at; i < s.length(); i++) {
            char c = s.charAt(i);
            if (open(c)) {
                stack.push(c);
            } else if (close(c)) {
                if (stack.isEmpty() || pair(stack.pop()) != c) throw new Unreadable();
                if (stack.isEmpty()) return i;
            }
        }
        throw new Unreadable();
    }

    private static void emit(List<Item> out, String rawName, List<Item> children) {
        String name = clean(rawName);
        List<Item> kids = useOnly(children) ? List.of() : List.copyOf(children);
        if (name.isEmpty()) {
            out.addAll(kids);                                 // 이름 없는 괄호 「(설탕)」는 그 속을 그대로
            return;
        }
        if (notIngredient(name)) return;                      // 원산지 · 함량 · 머리말 조각
        out.add(new Item(name, kids));
    }

    /** 괄호 속이 용도명 하나뿐(그 속에 또 괄호 없음) — 앞 이름의 용도 표시. */
    private static boolean useOnly(List<Item> children) {
        return !children.isEmpty()
                && children.stream().allMatch(k -> k.leaf() && IngredientDictionary.USE_NAMES.contains(k.name()));
    }

    // ── 이름 ───────────────────────────────────────────────────────────────────

    /** 함량 · 끝 제품 코드 · 양 끝 기호를 뗀 이름. */
    static String clean(String raw) {
        String s = AMOUNT.matcher(raw).replaceAll("");
        s = EDGE_PUNCT.matcher(s).replaceAll("");
        var m = TRAILING_CODE.matcher(s);
        if (m.matches()) s = m.group(1);
        return EDGE_PUNCT.matcher(s).replaceAll("");
    }

    /** 원산지 · 이름 없는 함량 · 머리말이면 원재료가 아니다. */
    static boolean notIngredient(String name) {
        if (BARE_NUMBER.matcher(name).matches()) return true;
        if (IngredientDictionary.META.contains(name)) return true;
        if (IngredientDictionary.PLACES.contains(name)) return !BARE_NOT_PLACE.contains(name);
        if (name.endsWith("산") && name.length() > 1) {
            return IngredientDictionary.PLACES.contains(name.substring(0, name.length() - 1));
        }
        return false;
    }

    /** 가장 안쪽 이름 목록(중복 없이) — 드문 이름을 세는 배치용. 못 읽은 글은 비어 있다. */
    public static Set<String> leafNames(String raw) {
        Parsed p = parse(raw);
        if (!p.readable()) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        for (Item i : p.leaves()) {
            if (i.name().indexOf(OMIT) < 0) out.add(i.name());
        }
        return out;
    }

    private static boolean open(char c) {
        return c == '(' || c == '[' || c == '{';
    }

    private static boolean close(char c) {
        return c == ')' || c == ']' || c == '}';
    }

    private static char pair(char open) {
        return switch (open) {
            case '(' -> ')';
            case '[' -> ']';
            default -> '}';
        };
    }
}