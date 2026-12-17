package com.example.nutriuniv.domain.ingredient.calc;

import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 원료 사전 (필터 명세 12-11 「서버가 할 일」) — 칩 판정 · 「빠짐없이 적힘」 판정 · 설탕 칩 예외가 모두 이 사전 하나를 본다.
 * 모든 말은 정규화한 꼴(NFKC · 소문자 · 띄어쓰기 없음)로 적는다. 목록을 고치면 IngredientDictionaryTest 를 같이 본다.
 */
public final class IngredientDictionary {

    private IngredientDictionary() {}

    // ── 당알코올 · 환원 (설탕 칩 건너뜀 · 빠짐없이 적힘 통과가 같은 목록) ──────────────────────

    public static final List<String> SUGAR_ALCOHOLS = List.of(
            "말티톨", "솔비톨", "소르비톨", "소비톨", "폴리글리시톨", "이소말트", "에리스리톨", "자일리톨", "만니톨", "락티톨");

    /** 당알코올과 그 시럽 · 분말 — 이 꼴이면 빠짐없이 적힘을 통과한다. */
    static final Pattern SUGAR_ALCOHOL_NAME = Pattern.compile(
            "^(d-)?(" + String.join("|", SUGAR_ALCOHOLS) + ")(시럽|분말|액|파우더|가루)?$");

    /** 이름에 당알코올이 들었거나 「환원」으로 시작하면 설탕 칩이 보지 않는다(말티톨시럽 · 소비톨시럽 · 환원물엿 · 환원맥아당). */
    public static boolean sugarAlcoholLike(String name) {
        if (name.startsWith("환원")) return true;
        for (String s : SUGAR_ALCOHOLS) if (name.contains(s)) return true;
        return false;
    }

    // ── 빠짐없이 적힘 ───────────────────────────────────────────────────────────

    /** 한 가지로 보는 말 — 아래 섞은 원재료 규칙 · 드문 이름 규칙보다 먼저 통과한다(끝말만 「류」 · 「크림」인 말도 여기). */
    static final Set<String> PASS = Set.of(
            "설탕", "소금", "정제소금", "천일염", "정제수", "물", "식용유", "대두유", "올리브유", "버터", "우유", "탈지분유",
            "유크림", "생크림", "계란", "달걀", "난백", "난황", "밀가루", "쌀가루", "전분", "물엿", "올리고당", "꿀", "식초",
            "효모", "베이킹파우더", "석류");

    /** 속을 안 밝힌 섞은 원재료 — 이 말로 끝나는 이름(괄호로 속을 밝히지 않은 가장 안쪽 이름)이 있으면 빠짐없이 적히지 않은 것. */
    static final List<String> MIXED = List.of(
            "간장", "된장", "고추장", "쌈장", "춘장", "청국장", "케첩", "마요네즈", "액상차", "개량제", "가공버터", "가공유크림",
            "혼합분말", "분말유크림", "식품첨가물", "향미유", "복합원료", "원료혼합");

    /** 섞은 원재료 이름 끝말. */
    static final List<String> MIXED_ENDINGS = List.of(
            "가공품", "가공식품", "류", "소스", "믹스", "제제", "조리식품", "조미식품", "시즈닝", "페이스트", "베이스", "드레싱",
            "토핑", "필링", "초콜릿", "초콜렛", "과자", "쿠키", "어묵", "햄", "소시지", "만두", "시럽", "잼", "크림", "양념",
            "조미료", "스프", "다대기", "고명", "반죽", "빵", "떡", "면", "김치", "장아찌", "절임", "젓갈");

    /** 분석 완료 제품 전체에서 이보다 적게 나오는 이름은 무엇인지 모른다(처음 보는 상표명일 수 있다). */
    public static final int RARE_BELOW = 5;

    // ── 용도명 ─────────────────────────────────────────────────────────────────

