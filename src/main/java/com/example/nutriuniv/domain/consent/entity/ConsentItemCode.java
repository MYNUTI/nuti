package com.example.nutriuniv.domain.consent.entity;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;

import java.util.Arrays;
import java.util.List;

/**
 * 가입 동의 항목 (v3 ACCT_004) — 필수 3 · 선택 2. 「데이터 2차 활용 · 제공」은 11-05 에, 「목표 계정 저장」은 12-18 에 빠졌다.
 * 선택 항목만 나중에 켜고 끌 수 있다(ACCT_007). 철회하면 그 동의로 저장한 데이터를 바로 지운다.
 * <p>빠진 항목(retired)도 지난 동의 기록을 읽으려고 상수는 남긴다 — 목록 · 가입 기록 · 켜고 끄기에는 쓰지 않는다(ONB_009).
 */
public enum ConsentItemCode {
    AGE_14("만 14세 이상", true),
    TERMS("이용약관", true),
    PRIVACY("개인정보 수집·이용", true),
    GOAL_ACCOUNT("목표 계정 저장", false, true),  // 12-18 없앰 — 목표는 동의 없이 계정에 저장(고른 목표는 필수 PRIVACY 에 들어감 · ONB_009)
    BODY_PROFILE("몸 정보 수집·이용", false),     // 민감정보 — 동의해야 몸 정보 · 칼로리 구간을 계정에 저장
    MARKETING("광고성 정보 수신", false);

    private final String label;
    private final boolean required;
    private final boolean retired;

    ConsentItemCode(String label, boolean required) {
        this(label, required, false);
    }

    ConsentItemCode(String label, boolean required, boolean retired) {
        this.label = label;
        this.required = required;
        this.retired = retired;
    }

    /** 지금 받는 항목(빠진 항목 제외) — 동의 목록 · 가입 기록 순서. */
    public static List<ConsentItemCode> active() {
        return Arrays.stream(values()).filter(c -> !c.retired).toList();
    }

    public String label() {
        return label;
    }

    public boolean required() {
        return required;
    }

    public boolean retired() {
        return retired;
    }

    /** 요청의 항목 코드 — 빠진 항목(GOAL_ACCOUNT)은 없는 항목처럼 400. */
    public static ConsentItemCode from(String raw) {
        ConsentItemCode c = parseOrNull(raw);
        if (c == null || c.retired) {
            throw new CustomException(ErrorCode.BAD_REQUEST,
                    "동의 항목은 AGE_14 · TERMS · PRIVACY · BODY_PROFILE · MARKETING 중 하나여야 합니다.");
        }
        return c;
    }

    /** 대소문자 무시 · 모르는 코드는 null. 빠진 항목도 그대로 돌려준다(호출부가 거른다). */
    public static ConsentItemCode parseOrNull(String raw) {
        if (raw != null) {
            for (ConsentItemCode c : values()) {
                if (c.name().equalsIgnoreCase(raw.trim())) return c;
            }
        }
        return null;
    }
}
