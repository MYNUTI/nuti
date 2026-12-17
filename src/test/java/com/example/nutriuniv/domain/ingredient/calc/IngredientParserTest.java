package com.example.nutriuniv.domain.ingredient.calc;

import com.example.nutriuniv.domain.ingredient.calc.IngredientParser.Item;
import com.example.nutriuniv.domain.ingredient.calc.IngredientParser.Parsed;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class IngredientParserTest {

    private static List<String> names(List<Item> items) {
        return items.stream().map(Item::name).toList();
    }

    private static List<String> leaves(String raw) {
        return names(IngredientParser.parse(raw).leaves());
    }

    @Test
    void 괄호가_닫힌_뒤_쉼표_없이_이어지는_글은_다음_원재료() {
        Parsed p = IngredientParser.parse("면(소맥분)분말스프[백설탕,정제소금]");
        assertTrue(p.readable());
        assertEquals(List.of("면", "분말스프"), names(p.items()));
        assertEquals(List.of("소맥분"), names(p.items().get(0).children()));
        assertEquals(List.of("백설탕", "정제소금"), names(p.items().get(1).children()));
    }

    @Test
    void 콜론_슬래시_세미콜론으로_붙은_원산지는_떼고_함량도_뗀다() {
        assertEquals(List.of("밀", "wpi"), leaves("밀:미국산, WPI 96%/미국산"));
        assertEquals(List.of("설탕", "우유"), leaves("설탕10%, 우유(국산)98.5%"));
    }

    @Test
    void 괄호_속이_원산지_함량뿐이면_괄호가_없는_것() {
        Parsed p = IngredientParser.parse("쌀(국산), 현미(국내산,30%), 대두(미국산,캐나다산)");
        assertEquals(List.of("쌀", "현미", "대두"), names(p.items()));
        assertTrue(p.items().stream().allMatch(Item::leaf));
    }

    @Test
    void 이름이_붙은_함량은_원재료로_본다() {
        Parsed p = IngredientParser.parse("혼합당(설탕10%,포도당)");
        assertEquals(List.of("설탕", "포도당"), names(p.items().get(0).children()));
    }

    @Test
    void 산_이름은_원산지로_보지_않는다() {
        assertEquals(List.of("구연산", "젖산"), leaves("산도조절제(구연산,젖산)"));
        assertEquals(List.of("대구"), leaves("대구(국산)"));
    }

    @Test
    void 물질_뒤_괄호의_용도명은_용도_표시라_넘어간다() {
        Parsed p = IngredientParser.parse("수크랄로스(감미료), 감미료(아세설팜칼륨)");
        assertTrue(p.items().get(0).leaf(), "「수크랄로스(감미료)」의 괄호는 용도 표시");
        assertEquals(List.of("아세설팜칼륨"), names(p.items().get(1).children()), "「감미료(…)」는 속을 밝힌 것");
    }

    @Test
    void 용도명_뒤_괄호가_원산지뿐이면_용도명만_남는다() {
        Parsed p = IngredientParser.parse("향미증진제(국산)");
        assertEquals(List.of("향미증진제"), names(p.items()));
        assertTrue(p.items().get(0).leaf());
    }

    @Test
    void 끝에_붙은_영문_숫자_제품_코드는_뗀다() {
        assertEquals(List.of("멀티비타민미네랄믹스"), leaves("멀티비타민미네랄믹스SN"));
        assertEquals(List.of("wpi"), leaves("WPI"), "한글이 없는 이름은 그대로");
        assertEquals(List.of("식용색소적색제40호"), leaves("식용색소 적색제40호"), "끝이 한글이면 그대로");
    }

    @Test
    void 생략은_띄어쓰기를_빼기_전에_표시한다() {
        assertTrue(leaves("정제수, 효모 외").get(1).indexOf(IngredientParser.OMIT) >= 0);
        assertTrue(leaves("향신료(후추 외 3종)").get(0).indexOf(IngredientParser.OMIT) >= 0);
        assertEquals(List.of("참외"), leaves("참외"), "「참외」는 생략이 아니다");
    }

    @Test
    void 괄호가_맞지_않으면_못_읽은_것이고_칩용_이름은_평평하게() {
        Parsed p = IngredientParser.parse("설탕(국산, 소금");
        assertFalse(p.readable());
        assertTrue(names(p.items()).containsAll(List.of("설탕", "소금")));
        assertTrue(IngredientParser.leafNames("설탕(국산, 소금").isEmpty(), "못 읽은 글은 이름 세기에서 뺀다");
    }

    @Test
    void 정규화는_NFKC_소문자_띄어쓰기_없음() {
        assertEquals("l-글루탐산나트륨(msg)", IngredientParser.normalize("Ｌ-글루탐산 나트륨（MSG）"));
        assertTrue(IngredientParser.parse("  ").blank());
        assertTrue(IngredientParser.parse(null).blank());
    }

    @Test
    void 이름_목록은_중복_없이() {
        assertEquals(Set.of("설탕", "소금"), IngredientParser.leafNames("설탕, 소금, 설탕(국산)"));
    }
}