    /** 식품첨가물 용도명 — 「물질(용도명)」의 괄호는 용도 표시라 넘어간다. 이름이 용도명뿐이면 무엇인지 모른다. */
    static final Set<String> USE_NAMES = Set.of(
            "감미료", "합성감미료", "인공감미료", "천연감미료", "보존료", "합성보존료", "산도조절제", "유화제", "증점제", "증점안정제",
            "안정제", "착색료", "합성착색료", "천연착색료", "향미증진제", "산화방지제", "발색제", "표백제", "팽창제", "응고제",
            "젤형성제", "겔형성제", "습윤제", "피막제", "영양강화제", "향료", "합성향료", "천연향료", "착향료", "제조용제",
            "거품제거제", "소포제", "고결방지제", "밀가루개량제", "분사제", "이형제", "추출용제", "충전제", "효소제", "광택제",
            "살균제", "여과보조제", "산미료", "결착제", "품질개량제", "감미제", "색소", "식용색소", "이산화탄소");

    // ── 원산지 · 함량 ───────────────────────────────────────────────────────────

    /** 원산지로 보는 나라 · 지역 이름(뒤에 「산」이 붙거나 그대로). 「구연산」 같은 산 이름과 헷갈리지 않게 목록으로만 본다. */
    static final Set<String> PLACES = Set.of(
            "국", "국내", "수입", "외국", "해외",
            "미국", "중국", "호주", "오스트레일리아", "캐나다", "브라질", "태국", "베트남", "인도", "인도네시아", "필리핀",
            "말레이시아", "뉴질랜드", "칠레", "페루", "아르헨티나", "멕시코", "독일", "프랑스", "이탈리아", "스페인", "네덜란드",
            "벨기에", "덴마크", "노르웨이", "영국", "아일랜드", "폴란드", "러시아", "일본", "대만", "터키", "튀르키예", "이스라엘",
            "남아공", "남아프리카공화국", "우크라이나", "헝가리", "오스트리아", "스위스", "그리스", "포르투갈", "스웨덴", "핀란드",
            "에콰도르", "콜롬비아", "파키스탄", "스리랑카", "미얀마", "캄보디아", "라오스", "몽골", "이란", "이집트", "모로코",
            "케냐", "에티오피아", "가나", "코트디부아르", "우루과이", "파라과이", "볼리비아", "과테말라", "코스타리카", "싱가포르",
            "홍콩", "체코", "루마니아", "불가리아", "세르비아", "리투아니아", "라트비아", "에스토니아", "카자흐스탄", "우즈베키스탄",
            "사우디아라비아", "아랍에미리트", "튀니지", "유럽", "북미", "남미", "동남아",
            "제주", "제주도", "강원", "강원도", "경기", "경기도", "충북", "충남", "충청", "충청북도", "충청남도", "전북", "전남",
            "전라", "전라북도", "전라남도", "경북", "경남", "경상", "경상북도", "경상남도", "서울", "부산", "대구", "인천", "광주",
            "대전", "울산", "세종");

    /** 괄호 속 · 쉼표 조각이 이것뿐이면 원재료가 아니다(원산지 · 함량 머리말). */
    static final Set<String> META = Set.of("원산지", "고형분", "함량", "함유", "함유량", "기준", "이상", "이하", "미만");

    // ── 칩별 포함 이름 ──────────────────────────────────────────────────────────

    /** 원재료 글 안에 이 말이 있으면 포함(감미료 · 첨가물 · 단백질 칩). 무감미료 · 무MSG · 무설탕 · 기름 칩은 아래 따로. */
    static final Map<IngredientChip, List<String>> CONTAINS;

