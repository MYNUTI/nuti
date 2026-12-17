package com.example.nutriuniv.domain.ingredient.calc;

import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import com.example.nutriuniv.domain.ingredient.enums.Verdict;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.example.nutriuniv.domain.ingredient.enums.IngredientChip.*;
import static com.example.nutriuniv.domain.ingredient.enums.Verdict.*;
import static org.junit.jupiter.api.Assertions.*;

class IngredientJudgeTest {

    private static Verdict v(String ingredients, IngredientChip c) {
        return IngredientJudge.judge("제품", ingredients, null).get(c);
    }

    private static boolean complete(String ingredients) {
        return IngredientJudge.judge("제품", ingredients, null).complete();
    }

    // ── 빠짐없이 적힘 ───────────────────────────────────────────────────────────

    @Test
    void 빠짐없이_적힘_기본() {
        assertTrue(complete("정제수, 설탕, 정제소금"));
        assertFalse(complete(""), "원재료 글이 없으면 아니다");
        assertFalse(complete("설탕(국산, 소금"), "못 읽으면 아니다");
        assertFalse(complete("정제수, 효모 외"), "생략");
    }

    @Test
    void 속을_안_밝힌_섞은_원재료와_끝말() {
        assertFalse(complete("정제수, 양조간장"));
        assertTrue(complete("정제수, 양조간장(대두,소맥,정제소금)"), "괄호로 속을 밝혔으면 그 안을 본다");
        assertFalse(complete("토마토소스"));
        assertFalse(complete("휘핑크림"));
        assertFalse(complete("분말스프"));
        assertTrue(complete("면(소맥분)분말스프[백설탕,정제소금]"));
    }

    @Test
    void 통과_목록과_당알코올은_끝말_규칙보다_먼저() {
        assertTrue(complete("석류, 생크림, 유크림"));
        assertTrue(complete("말티톨시럽, 소비톨시럽, 환원물엿, 환원맥아당, 에리스리톨"));
    }

    @Test
    void 드문_이름은_빠짐없이_적히지_않은_것() {
        Map<String, Integer> counts = Map.of("정제수", 1000, "설탕", 900, "스윗폴리케이", 2);
        assertTrue(IngredientJudge.judge("제품", "정제수, 설탕", n -> counts.getOrDefault(n, 0)).complete());
        assertFalse(IngredientJudge.judge("제품", "정제수, 스윗폴리케이", n -> counts.getOrDefault(n, 0)).complete());
        assertTrue(IngredientJudge.judge("제품", "정제수, 석류", n -> counts.getOrDefault(n, 0)).complete(), "통과 목록은 세지 않는다");
    }

    // ── 감미료 ─────────────────────────────────────────────────────────────────

    @Test
    void 무설탕은_이름_끝말로_당알코올은_건너뛴다() {
        assertEquals(EXCLUDED, v("정제수, 소비톨시럽", NO_SUGAR), "명세 「소비톨시럽이 설탕으로 잡힌다」 고침");
        assertEquals(EXCLUDED, v("정제수, 말티톨시럽, 환원물엿", NO_SUGAR));
        assertEquals(EXCLUDED, v("사과당근주스", NO_SUGAR), "이름 중간에 우연히 든 「과당」");
        assertEquals(EXCLUDED, v("유당분해우유", NO_SUGAR));
        assertEquals(EXCLUDED, v("말토덱스트린", NO_SUGAR), "덱스트린은 당류가 아니다");
        for (String s : new String[]{"황설탕", "아가베시럽", "메이플시럽", "설탕분말", "포도당액", "물엿고형분", "사과농축액",
                "농축포도즙", "딸기과즙농축분말", "기타엿", "벌꿀", "고과당"}) {
            assertEquals(INCLUDED, v("정제수, " + s, NO_SUGAR), s);
        }
        assertEquals(INCLUDED, v("양조간장, 설탕", NO_SUGAR), "이름이 보이면 다른 곳이 불분명해도 포함");
        assertEquals(UNKNOWN, v("양조간장, 정제수", NO_SUGAR), "빠짐없이 적히지 않았다");
    }

