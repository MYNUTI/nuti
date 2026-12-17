package com.example.nutriuniv.domain.ingredient.enums;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;

import java.util.Arrays;
import java.util.List;

/**
 * 원재료 필터 칩 21개 (필터 명세 12-11 · 원재료 탭).
 * <ul>
 *   <li>FREE(「무○○」 12개): 원재료가 빠짐없이 적혔고 그 원료가 「미포함」인 제품만 보인다. 여러 개 고르면 그리고</li>
 *   <li>HAS(감미료 「포함」 줄 3개 · 단백질 종류 5개 · 유기농 1개): 「포함」인 제품만 보인다. 줄 · 칸 안은 또는</li>
 * </ul>
 * 칸 순서(위에서부터): 단백질 종류 · 감미료 · 첨가물 · 기름 · 유기농. 감미료 칸만 「미포함」 · 「포함」 두 줄.
 * enabled = false 인 칩은 판정은 하되 화면 · 필터에 내지 않는다(표시 · 광고 규정 검토 결과로 끌 수 있게 · 12-09).
 */
public enum IngredientChip {
    // ── 단백질 종류 (단백질 제품 중분류 4곳에서만) ──
    WHEY(0, "유청", Section.PROTEIN, Row.INCLUDED, true,
            "유청: 농축유청(WPC), 분리유청(WPI), 가수분해유청 중 하나라도 들어간 제품"),
    WPI(1, "분리유청(WPI)", Section.PROTEIN, Row.INCLUDED, true,
            "분리유청(WPI): 분리유청이 들어간 제품 / 「유청」을 고르면 분리유청 제품도 함께 나와요"),
    SOY_PROTEIN(2, "대두", Section.PROTEIN, Row.INCLUDED, true,
            "대두: 분리대두단백 같은 콩 단백질이 들어간 제품"),
    MILK_PROTEIN(3, "우유 단백", Section.PROTEIN, Row.INCLUDED, true,
            "우유 단백: 카제인, 우유단백질(MPC)이 들어간 제품"),
    PEA_PROTEIN(4, "완두", Section.PROTEIN, Row.INCLUDED, true,
            "완두: 완두 단백질이 들어간 제품"),

    // ── 감미료 · 미포함 ──
    NO_SWEETENER(5, "무감미료", Section.SWEETENER, Row.FREE, true,
            "무감미료: 수크랄로스, 스테비아, 알룰로스, 에리스리톨, 말티톨처럼 설탕 대신 단맛을 내는 원료가 원재료에 없는 제품"),
    NO_SUGAR(6, "무설탕", Section.SWEETENER, Row.FREE, true,
            "무설탕: 설탕, 물엿, 올리고당, 꿀, 시럽, 과일 농축액 같은 당이 원재료에 없는 제품 / 말티톨 같은 당알코올, 과일이나 우유에 원래 있는 당은 있을 수 있어요"),
    NO_ASPARTAME(7, "무아스파탐", Section.SWEETENER, Row.FREE, true,
            "무아스파탐: 원재료에 아스파탐이 없는 제품 / 다른 감미료는 있을 수 있어요"),
    NO_SACCHARIN(8, "무사카린", Section.SWEETENER, Row.FREE, true,
            "무사카린: 원재료에 사카린(사카린나트륨)이 없는 제품 / 다른 감미료는 있을 수 있어요"),
    NO_ERYTHRITOL(9, "무에리스리톨", Section.SWEETENER, Row.FREE, true,
            "무에리스리톨: 원재료에 에리스리톨이 없는 제품 / 다른 감미료는 있을 수 있어요"),
    NO_MALTITOL(10, "무말티톨", Section.SWEETENER, Row.FREE, true,
            "무말티톨: 원재료에 말티톨(말티톨시럽, 환원물엿)이 없는 제품 / 다른 감미료는 있을 수 있어요"),

    // ── 감미료 · 포함 ──
    STEVIA(11, "스테비아", Section.SWEETENER, Row.INCLUDED, true,
            "스테비아: 원재료에 스테비아가 든 제품 / 다른 감미료가 같이 든 제품도 있어요"),
    ALLULOSE(12, "알룰로스", Section.SWEETENER, Row.INCLUDED, true,
            "알룰로스: 원재료에 알룰로스가 든 제품 / 다른 감미료가 같이 든 제품도 있어요"),
    XYLITOL(13, "자일리톨", Section.SWEETENER, Row.INCLUDED, true,
            "자일리톨: 원재료에 자일리톨이 든 제품 / 다른 감미료가 같이 든 제품도 있어요"),