    static {
        Map<IngredientChip, List<String>> m = new EnumMap<>(IngredientChip.class);
        m.put(IngredientChip.NO_ASPARTAME, List.of("아스파탐"));
        m.put(IngredientChip.NO_SACCHARIN, List.of("사카린"));
        m.put(IngredientChip.NO_ERYTHRITOL, List.of("에리스리톨"));
        m.put(IngredientChip.NO_MALTITOL, List.of("말티톨", "환원물엿"));
        m.put(IngredientChip.STEVIA, List.of("스테비", "레바우디", "stevi", "rebaudi"));
        m.put(IngredientChip.ALLULOSE, List.of("알룰로스", "알루로스", "알룰로오스", "사이코스", "싸이코오스", "allulose", "psicose"));
        m.put(IngredientChip.XYLITOL, List.of("자일리톨", "xylitol"));
        m.put(IngredientChip.NO_PRESERVATIVE, List.of(
                "소브산", "소르빈산", "안식향산", "프로피온산", "데히드로초산", "나이신", "나타마이신", "자몽종자추출물", "폴리리신", "보존료"));
        m.put(IngredientChip.NO_TAR_COLOR, List.of("타르색소"));
        m.put(IngredientChip.NO_COLOR_FIXATIVE, List.of("아질산나트륨", "질산나트륨", "질산칼륨", "발색제"));
        m.put(IngredientChip.WHEY, List.of("유청단백", "분리유청", "농축유청", "가수분해유청", "유청분말", "whey", "wpc", "wpi"));
        m.put(IngredientChip.WPI, List.of("분리유청", "wpi", "wheyproteinisolate", "wheyisolate"));
        m.put(IngredientChip.SOY_PROTEIN, List.of("대두단백", "콩단백", "soyprotein"));
        m.put(IngredientChip.MILK_PROTEIN, List.of("카제인", "밀크프로틴", "우유단백", "mpc", "mpi"));
        m.put(IngredientChip.PEA_PROTEIN, List.of("완두단백", "완두콩단백", "peaprotein"));

        // 무감미료 = 자기 이름 + 개별 감미료 칩 이름 전부(같은 목록을 보아야 「무감미료」+「알룰로스」가 늘 0개)
        List<String> sweet = new ArrayList<>(List.of(
                "수크랄로스", "아세설팜", "소비톨", "솔비톨", "소르비톨", "이소말트", "락티톨", "만니톨", "폴리글리시톨", "나한과", "감초",
                "타가토스", "네오탐", "어드밴탐", "자일로오스", "리보오스", "글리실리진", "토마틴", "감미료"));
        for (IngredientChip c : List.of(IngredientChip.NO_ASPARTAME, IngredientChip.NO_SACCHARIN, IngredientChip.NO_ERYTHRITOL,
                IngredientChip.NO_MALTITOL, IngredientChip.STEVIA, IngredientChip.ALLULOSE, IngredientChip.XYLITOL)) {
            for (String w : m.get(c)) if (!sweet.contains(w)) sweet.add(w);
        }
        m.put(IngredientChip.NO_SWEETENER, List.copyOf(sweet));
        CONTAINS = Collections.unmodifiableMap(m);
    }

    /** 번호가 붙은 타르색소 — 「식용색소적색제40호」 · 「황색4호」 · 「청색제1호알루미늄레이크」. */
    static final Pattern TAR_COLOR = Pattern.compile("(적색|황색|청색|녹색)(제)?[0-9]+호");

    /** 물질 이름 없이 이 말만 적으면 무타르색소는 판단 불가(과일 · 채소 색소일 수 있음). */
    static final Set<String> COLOR_USE_ONLY = Set.of("착색료", "합성착색료", "천연착색료", "색소", "식용색소");

    /** 무MSG — 원재료 이름 하나씩. L-글루탐산 · 글루탐산칼륨은 다른 물질이라 보지 않는다. */
    static final List<String> MSG = List.of("글루탐산나트륨", "글루타민산나트륨");

    // ── 무설탕 ─────────────────────────────────────────────────────────────────

