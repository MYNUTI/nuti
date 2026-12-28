package com.example.nutriuniv.domain.coupang.service;

import com.example.nutriuniv.domain.link.util.PackSize;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 쿠팡 검색 결과에서 우리 제품과 같은 상품을 고르는 규칙 (2026-12-23). 순수 함수이고 AI 판정은 쓰지 않는다.
 *
 * <p>영양대학 쿠팡 매핑 규칙판 v5(파이썬)를 옮겼다. 그 규칙으로 쇼핑몰 제품 17,901개를 검색해 7,999개를 찾았고,
 * 가린 판정 360쌍에서 아래 「자동 연결 조건」을 넘은 쌍은 쇼핑몰마다 98% 이상이 같은 제품이었다
 * (컬리 79/80 · 올리브영 78/79 · 식단몰 80/80 — 판정이 애매한 쌍은 틀린 것으로 셈).</p>
 *
 * <ol>
 *   <li>검색어 — 브랜드 + 이름 · 이름 · 별칭 브랜드 + 이름 · 괄호 뺀 이름. 이것으로 못 찾으면 짧은 제조사 이름 + 이름 ({@link #keywords})</li>
 *   <li>후보 판정 — 우리 이름의 낱말이 쿠팡 상품명에 다 있어야 한다(브랜드 낱말은 빠져도 됨). 쿠팡에만 있는 맛 · 판 · 재료 ·
 *       형태 낱말이 있거나 묶음 세트면 다른 제품 ({@link #judge})</li>
 *   <li>자동 연결 조건 — 후보가 ① 쿠팡 분류가 식품 · 로켓프레시 · 헬스/건강식품이고 ② 우리 브랜드나 제조사 이름이
 *       쿠팡 상품명에 있고 ③ 우리 이름에 적힌 브랜드가 쿠팡 상품명에서 빠지지 않았고 ④ 쿠팡 상품명 뒤에 설명 글자가 더 붙지
 *       않았고 ⑤ 쿠팡 상품명이 「우리 이름 + 소스 · 가루」 꼴이 아닐 때만. 하나라도 어긋나면 운영자 확인(REVIEW)</li>
 *   <li>고르기 — 조건을 넘는 같은 용량 후보(A) → 조건을 넘는 다른 용량 후보(B) → 조건을 못 넘는 A → 못 넘는 B 차례.
 *       같은 차례 안에서는 검색어 순서 · 쿠팡 순서가 앞인 것 ({@link #decide})</li>
 *   <li>용량 — 양쪽 1개 용량과 개수가 같으면 SAME, 다르거나 모르면 OTHER 로 연결한다.
 *       쇼핑몰 제품 이름에는 용량이 거의 없어서(12-22 전달 6,589건 중 33건) 「모르면 확인 대기」로 두면 거의 연결되지 않는다</li>
 * </ol>
 */
public final class CoupangMatchRules {

    private CoupangMatchRules() {}

    /** 고른 결과의 판정. */
    public enum Verdict {
        /** 같은 제품 · 같은 용량(1개 용량과 개수가 같음) — 자동 연결(EXACT) */
        SAME,
        /** 같은 제품 · 다른 용량이거나 용량 모름 — 자동 연결(OTHER_SIZE) */
        OTHER,
        /** 같은 제품으로 보이지만 자동 연결 조건을 못 넘음 — 운영자 확인 대기(REVIEW) */
        REVIEW,
        /** 같은 제품 없음 */
        NONE
    }

    /** 우리 제품 — 이름 · 브랜드 이름 · 제조사(없으면 null). */
    public record Subject(String name, String brand, String maker) {}

    /** 쿠팡 상품 하나 — 상품명 · 쿠팡 큰 분류(검색 응답의 categoryName). */
    public record Candidate(String name, String category) {}

    /** 검색 한 번 — 검색어와 그 결과 후보(쿠팡이 준 순서 그대로). */
    public record Search<T>(String keyword, List<T> items) {}

    /** 고른 결과 — item 은 고른 후보(없으면 null), keyword 는 그 후보가 나온 검색어, reason 은 로그용 근거. */
    public record Choice<T>(Verdict verdict, T item, String keyword, String reason) {
        static <T> Choice<T> none() {
            return new Choice<>(Verdict.NONE, null, null, "NO_MATCH");
        }
    }

    /** 후보 하나의 판정 — A 같은 제품 같은 용량 · B 같은 제품 다른 용량(또는 모름) · C 같은 계열 다른 제품 · D 다른 제품 · E 판정 보류. */
    public record Judgement(char label, String reason) {}

    /** 검색어 — main 은 차례로 모두 검색하고, fallback 은 main 으로 같은 제품을 못 찾았을 때만 검색한다(없으면 null). */
    public record Keywords(List<String> main, String fallback) {}

    // ── 낱말 (영양대학 쿠팡 매핑 규칙판 v5 · cpmap/text.py) ─────────────────────

    /** 맛 · 판 낱말 — 한쪽에만 있으면 다른 제품 */
    static final Set<String> VARIANT_WORDS = Set.of(
            "제로", "zero", "라이트", "light", "lite", "저당", "로우슈거", "로우슈가", "무가당", "무설탕", "슈가프리",
            "디카페인", "오리지널", "original", "플러스", "plus", "골드", "gold", "블랙", "black", "레드", "red",
            "화이트", "white", "매운", "순한", "마일드", "스파이시", "저지방", "무지방", "고칼슘", "프로틴", "고단백",
            "비건", "키즈", "어린이", "유기농", "무첨가", "더블", "트리플", "스페셜", "프리미엄", "클래식");
    /** 크기 판 낱말 — 한쪽에만 있으면 같은 제품 다른 크기 */
    static final Set<String> SIZE_WORDS = Set.of("미니", "mini", "빅", "big", "대용량", "점보", "jumbo", "큰", "작은");
    /** 형태 낱말 — 다르면 다른 제품(봉지 ↔ 컵). 「봉지」는 라면 · 과자의 기본 형태라 넣지 않는다 */
    static final Set<String> FORM_WORDS = Set.of("컵", "사발", "큰컵", "용기", "스틱", "캔", "병", "액상", "분말", "가루");
    /** 판매 표식 · 홍보 낱말 — 남은 글자에 있어도 제품을 바꾸지 않는다 */
    static final Set<String> MARKER_WORDS = Set.of(
            "냉동", "냉장", "실온", "상온", "개별포장", "낱개포장", "사무실", "탕비실", "간식", "국내산", "국산",
            "정품", "무료배송", "당일발송", "당일출고", "선물용", "선물세트용", "홈파티", "캠핑", "혼밥", "간편식", "즉석",
            "벌크", "업소용", "식자재", "전문점용", "업소", "증정", "전통", "정통", "옛날", "맛있는", "고소한", "한박스", "박스");
    /** 분류 낱말 — 판매자가 이름 뒤에 덧붙이는 것 */
    static final Set<String> GENERIC_WORDS = Set.of(
            "치킨", "어묵", "과자", "스낵", "감자스낵", "국물", "사리", "면사리", "냉면사리", "음료", "페트음료");
    /** 재료 · 맛 낱말 — 우리 이름에 없는데 쿠팡에만 있으면 다른 제품 */
    static final Set<String> INGREDIENT_WORDS = Set.of(
            "아몬드", "땅콩", "호두", "마카다미아", "피스타치오", "피칸", "캐슈", "헤이즐넛", "초코", "초콜릿", "딸기",
            "바나나", "블루베리", "녹차", "말차", "커피", "치즈", "카라멜", "캬라멜", "바닐라", "민트", "레몬", "자몽",
            "오렌지", "망고", "복숭아", "포도", "사과", "매실", "유자", "체리", "코코넛", "흑임자", "고구마", "옥수수",
            "인절미", "콩", "팥", "쑥", "홍삼", "아르기닌", "콜라겐", "흑당", "꿀", "허니", "갈릭", "마늘", "양파",
            "매운", "불닭", "김치", "참치", "새우", "불고기", "카레", "짜장", "짬뽕");
    /** 쉼표 뒤 옵션이나 앞 대괄호에 있으면 다른 제품으로 보는 판 낱말(우리 이름에 없을 때)
     *  — 「콜라 ↔ 콜라, 제로, 250ml」 「우유 ↔ 우유, 저지방, 200ml」 「콜라 ↔ [제로] 콜라」 */
    static final Set<String> OPTION_VARIANT_WORDS = Set.of(
            "제로", "zero", "라이트", "light", "lite", "저당", "로우슈거", "로우슈가", "무가당", "무설탕", "슈가프리", "디카페인",
            "저지방", "무지방", "저염", "저나트륨", "무염");
    /** 남은 글자에 있으면 식품 유형 낱말로 지우지 않는 낱말 — 제품 종류가 바뀐다(「소불고기 ↔ 소불고기양념」 「우동 ↔ 튀김우동」) */
    static final Set<String> KIND_CHANGE_WORDS = Set.of("양념", "볶음", "튀김", "구이", "무침", "조림", "절임", "찜");
    /** 쿠팡 이름이 「우리 이름 끝 낱말 + 이 낱말」이면 그 음식이 아니라 소스 · 가루 제품일 수 있어 자동으로 잇지 않는다
     *  — 「가나 파스타 ↔ 가나 파스타 소스」 「단호박 수프 ↔ 단호박 수프 가루」(우리 이름에 이 낱말이 있으면 해당 없음) */
    static final Set<String> SAUCE_SUFFIX_WORDS = Set.of("소스", "드레싱", "시즈닝", "페이스트", "베이스", "육수", "믹스", "가루", "분말");
    /** 쿠팡 이름 끝에 이 낱말만 더 붙었으면(「하리보 스타믹스 ↔ 하리보 스타믹스 젤리」) 판매자가 붙인 제품 종류로 보고 자동으로 잇는다.
     *  SAUCE_SUFFIX_WORDS(소스 · 가루 …)는 넣지 않는다 — 그 음식이 아니라 소스 제품일 수 있다 */
    /** 쿠팡 상품명 끝의 「포함 · 동봉」 — 앞의 유형 낱말이 제품이 아니라 딸린 구성품이라는 표시. */
    static final Set<String> COMPONENT_WORDS = Set.of("포함", "동봉", "별첨", "증정");

    static final Set<String> SUFFIX_TYPE_WORDS = Set.of(
            "젤리", "구미", "잼", "캔디", "사탕", "과자", "쿠키", "음료", "차음료", "두유", "아이스크림", "시리얼", "수프", "스프",
            "면", "파스타면", "국수", "라면", "봉지라면", "핫소스", "식초", "오일", "통조림", "밀키트");
    /** 우리 이름의 영어 낱말이 쿠팡 이름에 한글로 적힌 것(「Real바 ↔ 리얼바」 「The미식 ↔ 더미식」) — 판정에서만, 낱말 앞머리만 */
    private static final String[][] OUR_ALIASES = {{"real", "리얼"}, {"the", "더"}, {"organic", "오가닉"}, {"organic", "유기농"}};
    /** 우리 이름에 붙은 원재료 함량 표기 — 제품 이름이 아니다(「(땅콩 99% 함유)」 「- 카레분말1%」 「천연향료(포도향) 0.02 %」) */
    private static final Pattern NOTE_PAREN = Pattern.compile("\\([^()]*\\d\\s*%[^()]*\\)");
    private static final Pattern NOTE_CONTAIN = Pattern.compile("[^\\s()]*\\d+(?:\\.\\d+)?\\s*%\\s*함유");
    private static final Pattern NOTE_DASH = Pattern.compile("\\s+-\\s+[^-]*\\d\\s*%[^-]*$");
    private static final Pattern NOTE_FLAVOR = Pattern.compile("천연향료\\s*(?:\\([^)]*\\))?\\s*\\d+(?:\\.\\d+)?\\s*%");
    private static final Pattern NOTE_WORD = Pattern.compile("(?<=\\s)함유(?=\\s|$)");
    private static final Pattern NOTE_NUM = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*%");
    private static final Pattern HANGUL_RUN = Pattern.compile("[가-힣]+");

    /** 우리 이름에 판 낱말이 없을 때 기본 판으로 보는 낱말 */
    static final Set<String> DEFAULT_VARIANT = Set.of("오리지널", "original", "클래식", "classic");
    /** 같은 말 다른 표기 — 양쪽에 똑같이 */
    private static final String[][] SYNONYMS = {
            {"쥬스", "주스"}, {"쵸코", "초코"}, {"케익", "케이크"}, {"후레쉬", "후레시"}, {"훼밀리", "패밀리"},
            {"마요네스", "마요네즈"}, {"소세지", "소시지"}, {"비스켓", "비스킷"}, {"쏘세지", "소시지"}};
    /** 판정에서만 쓰는 표기 맞춤(검색어에는 쓰지 않는다 — 파이썬 규칙판과 같게) */
    private static final String[] JUDGE_SYNONYM = {"오리지날", "오리지널"};
    private static final List<String> SHIP_WORDS = List.of("무료배송", "당일발송", "당일출고", "로켓프레시", "로켓배송", "코스트코", "costco");
    /** 자동 연결하는 쿠팡 큰 분류 — 이 밖(도서 · 완구 · 뷰티 · 가전 · 빈칸)이면 이름이 같아도 운영자 확인 */
    static final Set<String> FOOD_CATEGORIES = Set.of("식품", "로켓프레시", "헬스/건강식품");

    /** 쿠팡 검색어 상한. 넘으면 400 「keyword maximum length is 50」 */
    static final int KEYWORD_MAX = 50;
    /** 우리 이름(붙여 쓴 글자)이 이 길이 이상일 때만 쿠팡 상품명 뒤의 남은 글자를 「판매자가 붙인 설명」으로 본다 */
    private static final int SUFFIX_MIN_LEN = 6;

    private static final Pattern NOISE_PREFIX = Pattern.compile("^(new|신제품|리뉴얼|신상)\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEAD = Pattern.compile(
            "^\\s*(\\[[^\\]]{1,25}\\]|【[^】]{1,25}】|\\((?:무료배송|당일발송|당일출고|국내배송|정품)[^)]{0,10}\\))\\s*");
    private static final Pattern SET_MARK = Pattern.compile(
            "((?<!\\d)\\s*\\+(?!\\s*\\d)|(?<!선물)(?<!\\d)세트|모음|기획|골라담기|혼합|택\\s*\\d|\\d+\\s*종|외\\s*\\d|버라이어티|패키지)");
    private static final Pattern QTY = Pattern.compile(
            "\\d+(?:[.,]\\d+)?\\s*(?:kg|mg|ml|g|l|ℓ|oz)(?![a-z0-9])"
                    + "(?:\\s*[x×*]\\s*\\d+\\s*(?:개입|개|입|봉|팩|병|캔|매|정|포|박스|box|ea|p)?)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern COUNT = Pattern.compile(
            "(?<![\\d.])(\\d+)\\s*(개입|개|입|봉|팩|병|캔|ea|pcs|p)(?![a-z가-힣])", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIT_PIECE = Pattern.compile(
            "(?<![\\d.])\\d+\\s*(매|정|포|t|개월분|인분|박스|box|롤|구|미)(?![a-z가-힣])", Pattern.CASE_INSENSITIVE);
    private static final Pattern FLAVOR = Pattern.compile("([가-힣a-z]{1,6})맛");
    private static final Pattern CODE_TOKEN = Pattern.compile("^(?=.*\\d)(?=.*[a-z])[a-z0-9]{3,}$");
    private static final Pattern PUNCT = Pattern.compile("[\\[\\]()【】{}<>「」『』\"'`~!@#$%^&*_=+|\\\\:;,./?·•…-]");
    private static final Pattern NOT_WORD = Pattern.compile("[^0-9a-z가-힣]");
    private static final Pattern LEGAL = Pattern.compile(
            "\\(주\\)|㈜|주식회사|\\(유\\)|유한회사|유한책임회사|농업회사법인|영농조합법인|\\(합\\)|합자회사|\\(사\\)"
                    + "|co\\.?,?\\s*ltd\\.?|inc\\.?|corp\\.?", Pattern.CASE_INSENSITIVE);
    private static final Pattern PARENS = Pattern.compile("\\([^)]*\\)|\\[[^\\]]*\\]");

    // ── 낱말 파일 (src/main/resources/coupang/match-words.txt) ───────────────────

    private static final Words WORDS = Words.load("/coupang/match-words.txt");
    private static final List<String> BASE_MARKERS = byLengthDesc(union(MARKER_WORDS, GENERIC_WORDS));
    private static final List<String> RETRY_MARKERS = byLengthDesc(union(union(MARKER_WORDS, GENERIC_WORDS), WORDS.typeWords()));
    private static final Set<String> BASE_MARKER_C = compactAll(MARKER_WORDS);
    private static final Set<String> RETRY_MARKER_C = compactAll(union(MARKER_WORDS, WORDS.typeWords()));

    /** 낱말 파일 — type(식품 유형 낱말) · seed(제조사 접두 → 브랜드) · brand(제조사 → 브랜드). */
    record Words(Set<String> typeWords, Map<String, List<String>> seedBrands, Map<String, List<String>> learnedBrands) {
        static Words load(String path) {
            Set<String> type = new HashSet<>();
            Map<String, List<String>> seed = new LinkedHashMap<>();
            Map<String, List<String>> brand = new HashMap<>();
            try (InputStream in = CoupangMatchRules.class.getResourceAsStream(path)) {
                if (in == null) throw new IllegalStateException("쿠팡 연결 규칙 낱말 파일이 없다: " + path);
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String line; (line = r.readLine()) != null; ) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] f = line.split("\t", -1);
                    if (f.length < 2 || f[1].isEmpty()) continue;
                    List<String> vals = f.length > 2 && !f[2].isEmpty() ? List.of(f[2].split("\\|")) : List.of();
                    switch (f[0]) {
                        case "type" -> type.add(f[1]);
                        case "seed" -> seed.put(f[1], vals);
                        case "brand" -> brand.put(f[1], vals);
                        default -> { }
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return new Words(Set.copyOf(type), seed, brand);
        }
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> out = new HashSet<>(a);
        out.addAll(b);
        return out;
    }

    private static Set<String> compactAll(Set<String> words) {
        Set<String> out = new HashSet<>();
        for (String w : words) out.add(compact(w));
        return out;
    }

    private static List<String> byLengthDesc(Set<String> words) {
        List<String> l = new ArrayList<>(words);
        l.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        return l;
    }

    // ── 글자 정리 ─────────────────────────────────────────────────────────────

    static String norm(String s) {
        return norm(s, true);
    }

    private static String norm(String s, boolean judging) {
        String t = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replace("㈜", " ");
        for (String[] p : SYNONYMS) t = t.replace(p[0], p[1]);
        if (judging) t = t.replace(JUDGE_SYNONYM[0], JUDGE_SYNONYM[1]);
        t = NOISE_PREFIX.matcher(t.strip()).replaceFirst("");
        return t.replaceAll("\\s+", " ").strip();
    }

    static String compact(String s) {
        return NOT_WORD.matcher(norm(s)).replaceAll("");
    }

    /** 우리 제품 이름에서 원재료 함량 표기를 뗀다. 괄호 밖의 「저지방 2%」처럼 판을 가르는 숫자는 남긴다. */
    static String stripNotes(String name) {
        if (name == null) return "";
        String t = Normalizer.normalize(name, Normalizer.Form.NFKC);
        t = NOTE_PAREN.matcher(t).replaceAll(" ");
        t = NOTE_FLAVOR.matcher(t).replaceAll(" ");
        t = NOTE_CONTAIN.matcher(t).replaceAll(" ");
        t = NOTE_DASH.matcher(t).replaceAll(" ");
        t = NOTE_WORD.matcher(t).replaceAll(" ");
        return t.replaceAll("\\s+", " ").strip();
    }

    /**
     * 이름의 함량 표기를 「재료:숫자」로 읽는다 — 「(커피원두 12% 함유)」 → [커피원두:12] · 「(사과70%, 배30%)」 → [배:30, 사과:70].
     * 재료와 숫자를 짝으로 보므로 「사과70% · 배30%」와 「사과30% · 배70%」는 다르다. 띄어쓰기 · 적은 순서는 가리지 않는다.
     * 재료 이름을 못 읽으면(「(70%, 30%)」) 재료 대신 몇째 숫자인지(#0 · #1 …)로 짝을 지어, 적은 순서가 다르면 다른 함량으로 본다.
     * 함량 표기가 없으면 빈 집합. 괄호 밖 「저지방 2%」는 함량 표기가 아니다. 앞 표기가 잡은 글자는 지우고 다음 표기를 찾아 두 번 세지 않는다.
     */
    static Set<String> noteContents(String name) {
        if (name == null) return Set.of();
        String t = Normalizer.normalize(name, Normalizer.Form.NFKC);
        Set<String> out = new TreeSet<>();
        int pos = 0;
        for (Pattern p : List.of(NOTE_PAREN, NOTE_FLAVOR, NOTE_CONTAIN, NOTE_DASH)) {
            Matcher m = p.matcher(t);
            while (m.find()) {
                for (String piece : m.group().split("[,·/]")) {
                    Matcher n = NOTE_NUM.matcher(piece);
                    List<String> nums = new ArrayList<>();
                    while (n.find()) nums.add(new BigDecimal(n.group(1)).stripTrailingZeros().toPlainString());
                    if (nums.isEmpty()) continue;
                    String what = compact(NOTE_NUM.matcher(piece).replaceAll(" ").replace("함유", " "));
                    out.add((what.isEmpty() ? "#" + pos : what) + ":" + String.join("+", nums));
                    pos++;
                }
            }
            t = p.matcher(t).replaceAll(" ");
        }
        return out;
    }

    /**
     * 함량 표기 앞의 이름 — 형제 제품을 DB 에서 찾을 때 LIKE 앞머리로 쓴다(「리얼얼스 커피빈 초콜릿 (커피원두 12% 함유)」 → 「리얼얼스 커피빈 초콜릿」).
     * 함량 표기가 없거나 앞머리가 비면 null — 그때는 형제를 찾지 않는다.
     */
    public static String notePrefix(String name) {
        if (noteContents(name).isEmpty()) return null;
        String t = Normalizer.normalize(name, Normalizer.Form.NFKC);
        int cut = t.length();
        for (Pattern p : List.of(NOTE_PAREN, NOTE_FLAVOR, NOTE_CONTAIN, NOTE_DASH)) {
            Matcher m = p.matcher(t);
            if (m.find()) cut = Math.min(cut, m.start());
        }
        String head = t.substring(0, cut).strip();
        return head.isEmpty() ? null : head;
    }

    /**
     * 형제 제품을 DB 에서 찾을 때 쓰는 조회 글자 — {@link #notePrefix} 에서 띄어쓰기를 뗀 뒤 가장 긴 한글 덩어리(두 글자 이상).
     * 조회는 같은 브랜드(없으면 같은 제조사) 안에서 띄어쓰기를 뗀 이름에 이 글자가 든 제품을 가져온다(LIKE %글자%).
     * 한글은 전각 · 대소문자 차이가 없어 「ＡＢＣ 초콜릿」 ↔ 「ABC초콜릿」도 놓치지 않는다. 가져온 이름은 {@link #hasContentSibling} 이 다시 정확히 견준다.
     * 한글 덩어리가 없으면 빈 문자열 — 그때 조회는 같은 브랜드(없으면 같은 제조사) 제품을 모두 가져온다(전각 영문 이름도 놓치지 않게).
     * 함량 표기가 없으면 null.
     */
    public static String siblingProbe(String name) {
        String head = notePrefix(name);
        if (head == null) return null;
        String t = siblingKey(head);
        Matcher m = HANGUL_RUN.matcher(t);
        String best = "";
        while (m.find()) if (m.group().length() > best.length()) best = m.group();
        return best.length() >= 2 ? best : "";
    }

    /** 형제 조회에서 이름을 견주는 형식 — 띄어쓰기를 다 떼고 소문자로. DB 조회의 lower(replace(name, ' ', '')) 와 같은 일. */
    public static String siblingKey(String s) {
        return s == null ? "" : s.replace(" ", "").toLowerCase(Locale.ROOT);
    }

    /**
     * 함량만 다른 형제가 있나 — 함량 표기를 떼면 이름이 같은데 함량 숫자가 다른 우리 제품이 따로 있으면 true.
     * 예: 「리얼얼스 커피빈 초콜릿 (커피원두 12% 함유)」 ↔ 「… (볶은커피원두 10% 함유)」 — 다크 · 밀크처럼 다른 제품일 수 있는데
     * 쿠팡 상품명에는 함량이 없어 어느 쪽인지 알 수 없다. 함량은 「재료:숫자」 짝으로 견준다({@link #noteContents}).
     * 재료와 숫자가 같은 형제(띄어쓰기 · 적은 순서만 다름)와 함량 표기가 없는 형제는 형제로 보지 않는다.
     */
    public static boolean hasContentSibling(String name, Collection<String> others) {
        Set<String> mine = noteContents(name);
        if (mine.isEmpty() || others == null) return false;
        String key = compact(stripNotes(name));
        for (String o : others) {
            if (o == null) continue;
            Set<String> theirs = noteContents(o);
            if (!theirs.isEmpty() && !theirs.equals(mine) && compact(stripNotes(o)).equals(key)) return true;
        }
        return false;
    }

    /** 자동 연결(SAME · OTHER)을 확인 대기로 돌린다 — 함량 형제가 있을 때. 다른 판정은 그대로. */
    public static <T> Choice<T> holdContentSibling(Choice<T> c) {
        if (c.verdict() != Verdict.SAME && c.verdict() != Verdict.OTHER) return c;
        return new Choice<>(Verdict.REVIEW, c.item(), c.keyword(), "CONTENT_SIBLING · " + c.reason());
    }

    static String stripQty(String s) {
        String t = QTY.matcher(s).replaceAll(" ");
        t = COUNT.matcher(t).replaceAll(" ");
        t = UNIT_PIECE.matcher(t).replaceAll(" ");
        return t.replaceAll("\\s+", " ").strip();
    }

    static List<String> tokens(String s) {
        return tokens(s, true);
    }

    private static List<String> tokens(String s, boolean judging) {
        List<String> out = new ArrayList<>();
        for (String t : PUNCT.matcher(stripQty(norm(s, judging))).replaceAll(" ").split(" ")) {
            if (!t.isBlank()) out.add(t);
        }
        return out;
    }

    /** 제조사 · 브랜드 → 법인 표기를 뺀 붙여 쓴 이름들(「/」로 여러 곳이면 각각). */
    static List<String> makerCore(String maker) {
        List<String> out = new ArrayList<>();
        if (maker == null) return out;
        for (String part : maker.split("/")) {
            String nfkc = Normalizer.normalize(part, Normalizer.Form.NFKC);
            String c = compact(LEGAL.matcher(nfkc).replaceAll(" "));
            if (!c.isEmpty()) out.add(c);
        }
        return out;
    }

    /** 제조사 칸 — 「;」로 여러 곳이 적혔으면 첫 곳만. */
    private static String firstMaker(String maker) {
        if (maker == null) return null;
        String m = maker.split(";", -1)[0].strip();
        return m.isEmpty() ? null : m;
    }

    /** 우리 제품의 회사 이름들 — 브랜드가 맨 앞, 그다음 제조사. */
    static List<String> makers(Subject s) {
        List<String> out = new ArrayList<>(makerCore(firstMaker(s.maker())));
        for (String c : makerCore(s.brand())) {
            if (!out.contains(c)) out.add(0, c);
        }
        return out;
    }

    static List<String> brandAliases(List<String> makers) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String mc : makers) {
            WORDS.seedBrands().forEach((k, v) -> {
                if (mc.startsWith(k)) out.addAll(v);
            });
            out.addAll(WORDS.learnedBrands().getOrDefault(mc, List.of()));
        }
        out.remove("");
        return new ArrayList<>(out);
    }

    private static String removeOnce(String s, String piece) {
        int i = s.indexOf(piece);
        return i < 0 ? s : s.substring(0, i) + s.substring(i + piece.length());
    }

    /** 남은 글자에서 브랜드 별칭과 제조사 이름의 조각(2자 이상 · 긴 것부터)을 뗀다. */
    private static String stripMaker(String left, List<String> makers, List<String> aliases) {
        List<String> al = new ArrayList<>(aliases);
        al.sort(Comparator.comparingInt(String::length).reversed());
        for (String a : al) {
            if (!a.isEmpty() && left.contains(a)) left = removeOnce(left, a);
        }
        for (String mc : makers) {
            boolean changed = true;
            while (changed) {
                changed = false;
                String hit = null;
                for (int k = mc.length(); k > 1 && hit == null; k--) {
                    for (int i = 0; i + k <= mc.length(); i++) {
                        String piece = mc.substring(i, i + k);
                        if (left.contains(piece)) {
                            hit = piece;
                            break;
                        }
                    }
                }
                if (hit != null) {
                    left = removeOnce(left, hit);
                    changed = true;
                }
            }
        }
        return left;
    }

    // ── 쿠팡 상품명 해석 ───────────────────────────────────────────────────────

    record Title(String main, List<String> options, List<String> leads, boolean set, String compact) {}

    static Title parseTitle(String title) {
        String t = norm(title);
        List<String> leads = new ArrayList<>();
        for (Matcher m = LEAD.matcher(t); m.lookingAt(); m = LEAD.matcher(t)) {
            leads.add(m.group(1));
            t = t.substring(m.end());
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String w : SHIP_WORDS) {
                if (t.startsWith(w)) {
                    leads.add(w);
                    t = t.substring(w.length()).strip();
                    changed = true;
                }
            }
        }
        String[] parts = t.split(",", -1);
        String main = parts[0].strip();
        List<String> opts = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {
            if (!parts[i].strip().isEmpty()) opts.add(parts[i].strip());
        }
        return new Title(main, opts, leads, SET_MARK.matcher(t).find(), compact(stripQty(main)));
    }

    // ── 후보 하나 판정 ─────────────────────────────────────────────────────────

    /**
     * 쿠팡 이름에 「소스포함 · 소스증정 · 드레싱 동봉」처럼 우리 제품의 종류(소스 · 드레싱 …)가 딸린 구성품으로 적혔으면 그 말을 돌려준다.
     * 「가나다 꿔바로우소스 ↔ 가나다 꿔바로우 600g (소스증정)」 — 쿠팡 것은 소스가 딸린 꿔바로우라 우리 소스 제품이 아니다.
     * 「증정」은 판매 표식이라 뒤에서 지워지므로, 지우기 전 원래 이름으로 먼저 본다. 우리 이름에 그 종류 낱말이 없으면(「꿔바로우」) 해당 없음.
     */
    static String componentOfOurs(Subject subject, String candidateName) {
        String theirs = compact(candidateName);
        String ours = compact(stripNotes(subject.name()));
        for (String w : SAUCE_SUFFIX_WORDS) {
            if (!ours.contains(w)) continue;
            for (String cw : COMPONENT_WORDS) {
                if (theirs.contains(w + cw) && !ours.contains(w + cw)) return w + cw;
            }
        }
        return null;
    }

    /** 우리 제품과 쿠팡 상품명 하나를 견준다(이름 · 용량만 — 분류 · 브랜드 확인은 {@link #decide} 에서). */
    public static Judgement judge(Subject subject, String candidateName) {
        String component = componentOfOurs(subject, candidateName);
        if (component != null) return new Judgement('E', "COMPONENT:" + component);
        Judgement j = judgeOnce(subject, candidateName, false);
        boolean suffix = j.label() == 'B' && j.reason().startsWith("SUFFIX_DESCRIPTOR:");
        if (!suffix && (j.label() != 'E' || !j.reason().startsWith("LEFTOVER:"))) return j;
        String leftover = j.reason().substring(j.reason().indexOf(':') + 1);
        if (KIND_CHANGE_WORDS.stream().anyMatch(leftover::contains)) return j;
        // 「(소스포함)」처럼 쿠팡 쪽 유형 낱말이 딸린 구성품이면 다시 보지 않는다(「꿔바로우소스」 ↔ 「꿔바로우 (소스포함)」)
        if (suffix && COMPONENT_WORDS.stream().anyMatch(leftover::contains)) return j;
        // 남은 글자가 식품 유형 · 분류 낱말뿐이면 그것도 표식으로 보고 다시 본다(「파스타 소스」 「시리얼」 「즉석죽」 「왕교자 만두」)
        Judgement again = judgeOnce(subject, candidateName, true);
        if ((again.label() == 'A' || again.label() == 'B') && !again.reason().startsWith("SUFFIX_DESCRIPTOR:")) {
            return new Judgement(again.label(), again.reason() + " · TYPE_WORD:" + leftover);
        }
        return j;
    }

    private static Judgement judgeOnce(Subject subject, String candidateName, boolean typeWordsAsMarkers) {
        Title p = parseTitle(candidateName);
        List<String> makers = makers(subject);
        List<String> aliases = brandAliases(makers);
        String ourName = stripNotes(subject.name());
        List<String> ourToks = tokens(ourName);
        boolean ourSet = SET_MARK.matcher(norm(ourName)).find();
        String cc = p.compact();
        Set<String> markerC = typeWordsAsMarkers ? RETRY_MARKER_C : BASE_MARKER_C;

        if (p.set() && !ourSet) return new Judgement('D', "SET_MARK");

        List<String> optAndLeads = new ArrayList<>(p.options());
        optAndLeads.addAll(p.leads());
        String optC = compact(stripQty(String.join(" ", optAndLeads)));

        // 1) 우리 낱말이 쿠팡 상품명에 다 있나 — 빠져도 되는 것은 우리 브랜드 · 제조사 낱말뿐.
        //    원래 상품명으로 먼저 맞추고, 빠진 낱말이 있으면 브랜드를 뗀 상품명으로 다시(덜 빠지는 쪽)
        Cover cov = cover(ourToks, cc, optC, markerC);
        if (!cov.missing().isEmpty()) {
            Cover second = cover(ourToks, stripMaker(cc, makers, aliases), optC, markerC);
            if (second.missing().size() < cov.missing().size()) cov = second;
        }
        String left = cov.left();
        List<String> missing = cov.missing();
        boolean anyHit = ourToks.stream().anyMatch(t -> !missing.contains(compact(t)));
        if (!anyHit) return new Judgement('D', "NO_SHARED_TOKEN");
        List<String> realMissing = new ArrayList<>();
        for (String m : missing) {
            boolean alias = aliases.stream().anyMatch(a -> m.equals(a) || m.startsWith(a));
            boolean makerPiece = m.length() >= 2 && makers.stream().anyMatch(mc -> mc.startsWith(m));
            if (!alias && !makerPiece) realMissing.add(m);
        }
        if (!realMissing.isEmpty()) {
            boolean flav = realMissing.stream().anyMatch(m -> VARIANT_WORDS.contains(m) || m.endsWith("맛") || FORM_WORDS.contains(m));
            return new Judgement(flav ? 'C' : 'D', "MISSING:" + String.join("|", realMissing));
        }
        // 쉼표 뒤 옵션 · 앞 대괄호에 우리 이름에 없는 판 낱말(제로 · 저지방)이나 「○○맛」이 있으면 다른 제품
        String ourCompact = compact(ourName);
        List<String> optionVariant = new ArrayList<>();
        for (String w : byLengthDesc(OPTION_VARIANT_WORDS)) {
            String wc = compact(w);
            if (optC.contains(wc) && !ourCompact.contains(wc)) optionVariant.add(w);
        }
        for (String item : optAndLeads) {
            Matcher om = FLAVOR.matcher(compact(stripQty(item)));
            while (om.find()) {
                String f = om.group(1) + "맛";
                if (!ourCompact.contains(compact(om.group(1))) && !optionVariant.contains(f)) optionVariant.add(f);
            }
        }
        if (!optionVariant.isEmpty()) return new Judgement('C', "OPTION_VARIANT:" + String.join("|", optionVariant));

        // 2) 남은 글자 — 브랜드 · 제조사를 지우고, 판 · 맛 · 형태 · 크기 낱말이 남았으면 갈라 본다
        left = stripMaker(left, makers, aliases);
        String ourC = compact(ourName);
        boolean ourHasVariant = VARIANT_WORDS.stream().anyMatch(x -> ourC.contains(compact(x)));
        List<String> foundV = new ArrayList<>();
        List<String> foundF = new ArrayList<>();
        List<String> foundZ = new ArrayList<>();
        for (String w : byLengthDesc(VARIANT_WORDS)) {
            String wc = compact(w);
            if (!wc.isEmpty() && left.contains(wc)) {
                left = removeOnce(left, wc);
                if (DEFAULT_VARIANT.contains(w) && !ourHasVariant) continue;   // 「오리지널」은 기본 판
                foundV.add(w);
            }
        }
        for (String w : byLengthDesc(FORM_WORDS)) {
            String wc = compact(w);
            if (!wc.isEmpty() && left.contains(wc)) {
                left = removeOnce(left, wc);
                foundF.add(w);
            }
        }
        for (String w : byLengthDesc(SIZE_WORDS)) {
            String wc = compact(w);
            if (!wc.isEmpty() && left.contains(wc)) {
                left = removeOnce(left, wc);
                foundZ.add(w);
            }
        }
        List<String> ing = new ArrayList<>();
        for (String w : byLengthDesc(INGREDIENT_WORDS)) {
            String wc = compact(w);
            if (left.contains(wc) && !ourC.contains(wc)) ing.add(w);
        }
        if (!ing.isEmpty()) return new Judgement('C', "INGREDIENT_EXTRA:" + String.join("|", ing));
        List<String> flav = new ArrayList<>(foundV);
        Matcher fm = FLAVOR.matcher(left);
        while (fm.find()) flav.add(fm.group(1) + "맛");
        if (!flav.isEmpty()) return new Judgement('C', "VARIANT_EXTRA:" + String.join("|", flav));
        if (!foundF.isEmpty()) return new Judgement('C', "FORM_EXTRA:" + String.join("|", foundF));
        // 판매 표식 · 분류 낱말 · 숫자 · 곱하기 표시는 제품을 바꾸지 않는다
        for (String w : typeWordsAsMarkers ? RETRY_MARKERS : BASE_MARKERS) {
            String wc = compact(w);
            while (!wc.isEmpty() && left.contains(wc)) left = removeOnce(left, wc);
        }
        left = left.replaceAll("\\d+", "");
        if (left.chars().allMatch(ch -> ch == 'x')) left = "";
        if (!left.isEmpty()) {
            // 우리 이름이 (브랜드를 뗀) 쿠팡 상품명 맨 앞에 통째로 있으면, 남은 글자는 판매자가 뒤에 붙인 설명으로 본다
            String oursCore = compact(stripQty(norm(ourName)));
            String oursBare = stripMaker(oursCore, makers, aliases);
            String theirsBare = stripMaker(cc, makers, aliases);
            if ((oursCore.length() >= SUFFIX_MIN_LEN && theirsBare.startsWith(oursCore))
                    || (oursBare.length() >= SUFFIX_MIN_LEN && theirsBare.startsWith(oursBare))) {
                return new Judgement('B', "SUFFIX_DESCRIPTOR:" + left);
            }
            return new Judgement('E', "LEFTOVER:" + left);
        }
        // 3) 용량 — 크기 낱말(미니 · 대용량)이 한쪽에만 있으면 다른 용량
        String mainC = compact(p.main());
        boolean ourSizeWordMissing = ourToks.stream().filter(SIZE_WORDS::contains).anyMatch(w -> !mainC.contains(compact(w)));
        if (!foundZ.isEmpty() || ourSizeWordMissing) return new Judgement('B', "SIZE_WORD");
        PackSize theirs = PackSize.parse(candidateName);
        PackSize ours = PackSize.parse(ourName);
        if (theirs.unit() == null) return new Judgement('B', "SIZE_UNKNOWN_CAND");
        if (ours.unit() == null) return new Judgement('B', "SIZE_UNKNOWN_OURS");
        if (ours.unit() != theirs.unit()) return new Judgement('B', "SIZE_KIND_DIFF");
        BigDecimal a = ours.amount();
        BigDecimal b = theirs.amount();
        if (a.subtract(b).abs().compareTo(a.max(b).multiply(new BigDecimal("0.02"))) <= 0) return new Judgement('A', "SIZE_EQ");
        return new Judgement('B', "SIZE_DIFF:" + b.toPlainString() + theirs.unit().label());
    }

    private record Cover(String left, List<String> missing) {}

    private static Cover cover(List<String> ourToks, String s, String optC, Set<String> markerC) {
        String left = s;
        List<String> miss = new ArrayList<>();
        List<String> toks = new ArrayList<>(ourToks);
        toks.sort(Comparator.comparingInt(String::length).reversed());
        for (String t : toks) {
            String tc = compact(t);
            if (tc.isEmpty()) continue;
            if (markerC.contains(tc) || CODE_TOKEN.matcher(tc).matches()) continue;   // 우리 이름 속 「냉동」 · 제품 코드는 견주지 않는다
            left = left.replace(tc + "맛", tc);                                       // 「초코」 ↔ 「초코맛」
            if ((tc.endsWith("맛") || tc.endsWith("향")) && tc.length() >= 3 && !left.contains(tc)
                    && left.contains(tc.substring(0, tc.length() - 1))) {
                tc = tc.substring(0, tc.length() - 1);                                // 「오렌지향 ↔ 오렌지」
            }
            if (!left.contains(tc)) {
                for (String[] a : OUR_ALIASES) {
                    if (tc.startsWith(a[0]) && left.contains(a[1] + tc.substring(a[0].length()))) {
                        tc = a[1] + tc.substring(a[0].length());
                        break;
                    }
                }
            }
            if (left.contains(tc)) {
                left = removeOnce(left, tc);
            } else if (!optC.contains(tc)) {                                          // 맛이 쉼표 뒤 옵션 · 맨 앞 대괄호에 적힌 상품은 통과
                String pc = tc.length() >= 4 ? pieces(tc, left) : null;
                if (pc != null) left = pc;
                else miss.add(tc);
            }
        }
        return new Cover(left, miss);
    }

    /** 붙여 쓴 낱말을 2자 이상 조각(최대 3개)으로 나눠 s 안에서 모두 찾으면 남은 s — 어순 차이(「아몬드호두율무차」 ↔ 「호두 아몬드 율무차」). */
    private static String pieces(String tc, String s) {
        String rest = tc;
        String cur = s;
        int n = 0;
        while (!rest.isEmpty()) {
            if (++n > 3) return null;
            boolean found = false;
            for (int k = rest.length(); k > 1; k--) {
                String piece = rest.substring(0, k);
                if (cur.contains(piece)) {
                    cur = removeOnce(cur, piece);
                    rest = rest.substring(k);
                    found = true;
                    break;
                }
            }
            if (!found) return null;
        }
        return cur;
    }

    // ── 자동 연결 조건 ────────────────────────────────────────────────────────

    /** 회사 이름 → 견줄 붙여 쓴 이름들(법인 표기 뺀 것 · 그대로 붙인 것 · 2자 이상). */
    private static Set<String> nameTokens(String x) {
        Set<String> toks = new LinkedHashSet<>();
        if (x == null || x.isBlank()) return toks;
        toks.addAll(makerCore(x));
        toks.add(compact(x));
        toks.removeIf(t -> t == null || t.length() < 2);
        return toks;
    }

    /** 남은 글자가 제품 종류 낱말만으로 이뤄졌나(긴 낱말부터 앞에서 떼어 본다). */
    static boolean onlyTypeWords(String left) {
        if (left == null || left.isEmpty()) return false;
        String rest = left;
        List<String> words = byLengthDesc(SUFFIX_TYPE_WORDS);
        while (!rest.isEmpty()) {
            String hit = null;
            for (String w : words) {
                if (rest.startsWith(w)) {
                    hit = w;
                    break;
                }
            }
            if (hit == null) return false;
            rest = rest.substring(hit.length());
        }
        return true;
    }

    /** 고른 후보를 자동으로 이어도 되나 — 안 되면 그 까닭(운영자 확인), 되면 null. */
    static String holdReason(Subject s, Candidate c, Judgement j) {
        List<String> why = new ArrayList<>();
        String cat = c.category() == null ? "" : c.category().strip();
        if (!FOOD_CATEGORIES.contains(cat)) why.add("분류:" + (cat.isEmpty() ? "모름" : cat));
        Set<String> brand = nameTokens(s.brand());
        Set<String> maker = nameTokens(firstMaker(s.maker()));
        Set<String> company = new LinkedHashSet<>(brand);
        company.addAll(maker);
        String ourName = stripNotes(s.name());
        String ours = compact(ourName);
        String theirs = compact(c.name());
        // 우리 이름에 적힌 브랜드는 쿠팡 이름에도 있어야 한다(제조사가 맞아도 — 같은 공장의 다른 브랜드일 수 있다)
        boolean brandNamed = brand.stream().anyMatch(ours::contains);
        boolean makerNamed = maker.stream().anyMatch(ours::contains);
        if ((brandNamed && brand.stream().noneMatch(theirs::contains))
                || (!brandNamed && makerNamed && maker.stream().noneMatch(theirs::contains))) {
            why.add("우리 이름의 브랜드가 쿠팡 이름에 없음");
        }
        int sd = j.reason().indexOf("SUFFIX_DESCRIPTOR:");
        if (sd >= 0 && !onlyTypeWords(j.reason().substring(sd + "SUFFIX_DESCRIPTOR:".length()).split(" ")[0])) {
            why.add("쿠팡 이름 뒤에 설명 글자가 더 붙음");
        }
        List<String> ourToks = new ArrayList<>();
        for (String tok : tokens(ourName)) {
            String tc = compact(tok);
            if (!tc.isEmpty() && !BASE_MARKER_C.contains(tc) && !tc.matches("\\d+")) ourToks.add(tok);
        }
        if (!ourToks.isEmpty()) {
            String last = compact(ourToks.get(ourToks.size() - 1));
            for (String w : SAUCE_SUFFIX_WORDS) {
                if (!last.isEmpty() && !ours.contains(w) && theirs.contains(last + w)) {
                    why.add("쿠팡 이름이 우리 이름 + 「" + w + "」 꼴(" + w + " 제품일 수 있음)");
                    break;
                }
            }
        }
        if (company.stream().noneMatch(theirs::contains)) why.add("쿠팡 이름에 우리 브랜드 · 제조사가 없음");
        return why.isEmpty() ? null : String.join(" / ", why);
    }

    // ── 검색어 ────────────────────────────────────────────────────────────────

    public static Keywords keywords(Subject s) {
        String name = stripNotes(s.name());
        String brand = s.brand() == null ? "" : s.brand().strip();
        LinkedHashSet<String> main = new LinkedHashSet<>();
        if (!brand.isEmpty()) {                                                   // 브랜드 + 이름(이름에 브랜드가 있으면 이름 그대로)
            main.add(cut(compact(name).contains(compact(brand)) ? name : brand + " " + name));
        }
        String q1 = String.join(" ", tokens(name, false));
        main.add(cut(q1));                                                        // 이름
        List<String> makers = makers(s);
        List<String> al = brandAliases(makers);
        String c1 = compact(q1);
        boolean aliasInName = al.stream().anyMatch(c1::contains);
        if (!al.isEmpty() && !aliasInName) main.add(cut(al.get(0) + " " + q1));  // 별칭 브랜드 + 이름
        String q3 = String.join(" ", tokens(PARENS.matcher(name).replaceAll(" "), false));
        if (!q3.equals(q1)) main.add(cut(q3));                                    // 괄호 뺀 이름
        main.remove("");
        String fallback = null;                                                   // 짧은 제조사 이름 + 이름
        if (!q1.isEmpty() && !aliasInName) {
            Set<String> used = new HashSet<>();
            if (!al.isEmpty()) used.add(al.get(0));
            al.stream().skip(1).filter(b -> !used.contains(b) && !c1.contains(b)).findFirst().ifPresent(used::add);
            for (String m : makers) {
                if (m.length() >= 2 && m.length() <= 6 && !c1.contains(m) && !used.contains(m)) {
                    fallback = cut(m + " " + q1);
                    break;
                }
            }
        }
        if (fallback != null && (fallback.isEmpty() || main.contains(fallback))) fallback = null;
        return new Keywords(new ArrayList<>(main), fallback);
    }

    /** 쿠팡 검색어 상한 50자 — 넘으면 50자 안의 마지막 띄어쓰기에서 자른다. */
    static String cut(String q) {
        String t = q == null ? "" : q.strip();
        if (t.length() <= KEYWORD_MAX) return t;
        String head = t.substring(0, KEYWORD_MAX);
        int sp = head.lastIndexOf(' ');
        return (sp > 0 ? head.substring(0, sp) : head).strip();
    }

    // ── 고르기 ────────────────────────────────────────────────────────────────

    /**
     * 검색 결과들(검색어 순서)에서 고른다. 차례는 ① 자동 연결 조건을 넘는 같은 용량 후보(A) ② 조건을 넘는 다른 용량 후보(B)
     * ③ 조건을 못 넘는 A ④ 조건을 못 넘는 B — ③ · ④ 는 운영자 확인(REVIEW). 각 단계 안에서는 검색어 순서 · 쿠팡 순서가 앞인 것.
     * 후보의 이름 · 분류는 toCandidate 로 꺼낸다.
     */
    public static <T> Choice<T> decide(Subject subject, List<Search<T>> searches, Function<T, Candidate> toCandidate) {
        Pick<T> passA = null, passB = null, heldA = null, heldB = null;
        for (Search<T> search : searches) {
            if (search == null || search.items() == null) continue;
            for (T it : search.items()) {
                Candidate c = toCandidate.apply(it);
                if (c == null || c.name() == null || c.name().isBlank()) continue;
                Judgement j = judge(subject, c.name());
                if (j.label() != 'A' && j.label() != 'B') continue;
                String hold = holdReason(subject, c, j);
                Pick<T> p = new Pick<>(it, c, search.keyword(), j, hold);
                if (j.label() == 'A') {
                    if (hold == null && passA == null) passA = p;
                    if (hold != null && heldA == null) heldA = p;
                } else {
                    if (hold == null && passB == null) passB = p;
                    if (hold != null && heldB == null) heldB = p;
                }
            }
            if (passA != null) break;   // 더 나은 후보는 없다 — 남은 검색 결과는 보지 않는다
        }
        Pick<T> p = passA != null ? passA : passB != null ? passB : heldA != null ? heldA : heldB;
        if (p == null) return Choice.none();
        if (p.hold() != null) return new Choice<>(Verdict.REVIEW, p.item(), p.keyword(), p.judgement().reason() + " · 확인: " + p.hold());
        boolean sameSize = p.judgement().label() == 'A'
                && PackSize.compare(subject.name(), p.candidate().name()) == PackSize.Match.SAME;
        return new Choice<>(sameSize ? Verdict.SAME : Verdict.OTHER, p.item(), p.keyword(), p.judgement().reason());
    }

    private record Pick<T>(T item, Candidate candidate, String keyword, Judgement judgement, String hold) {}
}
