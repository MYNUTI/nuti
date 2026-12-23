package com.example.nutriuniv.domain.consent.dto;

import com.example.nutriuniv.domain.body.dto.BodyProfileRequest;

/**
 * PUT /me/consents/{item} 입력 (ACCT_007) — 선택 항목만(BODY_PROFILE · MARKETING).
 * 켤 때: BODY_PROFILE 은 bodyProfile(기기 값)을 함께 보내면 저장한다.
 */
public record ConsentChangeRequest(
        Boolean agreed,
        String documentVersion,     // 동의문 판 (몸 정보)
        BodyProfileRequest bodyProfile
) {}
