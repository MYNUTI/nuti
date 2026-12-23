package com.example.nutriuniv.domain.consent.entity;

import com.example.nutriuniv.common.exception.CustomException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConsentItemCodeTest {

    @Test
    void 지금_받는_항목은_필수_3_선택_2() {
        assertEquals(List.of(ConsentItemCode.AGE_14, ConsentItemCode.TERMS, ConsentItemCode.PRIVACY,
                ConsentItemCode.BODY_PROFILE, ConsentItemCode.MARKETING), ConsentItemCode.active());
    }

    @Test
    void 목표_저장_동의는_12_18_에_빠져_요청으로는_받지_않는다() {
        assertTrue(ConsentItemCode.GOAL_ACCOUNT.retired());
        assertThrows(CustomException.class, () -> ConsentItemCode.from("GOAL_ACCOUNT"));
        assertEquals(ConsentItemCode.GOAL_ACCOUNT, ConsentItemCode.parseOrNull("goal_account"), "지난 기록은 읽을 수 있다");
        assertEquals(ConsentItemCode.MARKETING, ConsentItemCode.from(" marketing "));
        assertNull(ConsentItemCode.parseOrNull("NOPE"));
    }
}
