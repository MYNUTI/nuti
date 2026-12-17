package com.example.nutriuniv.domain.ranking.dto;

import com.example.nutriuniv.domain.product.dto.ProductCard;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;
import java.util.List;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import com.example.nutriuniv.domain.product.enums.FilterChip;
import com.example.nutriuniv.domain.product.enums.ListSort;
import com.example.nutriuniv.domain.product.enums.Seller;
import io.swagger.v3.oas.annotations.media.Schema;

/** 랭킹 · 필터 응답 묶음 (v3 SRCH_006 · SRCH_007 · SRCH_008). */
public final class RankingDtos {

    private RankingDtos() {}

    /** 칩 = 중분류 또는 합산 칩. open = 분석 완료 300개 이상. */
    public record Chip(String code, String name, boolean aggregate, long total, long analyzed, boolean open) {}

    public record Major(String code, String name, List<Chip> chips) {}

    /** GET /rankings/categories — 대분류 15개(늘 보임)와 순위가 열린 칩. */
    public record CategoriesResponse(
            List<Major> majors,
            @Schema(nullable = true) @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss") LocalDateTime updatedAt) {}

    public record CategoryInfo(String code, String name, String majorCode, String majorName) {}

    /** 「000개 중 000개 점수 있음, 날짜 업데이트」. */
    public record Coverage(long total, long analyzed,
                           @Schema(nullable = true) @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss") LocalDateTime updatedAt) {}

    public record Item(int rank, ProductCard product) {}

    /**
     * GET /rankings — 칩 하나의 순위. sortVersion: 이 목록을 정한 정렬 규칙 판.
     * snapshotId: 이 목록을 정한 새벽 계산 판(없으면 null) — 다음 페이지를 받을 때 sortVersion 과 함께 그대로 다시 보낸다.
     */
    public record RankingResponse(
            CategoryInfo category,
            @Schema(implementation = GoalType.class) String goal,
            int kcalBand,
            @Schema(implementation = ListSort.class) String sort,
            String sortLabel,
            Coverage coverage,
            long total,
            int page,
            int size,
            boolean hasNext,
            List<Item> items,
            int sortVersion,
            @Schema(nullable = true) Long snapshotId) {}

    public record Group(CategoryInfo category, Coverage coverage, List<Item> items) {}

    /** GET /rankings/overview — 대분류 전체: 열린 칩마다 필터에 맞는 상위 3개(0개인 칩은 뺀다). */
    public record OverviewResponse(String majorCode, String majorName, @Schema(implementation = GoalType.class) String goal, int kcalBand, List<Group> groups) {}

    /** 랭킹 첫 화면 한 줄 — 그 중분류의 1위 제품(「샐러드 1위」). */
    public record Leader(CategoryInfo category, ProductCard product) {}

    /** 대분류 한 묶음 — 순위가 열린 중분류 앞 3개(탭 순서)의 1위. */
    public record LeaderGroup(String majorCode, String majorName, List<Leader> items) {}

    /** GET /rankings/leaders — 랭킹 첫 화면(종류를 고르지 않았을 때): 대분류 15 순서로 묶음, 1위가 하나도 없는 묶음은 뺀다. */
    public record LeadersResponse(
            @Schema(implementation = GoalType.class) String goal,
            int kcalBand,
            @Schema(nullable = true) @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss") LocalDateTime updatedAt,
            List<LeaderGroup> groups) {}

    public record NutrientChip(@Schema(implementation = FilterChip.class) String code, String label, String rule, long count, boolean hidden) {}

    public record BrandItem(String name, long count) {}

    public record Brands(List<BrandItem> top, long totalBrands) {}

    public record SellerCount(@Schema(implementation = Seller.class) String code, String label, long count, boolean available) {}

    /** 원재료 칩 하나 — rule 은 칩을 누르면 그 줄 아래 회색 상자에 보이는 기준 글. */
    public record IngredientChipItem(@Schema(implementation = IngredientChip.class) String code, String label, String rule) {}

    /** 원재료 칸 안의 한 줄 — 감미료 칸만 「미포함」(FREE) · 「포함」(INCLUDED) 두 줄이고 줄 이름을 보인다. 다른 칸은 한 줄. */
    public record IngredientRow(@Schema(allowableValues = {"FREE", "INCLUDED"}) String row, String label, List<IngredientChipItem> chips) {}

    /** 원재료 칸 — 단백질 종류 · 감미료 · 첨가물 · 기름 · 유기농 순. 띄울 칩이 없는 칸은 없다. */
    public record IngredientSection(@Schema(allowableValues = {"PROTEIN", "SWEETENER", "ADDITIVE", "OIL", "ORGANIC"}) String code,
                                    String label, List<IngredientRow> rows) {}

    /**
     * GET /rankings/filters — 필터 시트: 지금 조합의 제품 수, 영양성분 칩(숨김 여부), 많이 만드는 브랜드 8, 판매처,
     * 원재료 칸(그 범위에 띄울 칩만 화면 순서로 — 빈 배열이면 원재료 탭을 숨긴다).
     */
    public record FilterSheetResponse(long count, List<NutrientChip> nutrients, Brands brands, List<SellerCount> sellers,
                                      List<IngredientSection> ingredients) {}

    /** GET /rankings/brands — 브랜드 더 보기(「제조 ○○」 포함, 가나다순). */
    public record BrandListResponse(long total, List<BrandItem> items) {}

    public record AdminChip(String code, String name, String majorCode, boolean aggregate,
                            long total, long analyzed, boolean open, @Schema(nullable = true) String reason) {}
}