    /** 원재료 이름이 이 말로 끝나면 설탕류(뒤에 분말 · 파우더 · 가루 · 액 · 고형분이 붙어도 같다). */
    static final List<String> SUGAR_ENDINGS = List.of(
            "설탕", "정백당", "원당", "백당", "흑당", "슈가파우더", "당밀", "물엿", "올리고당가공품", "올리고당", "꿀", "당시럽", "시럽",
            "당류가공품", "포도당", "과당", "맥아당", "엿당", "유당", "덱스트로스", "수크로스", "조청", "잼", "농축과즙", "과즙농축액",
            "기타엿");

    /** 과일 이름 — 뒤에 농축액 · 농축즙 · 농축분말 · 농축과즙이 붙으면 설탕류. */
    public static final List<String> FRUITS = List.of(
            "사과", "배", "포도", "청포도", "적포도", "백포도", "레몬", "라임", "석류", "자두", "매실", "유자", "오렌지", "감귤", "귤",
            "자몽", "딸기", "블루베리", "크랜베리", "라즈베리", "블랙베리", "체리", "타트체리", "복숭아", "살구", "망고", "파인애플",
            "바나나", "키위", "참다래", "멜론", "수박", "대추", "오미자", "복분자", "아로니아", "아세로라", "구아바", "패션후르츠",
            "패션프루트", "리치", "파파야", "무화과", "감", "모과", "한라봉", "천혜향", "레드향", "청귤", "머루", "산딸기", "오디",
            "블랙커런트", "엘더베리", "노니", "과일", "혼합과일");

    static final Pattern SUGAR_SUFFIX = Pattern.compile("(분말|파우더|가루|액|고형분)$");

    static final Pattern FRUIT_CONCENTRATE = Pattern.compile(
            "(" + String.join("|", FRUITS) + ")(과즙)?농축(액|즙|분말|과즙)(분말|파우더|가루|액|고형분)?$");

    static final Pattern CONCENTRATED_FRUIT_JUICE = Pattern.compile(
            "농축(" + String.join("|", FRUITS) + ")(과)?즙$");

    // ── 기름 ───────────────────────────────────────────────────────────────────

    static final List<String> PALM = List.of("팜유", "팜올레인", "팜스테아린", "팜핵", "팜분별", "palm");

    static final List<String> SHORTENING = List.of("쇼트닝", "마가린", "경화유", "수소첨가유");

    /** 바탕 기름을 밝히지 않으면 무엇인지 모르는 기름 이름(끝말). 긴 것부터. */
    static final List<String> GENERIC_OILS = List.of(
            "정제가공유지", "식물성유지", "식물성기름", "혼합식용유", "수소첨가유", "에스테르화유", "가공유지", "식물성유", "식용유",
            "혼합유", "쇼트닝", "마가린", "경화유", "유지");

    /** 앞말이 맛 이름이라 괄호 속 기름만 보는 이름. */
    static final List<String> FLAVOR_OILS = List.of("풍미유", "조미유", "맛기름", "시즈닝오일");

    /** 괄호 없이 적으면 무엇인지 모르는 이름. */
    static final List<String> OIL_CONTAINING = List.of("식물성크림", "모조치즈");

    /** 이름 앞에 오면 바탕 기름을 밝힌 것. */
    static final List<String> BASE_OILS = List.of(
            "대두", "콩", "야자", "코코넛", "카놀라", "채종", "유채", "올리브", "해바라기", "옥수수", "미강", "쌀겨", "현미", "포도씨",
            "면실", "참깨", "들깨", "땅콩", "아몬드", "아보카도", "홍화", "팜", "우지", "돈지", "버터", "카카오", "시어");

    /** 괄호 속 이름이 이 말로 끝나면 기름 이름이다. */
    static final Pattern OIL_NAME = Pattern.compile(".*(유|오일|기름|버터|지)$");

    /** 「…유」로 끝나지만 기름이 아닌 말. */
    static final Set<String> NOT_OILS = Set.of("우유", "두유", "원유", "탈지우유", "전지우유", "가공유", "발효유", "농축우유");

    // ── 유기농 ─────────────────────────────────────────────────────────────────

    static final List<String> ORGANIC = List.of("유기농", "유기가공", "오가닉", "organic");
}