    @Test
    void 감미료라고만_적으면_개별_감미료는_판단_불가() {
        assertEquals(INCLUDED, v("정제수, 감미료", NO_SWEETENER), "「감미료」라는 말은 무감미료 포함");
        assertEquals(UNKNOWN, v("정제수, 감미료", NO_ASPARTAME));
        assertEquals(UNKNOWN, v("정제수, 감미료(국산)", NO_MALTITOL));
        assertEquals(EXCLUDED, v("정제수, 수크랄로스(감미료)", NO_ASPARTAME), "물질 이름이 있으면 그 물질의 용도 표시");
        assertEquals(EXCLUDED, v("정제수, 감미료(수크랄로스)", NO_ASPARTAME));
        assertEquals(INCLUDED, v("정제수, 효소처리스테비아", STEVIA));
        assertEquals(INCLUDED, v("정제수, 알루로스", ALLULOSE));
        assertEquals(INCLUDED, v("정제수, 말티톨", NO_MALTITOL));
        assertEquals(INCLUDED, v("정제수, 환원물엿", NO_MALTITOL));
    }

    @Test
    void 무감미료는_개별_감미료_칩_이름을_모두_본다() {
        for (IngredientChip c : new IngredientChip[]{NO_ASPARTAME, NO_SACCHARIN, NO_ERYTHRITOL, NO_MALTITOL, STEVIA, ALLULOSE, XYLITOL}) {
            for (String w : IngredientDictionary.CONTAINS.get(c)) {
                assertTrue(IngredientDictionary.CONTAINS.get(NO_SWEETENER).contains(w), c + " 의 " + w + " 가 무감미료에 없다");
                assertEquals(INCLUDED, v("정제수, " + w, NO_SWEETENER), w);
            }
        }
    }

    // ── 첨가물 ─────────────────────────────────────────────────────────────────

    @Test
    void 무MSG는_이름으로_보고_향미증진제만이면_판단_불가() {
        assertEquals(INCLUDED, v("정제수, L-글루탐산나트륨, 향미증진제", NO_MSG), "이름이 보이면 포함");
        assertEquals(INCLUDED, v("정제수, 향미증진제(L-글루탐산나트륨)", NO_MSG));
        assertEquals(EXCLUDED, v("정제수, 향미증진제(5'-이노신산이나트륨)", NO_MSG));
        assertEquals(EXCLUDED, v("정제수, 5'-이노신산이나트륨(향미증진제)", NO_MSG), "성분 뒤 괄호는 용도 표시");
        assertEquals(UNKNOWN, v("정제수, 향미증진제(국산)", NO_MSG));
        assertEquals(UNKNOWN, v("정제수, 간장", NO_MSG), "「간장」만 적힌 제품은 판단 불가");
        assertEquals(EXCLUDED, v("정제수, L-글루탐산, 글루탐산칼륨", NO_MSG), "다른 물질");
    }

    @Test
    void 무타르색소는_번호_색소와_타르색소라는_말() {
        assertEquals(INCLUDED, v("정제수, 식용색소 적색제40호", NO_TAR_COLOR));
        assertEquals(INCLUDED, v("정제수, 황색4호알루미늄레이크", NO_TAR_COLOR));
        assertEquals(UNKNOWN, v("정제수, 착색료", NO_TAR_COLOR));
        assertEquals(EXCLUDED, v("정제수, 카라멜색소", NO_TAR_COLOR));
    }

    @Test
    void 무보존료와_무발색제() {
        assertEquals(INCLUDED, v("정제수, 소브산칼륨", NO_PRESERVATIVE));
        assertEquals(INCLUDED, v("정제수, 파라옥시안식향산에틸", NO_PRESERVATIVE));
        assertEquals(EXCLUDED, v("정제수, 아스코르브산, 나이아신", NO_PRESERVATIVE), "이름이 비슷한 다른 물질");
        assertEquals(INCLUDED, v("돼지고기, 아질산나트륨", NO_COLOR_FIXATIVE));
    }

