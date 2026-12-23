package com.example.nutriuniv.domain.coupang.service;

import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Candidate;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Choice;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Judgement;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Keywords;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Search;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Subject;
import com.example.nutriuniv.domain.coupang.service.CoupangMatchRules.Verdict;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 쿠팡 자동 연결 규칙 (12-23) — 검색어 · 후보 판정 · 자동 연결 조건. 브랜드 이름은 지어낸 것(낱말 파일의 브랜드와 겹치지 않게). */
class CoupangMatchRulesTest {

    private static final Subject STEAK = new Subject("닭가슴살 스테이크", "가나다", null);

    private static Candidate food(String name) {
        return new Candidate(name, "식품");
    }

    private static Choice<Candidate> decide(Subject s, Candidate... items) {
        return CoupangMatchRules.decide(s, List.of(new Search<>("kw", Arrays.asList(items))), c -> c);
    }

    private static char label(Subject s, String coupangName) {
        return CoupangMatchRules.judge(s, coupangName).label();
    }

    // ── 검색어 ────────────────────────────────────────────────────────────────

    @Test
    void 검색어는_브랜드_더하기_이름부터() {
        Keywords k = CoupangMatchRules.keywords(new Subject("그릭요거트 플레인", "가나다", "(주)가나다식품"));
        assertEquals("가나다 그릭요거트 플레인", k.main().get(0));
        assertEquals("그릭요거트 플레인", k.main().get(1));
    }

    @Test
    void 브랜드가_이름에_있으면_이름_그대로_한_번만() {
        Keywords k = CoupangMatchRules.keywords(new Subject("가나다 그릭요거트", "가나다", null));
        assertEquals(List.of("가나다 그릭요거트"), k.main());
        assertNull(k.fallback());
    }

    @Test
    void 브랜드가_없으면_이름과_괄호_뺀_이름() {
        Keywords k = CoupangMatchRules.keywords(new Subject("닭가슴살 스테이크 (오리지널)", null, null));
        assertEquals(List.of("닭가슴살 스테이크 오리지널", "닭가슴살 스테이크"), k.main());
    }

    @Test
    void 못_찾으면_짧은_제조사_이름으로_한_번_더() {
        Keywords k = CoupangMatchRules.keywords(new Subject("그릭요거트", null, "라마바식품(주)"));
        assertEquals("라마바식품 그릭요거트", k.fallback());
    }

    @Test
    void 검색어는_50자_안의_띄어쓰기에서_자른다() {
        String longName = "가나다 " + "닭가슴살 스테이크 ".repeat(6);
        String cut = CoupangMatchRules.cut(longName);
        assertTrue(cut.length() <= 50, cut);
        assertTrue(longName.startsWith(cut + " "), cut);
        assertEquals("가".repeat(50), CoupangMatchRules.cut("가".repeat(60)));   // 띄어쓰기가 없으면 50자에서
    }

    // ── 후보 하나 판정 ─────────────────────────────────────────────────────────

    @Test
    void 띄어쓰기가_달라도_같은_제품() {
        assertEquals('B', label(new Subject("그릭요거트 플레인", "가나다", null), "가나다 그릭 요거트 플레인, 450g, 1개"));
    }

    @Test
    void 우리_이름의_낱말이_빠지면_다른_제품_맛_이름() {
        // 「소스 통 닭가슴살 매콤악마 ↔ 파불로」 — 서버 옛 규칙(낱말 4개 중 3개)으로는 60점이라 통과했다
        Subject ours = new Subject("소스 통 닭가슴살 매콤악마", "가나다", null);
        Judgement j = CoupangMatchRules.judge(ours, "가나다 소스 통 닭가슴살 파불로 100g");
        assertEquals('D', j.label());
        assertTrue(j.reason().contains("매콤악마"), j.reason());
    }

    @Test
    void 쿠팡에만_재료_낱말이_있으면_다른_제품() {
        assertEquals('C', label(new Subject("가나다 초코바", null, null), "가나다 초코바 아몬드"));
    }

    @Test
    void 쿠팡에만_판_낱말이_있으면_다른_제품() {
        assertEquals('C', label(new Subject("가나다 콜라", null, null), "가나다 콜라 제로"));
    }

