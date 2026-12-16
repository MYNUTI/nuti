package com.example.nutriuniv.domain.product.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import com.example.nutriuniv.domain.grade.entity.Grade;
import io.swagger.v3.oas.annotations.media.Schema;

@Getter
@Builder
public class ProductListResponse {

    // 목록 조회 응답 (items 안에 들어가는 것)
    private Long id;
    private String name;
    @Schema(nullable = true) private String imageUrl;
    @Schema(nullable = true) private BigDecimal nutritionScore;
    @Schema(nullable = true, implementation = Grade.class) private String grade;           // A~E 등급 (PNS 미계산 상품이면 null)
    @Schema(nullable = true) private Integer price;          // 쿠팡 LINKED 상품만 값 존재, 나머지 null
    private boolean isFavorited;
    @Schema(nullable = true) private BrandInfo brand;
    @Schema(nullable = true) private CategoryInfo category;

    @Getter
    @Builder
    public static class BrandInfo {
        private Long id;
        private String name;
    }

    @Getter
    @Builder
    public static class CategoryInfo {
        private Long id;
        private String name;
    }
}