    // ── 기름 ───────────────────────────────────────────────────────────────────

    @Test
    void 무팜유() {
        assertEquals(INCLUDED, v("소맥분, 팜유(말레이시아산)", NO_PALM_OIL));
        assertEquals(INCLUDED, v("소맥분, 가공유지(팜올레인유)", NO_PALM_OIL));
        assertEquals(UNKNOWN, v("소맥분, 식물성유지", NO_PALM_OIL), "바탕 기름을 밝히지 않았다");
        assertEquals(EXCLUDED, v("소맥분, 가공유지(야자경화유)", NO_PALM_OIL), "괄호 속에 기름 이름");
        assertEquals(EXCLUDED, v("소맥분, 대두경화유", NO_PALM_OIL), "이름 앞에 바탕 기름");
        assertEquals(UNKNOWN, v("소맥분, 풍미유(마늘추출물,대두레시틴)", NO_PALM_OIL), "괄호 속에 기름 이름이 없다");
        assertEquals(UNKNOWN, v("소맥분, 식물성크림", NO_PALM_OIL));
        assertEquals(EXCLUDED, v("소맥분, 식물성크림(야자유)", NO_PALM_OIL));
        assertEquals(UNKNOWN, v("소맥분, 쇼트닝", NO_PALM_OIL));
        assertEquals(EXCLUDED, v("소맥분, 대두유", NO_PALM_OIL));
    }

    @Test
    void 무쇼트닝_마가린() {
        assertEquals(INCLUDED, v("소맥분, 쇼트닝", NO_SHORTENING));
        assertEquals(INCLUDED, v("소맥분, 대두경화유", NO_SHORTENING), "바탕 기름을 밝혀도 포함");
        assertEquals(INCLUDED, v("소맥분, 가공유지(야자경화유)", NO_SHORTENING));
        assertEquals(EXCLUDED, v("소맥분, 에스테르화유(대두유)", NO_SHORTENING), "굳힌 기름이 아니다");
        assertEquals(UNKNOWN, v("소맥분, 식물성유지", NO_SHORTENING));
    }

    // ── 단백질 · 유기농 ──────────────────────────────────────────────────────────

    @Test
    void 단백질_종류() {
        assertEquals(INCLUDED, v("분리유청단백(WPI), 코코아분말", WHEY), "분리유청은 유청에도 걸린다");
        assertEquals(INCLUDED, v("분리유청단백(WPI), 코코아분말", WPI));
        assertEquals(INCLUDED, v("분리대두단백(soy protein isolate)", SOY_PROTEIN));
        assertEquals(EXCLUDED, v("분리대두단백(soy protein isolate)", WPI), "「isolate」만 보지 않는다");
        assertEquals(EXCLUDED, v("땅콩(peanut), 설탕", PEA_PROTEIN), "「pea」만 보지 않는다");
        assertEquals(INCLUDED, v("카제인나트륨, 설탕", MILK_PROTEIN));
        assertEquals(INCLUDED, v("완두콩단백, 설탕", PEA_PROTEIN));
    }

    @Test
    void 유기농은_제품_이름으로_함유는_뺀다() {
        assertEquals(INCLUDED, IngredientJudge.judge("오가닉 현미칩", "", null).get(ORGANIC));
        assertEquals(INCLUDED, IngredientJudge.judge("Organic Oat", null, null).get(ORGANIC));
        assertEquals(EXCLUDED, IngredientJudge.judge("유기농 귀리 함유 그래놀라", "", null).get(ORGANIC));
        assertEquals(EXCLUDED, IngredientJudge.judge("현미칩", "", null).get(ORGANIC));
    }

    @Test
    void 원재료_글이_없으면_포함이_아닌_칩은_모두_판단_불가() {
        IngredientJudge.Result r = IngredientJudge.judge("제품", null, null);
        for (IngredientChip c : IngredientChip.values()) {
            if (c != ORGANIC) assertEquals(UNKNOWN, r.get(c), c.name());
        }
    }
}