    @Test
    void 오리지널은_기본_판이라_같은_제품() {
        assertEquals('B', label(new Subject("가나다 콜라", null, null), "가나다 콜라 오리지날"));
    }

    @Test
    void 묶음_세트는_다른_제품() {
        assertEquals('D', label(new Subject("가나다 콜라", null, null), "가나다 콜라 + 사이다 세트"));
    }

    @Test
    void 남은_글자가_식품_유형_낱말뿐이면_같은_제품() {
        Judgement j = CoupangMatchRules.judge(new Subject("가나 그래놀라 블루베리", null, null), "가나 그래놀라 시리얼 블루베리");
        assertEquals('B', j.label());
        assertTrue(j.reason().contains("TYPE_WORD"), j.reason());
    }

    @Test
    void 제품_종류를_바꾸는_낱말이_남으면_살리지_않는다() {
        assertEquals('E', label(new Subject("소불고기", "가나다", null), "가나다 소불고기양념"));
        assertEquals('E', label(new Subject("가나다 우동", null, null), "가나다 튀김우동"));
    }

    @Test
    void 쉼표_뒤_옵션에만_판_낱말이_있어도_다른_제품() {
        assertEquals('C', label(new Subject("가나다 콜라", null, null), "가나다 콜라, 제로, 250ml, 1개"));
        assertEquals('B', label(new Subject("가나다 콜라 제로", null, null), "가나다 콜라, 제로, 250ml, 1개"));
        assertEquals('C', label(new Subject("가나다 우유", null, null), "가나다 우유, 저지방, 200ml"));
        assertEquals('C', label(new Subject("가나다 우유", null, null), "가나다 우유, 200ml, 딸기맛"));
        assertEquals('B', label(new Subject("가나다 딸기맛 우유", "가나다", null), "[딸기맛] 가나다 딸기맛 우유, 딸기맛, 200ml"));
        assertEquals('B', label(new Subject("가나다 딸기맛 우유", "가나다", null), "[딸기맛] 가나다 우유, 딸기맛, 200ml"));
    }

    @Test
    void 앞_대괄호에만_판_낱말이_있어도_다른_제품() {
        assertEquals('C', label(new Subject("가나다 콜라", null, null), "[제로] 가나다 콜라, 250ml"));
        assertEquals('B', label(new Subject("가나다 콜라", null, null), "[가나다] 가나다 콜라, 250ml"));
    }

    @Test
    void 모르는_글자가_남으면_판정_보류() {
        assertEquals('E', label(new Subject("가나다 콜라", null, null), "가나다 콜라 쿨블라스트"));
    }

    @Test
    void 같은_1개_용량이면_A_다르면_B() {
        Subject ours = new Subject("닭가슴살 스테이크 100g", "가나다", null);
        assertEquals('A', label(ours, "가나다 닭가슴살 스테이크, 100g, 10개"));
        assertEquals('B', label(ours, "가나다 닭가슴살 스테이크, 200g, 1개"));
    }

    // ── 고르기 · 자동 연결 조건 ─────────────────────────────────────────────────

    @Test
    void 브랜드가_쿠팡_이름에_있고_용량을_모르면_다른_용량으로_연결() {
        Choice<Candidate> c = decide(STEAK, food("가나다 닭가슴살 스테이크 100g"));
        assertEquals(Verdict.OTHER, c.verdict());
    }

    @Test
    void 한_개_용량과_개수가_같으면_같은_용량으로_연결() {
        Subject ours = new Subject("닭가슴살 스테이크 100g 1개", "가나다", null);
        Choice<Candidate> c = decide(ours, food("가나다 닭가슴살 스테이크, 200g, 1개"), food("가나다 닭가슴살 스테이크, 100g, 1개"));
        assertEquals(Verdict.SAME, c.verdict());
        assertEquals("가나다 닭가슴살 스테이크, 100g, 1개", c.item().name());   // 같은 용량 후보가 뒤에 있어도 먼저
    }

    @Test
    void 같은_1개_용량이라도_개수가_다르면_다른_용량() {
        Subject ours = new Subject("닭가슴살 스테이크 100g 1개", "가나다", null);
        assertEquals(Verdict.OTHER, decide(ours, food("가나다 닭가슴살 스테이크, 100g, 10개")).verdict());
    }