    // ── 첨가물 ──
    NO_PRESERVATIVE(14, "무보존료", Section.ADDITIVE, Row.FREE, true,
            "무보존료: 소브산칼륨, 안식향산나트륨, 파라옥시안식향산에틸 같은 보존료가 원재료에 없는 제품 / 식초나 소금처럼 오래 보관하려고 넣는 원재료는 있을 수 있어요"),
    NO_TAR_COLOR(15, "무타르색소", Section.ADDITIVE, Row.FREE, true,
            "무타르색소: 식용색소 적색제40호, 황색제4호처럼 번호가 붙은 색소가 원재료에 없는 제품 / 카라멜색소나 과일·채소에서 얻은 색소는 있을 수 있어요"),
    NO_COLOR_FIXATIVE(16, "무발색제", Section.ADDITIVE, Row.FREE, true,
            "무발색제: 아질산나트륨, 질산칼륨 같은 발색제가 원재료에 없는 제품 / 셀러리 분말처럼 질산염이 원래 든 원재료는 있을 수 있어요"),
    NO_MSG(17, "무MSG", Section.ADDITIVE, Row.FREE, true,
            "무MSG: L-글루탐산나트륨(MSG)이 원재료에 없는 제품 / L-글루탐산, 핵산 조미료, 효모추출물처럼 감칠맛을 내는 원재료는 있을 수 있어요"),

    // ── 기름 ──
    NO_PALM_OIL(18, "무팜유", Section.OIL, Row.FREE, true,
            "무팜유: 팜유, 팜올레인유, 팜핵유처럼 기름야자에서 얻은 기름이 원재료에 없는 제품"),
    NO_SHORTENING(19, "무쇼트닝·마가린", Section.OIL, Row.FREE, true,
            "무쇼트닝·마가린: 쇼트닝, 마가린, 경화유(굳힌 식물성 기름)가 원재료에 없는 제품"),

    // ── 유기농 (원재료 글이 아니라 제품 이름) ──
    ORGANIC(20, "유기농", Section.ORGANIC, Row.INCLUDED, true,
            "유기농: 제품 이름에 「유기농」이나 「오가닉」이 들어간 제품");

    /** 칸 — 선언 순서가 화면 순서. */
    public enum Section {
        PROTEIN("단백질 종류"), SWEETENER("감미료"), ADDITIVE("첨가물"), OIL("기름"), ORGANIC("유기농");

        private final String label;

        Section(String label) { this.label = label; }

        public String label() { return label; }
    }

    /** 줄 — FREE 는 「무○○」(미포함만 보인다), INCLUDED 는 포함만 보인다. 감미료 칸만 두 줄로 나뉘어 보인다. */
    public enum Row {
        FREE("미포함"), INCLUDED("포함");

        private final String label;

        Row(String label) { this.label = label; }

        public String label() { return label; }
    }

    /** 감미료 「미포함」 줄에서 늘 맨 앞에 두는 칩(이 순서). 나머지는 그 중분류에서 그 원료가 든 제품이 많은 순. */
    public static final List<IngredientChip> PINNED_FIRST = List.of(NO_SWEETENER, NO_SUGAR);

    /** DB 비트 자리 (product_ingredient_flags.included · excluded) — 한 번 정하면 바꾸지 않는다. 새 칩은 빈 자리에. */
    private final int bit;
    private final String label;
    private final Section section;
    private final Row row;
    private final boolean enabled;
    private final String rule;

    IngredientChip(int bit, String label, Section section, Row row, boolean enabled, String rule) {
        this.bit = bit;
        this.label = label;
        this.section = section;
        this.row = row;
        this.enabled = enabled;
        this.rule = rule;
    }

    public int bit() { return bit; }
    /** 비트 마스크 값 (1 << bit). */
    public int mask() { return 1 << bit; }
    public String label() { return label; }
    public Section section() { return section; }
    public Row row() { return row; }
    /** 화면 · 필터에 내는가 — 끈 칩은 요청에 와도 400. */
    public boolean enabled() { return enabled; }
    /** 칩을 누르면 보이는 기준 상자 글. */
    public String rule() { return rule; }

    /** 「무○○」 칩인가 — 미포함인 제품만 남긴다. */
    public boolean free() { return row == Row.FREE; }

    /** 단백질 제품 중분류(이름에 「단백질」 · 「프로틴」)에서만 띄우는 칩. */
    public boolean proteinOnly() { return section == Section.PROTEIN; }

    /** 중분류 이름으로 단백질 제품인가 (단백질 파우더 · 프로틴바·간식 · 단백질 음료 2곳). */
    public static boolean proteinCategory(String categoryName) {
        return categoryName != null && (categoryName.contains("단백질") || categoryName.contains("프로틴"));
    }

    public static List<IngredientChip> active() {
        return Arrays.stream(values()).filter(IngredientChip::enabled).toList();
    }

    /** 요청 값 → 칩. 끈 칩 · 없는 값은 400. */
    public static IngredientChip from(String raw) {
        IngredientChip c;
        try {
            c = valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            c = null;
        }
        if (c == null || !c.enabled) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM,
                    "ingredients는 " + String.join("·", active().stream().map(Enum::name).toList()) + " 중에서 고릅니다.");
        }
        return c;
    }
}