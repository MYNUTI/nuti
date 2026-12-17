package com.example.nutriuniv.domain.ranking.controller;

import com.example.nutriuniv.common.response.CommonResponse;
import com.example.nutriuniv.common.security.Actor;
import com.example.nutriuniv.domain.product.enums.ListSort;
import com.example.nutriuniv.domain.ranking.dto.RankingDtos.BrandListResponse;
import com.example.nutriuniv.domain.ranking.dto.RankingDtos.CategoriesResponse;
import com.example.nutriuniv.domain.ranking.dto.RankingDtos.FilterSheetResponse;
import com.example.nutriuniv.domain.ranking.dto.RankingDtos.LeadersResponse;
import com.example.nutriuniv.domain.ranking.dto.RankingDtos.OverviewResponse;
import com.example.nutriuniv.domain.ranking.dto.RankingDtos.RankingResponse;
import com.example.nutriuniv.domain.ranking.service.RankingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Ranking", description = "랭킹 · 필터 (v3 SRCH_007 · SRCH_008) — 조회할 때 계산, 광고·제휴는 순서에 넣지 않음")
@RestController
@RequiredArgsConstructor
public class RankingController {

    private static final String FILTER_DOC = " 필터: brands(브랜드 줄 이름, 「제조 ○○」 포함) · nutrients(LOW_SUGAR·ZERO_SUGAR·LOW_CALORIE·ZERO_CALORIE·HIGH_PROTEIN·LOW_FAT) · "
            + "sellers(COUPANG·CU·GS25·SEVEN_ELEVEN·EMART24·OLIVE_YOUNG·KURLY — 지금 자료가 있는 곳은 COUPANG · OLIVE_YOUNG · KURLY) · "
            + "ingredients(원재료 칩 코드 — 필터 시트 ingredients 에 온 것만). 탭끼리 AND, 탭 안 OR. 여러 값은 이름을 되풀이해 보냅니다(brands=A&brands=B).";
    private static final String INGREDIENTS_DOC = "원재료 칩 코드 — 「무○○」(NO_…)끼리는 고른 원료가 하나도 없는 제품(AND), "
            + "감미료 「포함」 줄(STEVIA·ALLULOSE·XYLITOL) 안 · 단백질 종류(WHEY·WPI·SOY_PROTEIN·MILK_PROTEIN·PEA_PROTEIN) 안은 OR, 줄 · 칸끼리 AND. "
            + "대분류 전체 · 첫 화면에서는 고른 칩마다 그 칩이 뜨는 중분류의 제품에서만 찾습니다. NO_SWEETENER 와 「포함」 줄 칩을 같이 보내면 늘 0개(화면이 막습니다).";
    private static final String BRANDS_DOC = "브랜드 줄 이름 — 여러 개면 brands=A&brands=B 로 나눠 보냅니다. 쉼표로 나누지 않으므로 「○○ CO.,LTD.」처럼 쉼표가 든 이름도 한 번만 보내면 됩니다.";

    /** 같은 이름으로 온 값을 그대로 (Spring 은 값이 하나면 쉼표에서 나눠 List 로 바꾼다 — 브랜드 이름에는 쉼표가 들어 있다). */
    private static List<String> unsplit(HttpServletRequest http, String name) {
        String[] values = http.getParameterValues(name);
        return values == null ? null : List.of(values);
    }

    private final RankingService rankingService;

    @Operation(summary = "랭킹 분류 (대분류 15 + 열린 칩)",
            description = "대분류 15개는 늘 줍니다. chips 는 분석 완료 300개 이상으로 순위가 열린 중분류·합산 칩만, 탭 순서대로. updatedAt 은 마지막 제품 적재 시각.")
    @GetMapping("/rankings/categories")
    public ResponseEntity<CommonResponse<CategoriesResponse>> categories() {
        return ResponseEntity.ok(CommonResponse.success(rankingService.categories()));
    }

