package com.example.nutriuniv.domain.ingredient.controller;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.common.response.CommonResponse;
import com.example.nutriuniv.domain.ingredient.calc.IngredientJudge;
import com.example.nutriuniv.domain.ingredient.calc.IngredientParser;
import com.example.nutriuniv.domain.ingredient.enums.IngredientChip;
import com.example.nutriuniv.domain.ingredient.enums.Verdict;
import com.example.nutriuniv.domain.ingredient.service.IngredientFlagService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 원재료 칩 판정 운영 (필터 명세 12-11) — 상태 · 지금 판정 · 눈으로 볼 표본 · 글 하나 미리보기. /admin/** 는 ADMIN 만(SecurityConfig). */
@Tag(name = "Admin - Ingredient", description = "원재료 칩 판정 운영")
@RestController
@RequiredArgsConstructor
public class AdminIngredientController {

    private static final int MAX_SAMPLES = 200;

    private final IngredientFlagService flags;
    private final JdbcTemplate jdbcTemplate;

    @Operation(summary = "원재료 판정 상태",
            description = "판정 중인지, 마지막 판정의 시각 · 제품 수 · 원재료 글 있는 수 · 빠짐없이 적힌 수 · 이름 수 · 걸린 시간 · 오류.")
    @GetMapping("/admin/ingredients/status")
    public ResponseEntity<CommonResponse<IngredientFlagService.Status>> status() {
        return ResponseEntity.ok(CommonResponse.success(flags.status()));
    }

    @Operation(summary = "원재료 판정 지금 실행",
            description = "제품 전체를 다시 판정하고 칩을 띄울지 다시 셉니다(뒤에서). 이미 판정 중이면 409. 끝났는지는 상태 API 로 봅니다. "
                    + "등급 전량 배치(제품 적재 · 기준 재산출 뒤)가 끝나면 자동으로도 돕니다.")
    @PostMapping("/admin/ingredients/flags")
    public ResponseEntity<CommonResponse<Void>> run() {
        if (flags.isRunning()) {
            throw new CustomException(ErrorCode.STATE_CONFLICT, "원재료 판정이 이미 진행 중입니다.");
        }
        flags.buildAsync("admin");
        return ResponseEntity.ok(CommonResponse.success(null));
    }

    public record Sample(long productId, String name, String categoryName, String ingredients) {}

    @Operation(summary = "눈으로 볼 표본 (출시 전 확인)",
            description = "순위 대상 제품에서 무작위로 뽑습니다. chip 없이 → 빠짐없이 적힘으로 나온 제품(명세: 200개를 보고 새는 비율을 잰다). "
                    + "chip + verdict → 그 칩이 그 판정인 제품(「무○○」 칩은 EXCLUDED 10개, 「포함」 칩은 INCLUDED 10개). "
                    + "category(칩 코드)를 주면 그 칩 제품에서만. limit 최대 200.")
    @GetMapping("/admin/ingredients/samples")
    public ResponseEntity<CommonResponse<List<Sample>>> samples(
            @Parameter(description = "원재료 칩 (없으면 빠짐없이 적힘)") @RequestParam(required = false) String chip,
            @Parameter(description = "INCLUDED | EXCLUDED | UNKNOWN") @RequestParam(required = false) String verdict,
            @Parameter(description = "칩 코드 (중분류 4자리 · 합산 칩)") @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "10") int limit) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder("p.is_active = TRUE AND p.status = 'ANALYZED' AND p.is_discontinued = FALSE AND p.is_current = TRUE");
        if (chip == null || chip.isBlank()) {
            where.append(" AND f.complete");
        } else {
            int m = IngredientChip.from(chip).mask();
            Verdict v = verdict(verdict);
            where.append(switch (v) {
                case INCLUDED -> " AND (f.included_mask & " + m + ") <> 0";
                case EXCLUDED -> " AND (f.excluded_mask & " + m + ") <> 0";
                case UNKNOWN -> " AND (f.included_mask & " + m + ") = 0 AND (f.excluded_mask & " + m + ") = 0";
            });
        }
        if (category != null && !category.isBlank()) {
            where.append(" AND (p.category_id = (SELECT id FROM categories WHERE code = ?)"
                    + " OR p.id IN (SELECT pcc.product_id FROM product_category_chips pcc JOIN categories c ON c.id = pcc.category_id WHERE c.code = ?))");
            args.add(category.trim());
            args.add(category.trim());
        }
        args.add(Math.max(1, Math.min(limit, MAX_SAMPLES)));
        List<Sample> out = jdbcTemplate.query("SELECT p.id, p.name, c.name, p.ingredients FROM products p"
                        + " JOIN product_ingredient_flags f ON f.product_id = p.id"
                        + " LEFT JOIN categories c ON c.id = p.category_id"
                        + " WHERE " + where + " ORDER BY random() LIMIT ?",
                (rs, i) -> new Sample(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)), args.toArray());
        return ResponseEntity.ok(CommonResponse.success(out));
    }

    public record PreviewRequest(String productName, String ingredients) {}

    public record PreviewResponse(boolean complete, List<String> leaves, Map<String, Verdict> verdicts) {}

    @Operation(summary = "원재료 글 하나 미리보기",
            description = "저장하지 않고 판정만 합니다. 드문 이름 규칙은 마지막 판정의 이름 세기를 씁니다(아직 판정 전이면 쓰지 않음). "
                    + "leaves = 가장 안쪽 이름(원산지 · 함량 · 제품 코드를 뗀 꼴).")
    @PostMapping("/admin/ingredients/preview")
    public ResponseEntity<CommonResponse<PreviewResponse>> preview(@RequestBody PreviewRequest req) {
        IngredientJudge.Result r = flags.preview(req.productName(), req.ingredients());
        Map<String, Verdict> verdicts = new LinkedHashMap<>();
        r.verdicts().forEach((c, v) -> verdicts.put(c.name(), v));
        List<String> leaves = IngredientParser.parse(req.ingredients()).leaves().stream()
                .map(i -> i.name().replace("\uE000", "…")).toList();                // 생략 표시는 「…」로 보인다
        return ResponseEntity.ok(CommonResponse.success(new PreviewResponse(r.complete(), leaves, verdicts)));
    }

    private static Verdict verdict(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM, "chip 을 주면 verdict(INCLUDED · EXCLUDED · UNKNOWN)도 줍니다.");
        }
        try {
            return Verdict.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.INVALID_QUERY_PARAM, "verdict 는 INCLUDED · EXCLUDED · UNKNOWN 중 하나입니다.");
        }
    }
}