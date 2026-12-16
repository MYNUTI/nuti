package com.example.nutriuniv.domain.consent.dto;

import java.util.List;
import com.example.nutriuniv.domain.consent.entity.ConsentItemCode;
import io.swagger.v3.oas.annotations.media.Schema;

/** GET /meta/consent-items — 가입 동의 화면에 그릴 항목 6개(필수 3 · 선택 3)와 지금 약관 · 처리방침 판. */
public record ConsentItemsResponse(@Schema(nullable = true) String termsVersion, @Schema(nullable = true) String privacyVersion, List<Item> items) {

    public record Item(@Schema(implementation = ConsentItemCode.class) String item, String label, boolean required) {}
}