    @Operation(summary = "칩 순위 (SRCH_007)",
            description = "분석 완료 · 생산 중 제품의 순위. 정렬은 sort 파라미터 설명을 보세요. " +
                    "rank: SCORE 면 같은 점수는 같은 순위(1, 1, 3), 다른 정렬은 1부터 차례 번호. " +
                    "coverage = 「000개 중 000개 점수 있음」. 열리지 않은 칩 404 RANKING_NOT_OPEN. goal 은 저장하지 않습니다. " +
                    "추천순 첫 12칸은 한 브랜드가 3칸을 넘지 않게 나눕니다. " +
                    "다음 페이지는 첫 페이지 응답의 snapshotId · sortVersion 을 snapshot · sortVersion 으로 다시 보내세요." + FILTER_DOC)
    @GetMapping("/rankings")
    public ResponseEntity<CommonResponse<RankingResponse>> ranking(
            Actor actor,
            @Parameter(description = "칩 코드 (중분류 4자리 · 합산 칩)") @RequestParam(required = false) String category,
            @Parameter(description = "WEIGHT_LOSS | MUSCLE_GAIN") @RequestParam(required = false) String goal,
            @Parameter(description = ListSort.API_DOC) @RequestParam(required = false) String sort,
            @Parameter(description = BRANDS_DOC) @RequestParam(required = false) List<String> brands,
            @RequestParam(required = false) List<String> nutrients,
            @RequestParam(required = false) List<String> sellers,
            @Parameter(description = INGREDIENTS_DOC) @RequestParam(required = false) List<String> ingredients,
            HttpServletRequest http,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = ListSort.SNAPSHOT_DOC) @RequestParam(required = false) Long snapshot,
            @Parameter(description = ListSort.SORT_VERSION_DOC) @RequestParam(required = false) Integer sortVersion) {
        return ResponseEntity.ok(CommonResponse.success(rankingService.ranking(category, goal, sort,
                RankingService.filters(unsplit(http, "brands"), nutrients, sellers, ingredients), page, size, snapshot, sortVersion, actor)));
    }

    @Operation(summary = "랭킹 첫 화면 (종류를 고르지 않았을 때)",
            description = "대분류 15 순서로, 대분류마다 순위가 열린 중분류 가운데 앞 3개(탭 순서 = 보이는 제품 많은 순)의 1위 제품을 한 번에 줍니다. " +
                    "합산 칩은 넣지 않고, 서로 다른 중분류끼리 순위를 매기지 않습니다. 필터가 켜져 있으면 필터에 맞는 제품이 있는 중분류만 셉니다. " +
                    "1위가 하나도 없는 대분류 묶음은 빼고, 모두 없으면 groups 빈 배열(「아직 순위가 열린 종류가 없어요」). updatedAt 은 마지막 제품 적재 시각. goal 은 저장하지 않습니다." + FILTER_DOC)
    @GetMapping("/rankings/leaders")
    public ResponseEntity<CommonResponse<LeadersResponse>> leaders(
            Actor actor,
            @Parameter(description = "WEIGHT_LOSS | MUSCLE_GAIN") @RequestParam(required = false) String goal,
            @Parameter(description = BRANDS_DOC) @RequestParam(required = false) List<String> brands,
            @RequestParam(required = false) List<String> nutrients,
            @RequestParam(required = false) List<String> sellers,
            @Parameter(description = INGREDIENTS_DOC) @RequestParam(required = false) List<String> ingredients,
            HttpServletRequest http) {
        return ResponseEntity.ok(CommonResponse.success(rankingService.leaders(goal,
                RankingService.filters(unsplit(http, "brands"), nutrients, sellers, ingredients), actor)));
    }

    @Operation(summary = "대분류 전체 순위",
            description = "열린 칩마다 필터에 맞는 상위 3개(점수 높은 순, 정렬 없음). 0개인 칩은 빼고, 열린 칩이 없으면 groups 빈 배열." + FILTER_DOC)
    @GetMapping("/rankings/overview")
    public ResponseEntity<CommonResponse<OverviewResponse>> overview(
            Actor actor,
            @Parameter(description = "대분류 코드 2자리") @RequestParam String major,
            @RequestParam(required = false) String goal,
            @Parameter(description = BRANDS_DOC) @RequestParam(required = false) List<String> brands,
            @RequestParam(required = false) List<String> nutrients,
            @RequestParam(required = false) List<String> sellers,
            @Parameter(description = INGREDIENTS_DOC) @RequestParam(required = false) List<String> ingredients,
            HttpServletRequest http) {
        return ResponseEntity.ok(CommonResponse.success(rankingService.overview(major, goal,
                RankingService.filters(unsplit(http, "brands"), nutrients, sellers, ingredients), actor)));
    }

    @Operation(summary = "필터 시트 (SRCH_008)",
            description = "count = 지금 필터 조합의 제품 수(「000개 제품 보기」). nutrients 6칩은 그 분류에서 85% 초과 또는 10개 미만이면 hidden. " +
                    "brands.top = 많이 만드는 확인된 브랜드 8곳(2025 생산량 자료가 없어 지금은 제품 수 순), totalBrands = 「브랜드 더 보기 (n곳)」. " +
                    "category 는 칩 또는 대분류 코드 — 없으면(첫 화면) 순위에 보이는 제품 전체에서 셉니다. " +
                    "ingredients = 그 범위에 띄울 원재료 칸 → 줄 → 칩(화면 순서). 빈 배열이면 원재료 탭과 2-2 칩 「원재료」를 숨깁니다. " +
                    "칩이 뜨는 조건(포함 · 미포함 수 등)은 제품 적재 뒤 원재료 판정 배치가 정합니다." + FILTER_DOC)
    @GetMapping("/rankings/filters")
    public ResponseEntity<CommonResponse<FilterSheetResponse>> filters(
            @RequestParam(required = false) String category,
            @Parameter(description = BRANDS_DOC) @RequestParam(required = false) List<String> brands,
            @RequestParam(required = false) List<String> nutrients,
            @RequestParam(required = false) List<String> sellers,
            @Parameter(description = INGREDIENTS_DOC) @RequestParam(required = false) List<String> ingredients,
            HttpServletRequest http) {
        return ResponseEntity.ok(CommonResponse.success(rankingService.filters(category, RankingService.filters(unsplit(http, "brands"), nutrients, sellers, ingredients))));
    }

    @Operation(summary = "브랜드 더 보기",
            description = "그 칩(대분류 코드면 대분류 전체, 없으면 순위에 보이는 제품 전체)의 브랜드 줄 전부(「제조 ○○」 포함), 가나다순, 제품 수. q 로 이름 포함 검색.")
    @GetMapping("/rankings/brands")
    public ResponseEntity<CommonResponse<BrandListResponse>> brands(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(CommonResponse.success(rankingService.brands(category, q)));
    }
}