    @Test
    void 쿠팡_분류가_식품이_아니거나_비면_확인_대기() {
        Choice<Candidate> book = decide(STEAK, new Candidate("가나다 닭가슴살 스테이크", "도서/음반/DVD"));
        assertEquals(Verdict.REVIEW, book.verdict());
        assertTrue(book.reason().contains("분류:도서/음반/DVD"), book.reason());
        assertEquals(Verdict.REVIEW, decide(STEAK, new Candidate("가나다 닭가슴살 스테이크", null)).verdict());
    }

    @Test
    void 쿠팡_이름에_우리_브랜드가_없으면_확인_대기() {
        Choice<Candidate> c = decide(STEAK, food("닭가슴살 스테이크 100g"));
        assertEquals(Verdict.REVIEW, c.verdict());
        assertTrue(c.reason().contains("브랜드"), c.reason());
    }

    @Test
    void 우리_이름에_적힌_브랜드가_쿠팡_이름에서_빠지면_확인_대기() {
        Subject ours = new Subject("라라 닭가슴살 스테이크", "라라", "가나다식품");
        Choice<Candidate> c = decide(ours, food("가나다식품 닭가슴살 스테이크"));
        assertEquals(Verdict.REVIEW, c.verdict());
        assertTrue(c.reason().contains("우리 이름의 브랜드"), c.reason());
    }

    @Test
    void 우리_이름에_브랜드와_제조사가_다_있으면_브랜드가_쿠팡_이름에_있어야_한다() {
        Subject ours = new Subject("라라 가나다식품 닭가슴살", "라라", "가나다식품");
        assertEquals(Verdict.REVIEW, decide(ours, food("가나다식품 닭가슴살")).verdict());
        assertEquals(Verdict.OTHER, decide(ours, food("라라 가나다식품 닭가슴살")).verdict());
    }

    @Test
    void 쿠팡_이름이_우리_이름_더하기_소스면_확인_대기() {
        Subject pasta = new Subject("가나 파스타", "가나", null);
        Choice<Candidate> c = decide(pasta, food("가나 파스타 소스"));
        assertEquals(Verdict.REVIEW, c.verdict());
        assertTrue(c.reason().contains("소스"), c.reason());
        assertEquals(Verdict.REVIEW, decide(pasta, food("가나 파스타소스")).verdict());
        assertEquals(Verdict.REVIEW, decide(new Subject("가나 파스타 (냉동)", "가나", null), food("가나 파스타 소스 (냉동)")).verdict());
        assertEquals(Verdict.OTHER, decide(new Subject("가나 파스타 소스", "가나", null), food("가나 파스타 소스")).verdict());
        assertEquals(Verdict.OTHER, decide(new Subject("가나 닭가슴살 갈비맛", "가나", null), food("가나 소스 닭가슴살 갈비맛")).verdict());
    }

    @Test
    void 쿠팡_이름_뒤에_설명이_붙으면_확인_대기() {
        Choice<Candidate> c = decide(STEAK, food("가나다 닭가슴살 스테이크 헬스 다이어트 식단"));
        assertEquals(Verdict.REVIEW, c.verdict());
        assertTrue(c.reason().contains("SUFFIX_DESCRIPTOR"), c.reason());
    }

    @Test
    void 같은_상품이_없으면_NONE() {
        assertEquals(Verdict.NONE, decide(STEAK, food("가나다 닭가슴살 소시지"), food("가나다 닭가슴살 스테이크 + 볶음밥 세트")).verdict());
        assertEquals(Verdict.NONE, CoupangMatchRules.decide(STEAK, List.<Search<Candidate>>of(), c -> c).verdict());
    }

    @Test
    void 검색어_순서대로_보고_고른_후보의_검색어를_돌려준다() {
        Choice<Candidate> c = CoupangMatchRules.decide(STEAK, List.of(
                new Search<>("가나다 닭가슴살 스테이크", List.of(food("가나다 닭가슴살 소시지"))),
                new Search<>("닭가슴살 스테이크", List.of(food("가나다 닭가슴살 스테이크")))), x -> x);
        assertEquals(Verdict.OTHER, c.verdict());
        assertEquals("닭가슴살 스테이크", c.keyword());
    }
}
