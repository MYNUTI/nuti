package com.example.nutriuniv.domain.coupang.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CoupangProductData {
    private Long productId;
    private String productName;
    private String productImage;
    private Integer productPrice;
    private Boolean isRocket;
    private Boolean isFreeShipping;
    private String productUrl;   // 파트너스 트래킹 포함 → affiliateUrl로 사용
    private String categoryName; // 쿠팡 큰 분류(식품 · 로켓프레시 · 헬스/건강식품 …) — 자동 연결 조건에 쓴다
}
