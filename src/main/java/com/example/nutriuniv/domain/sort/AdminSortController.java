package com.example.nutriuniv.domain.sort;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.common.response.CommonResponse;
import com.example.nutriuniv.domain.product.enums.ListSort;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/** 정렬 새벽 계산 운영 (정렬 명세 12-07) — 상태 보기 · 지금 계산 · 팀 시험 기기 목록. /admin/** 는 ADMIN 만(SecurityConfig). */
@Tag(name = "Admin - Sort", description = "추천순 · 인기순 계산 운영")
@RestController
@RequiredArgsConstructor
public class AdminSortController {

    private static final Pattern UUID = Pattern.compile("^[0-9a-fA-F-]{36}$");

    private final SortSnapshotService snapshots;
    private final JdbcTemplate jdbcTemplate;

    public record Status(@Schema(nullable = true) Long currentSnapshotId, @Schema(nullable = true) LocalDate currentBaseDate, boolean running,
                         @Schema(nullable = true) LocalDate eventsStartedOn, @Schema(nullable = true) LocalDate popularSwitchDate, boolean popularSwitched, int sortVersion,
                         List<Map<String, Object>> recent) {}

    public record ExcludedDevice(String anonymousId, @Schema(nullable = true) String memo) {}

    @Operation(summary = "정렬 계산 상태",
            description = "지금 목록이 쓰는 계산 판, 계산 중인지, 행동 기록이 쌓이기 시작한 날(서버가 찾음)과 인기순 바꾸는 날(+28일) · 바뀌었는지, "
                    + "정렬 규칙 판, 최근 판 10개.")
    @GetMapping("/admin/sort/status")
    public ResponseEntity<CommonResponse<Status>> status() {
        var cur = snapshots.current();
        boolean switched = snapshots.popularSwitched();
        return ResponseEntity.ok(CommonResponse.success(new Status(
                cur.map(SortSnapshotService.Snapshot::id).orElse(null),
                cur.map(SortSnapshotService.Snapshot::baseDate).orElse(null),
                snapshots.isRunning(), snapshots.eventsStartedOn(), snapshots.popularSwitchDate(), switched,
                ListSort.ruleVersion(switched), snapshots.recent(10))));
    }

    @Operation(summary = "정렬 계산 지금 실행",
            description = "새벽 계산을 뒤에서 바로 한 번 돌립니다. 이미 계산 중이면 409. 끝났는지는 상태 API 로 봅니다.")
    @PostMapping("/admin/sort/snapshots")
    public ResponseEntity<CommonResponse<Void>> run() {
        if (snapshots.isRunning()) {
            throw new CustomException(ErrorCode.STATE_CONFLICT, "정렬 계산이 이미 진행 중입니다.");
        }
        CompletableFuture.runAsync(snapshots::build);
        return ResponseEntity.ok(CommonResponse.success(null));
    }

    @Operation(summary = "행동 기록 시작일 다시 찾기",
            description = "시험 이벤트 때문에 시작일이 너무 이르게 잡혔을 때 씁니다. 지우면 다음 새벽 계산(또는 지금 계산 실행)이 "
                    + "그때까지 들어온 이벤트로 다시 찾습니다. 시험 기기는 먼저 제외 목록에 넣고 부르세요.")
    @DeleteMapping("/admin/sort/events-started-on")
    public ResponseEntity<CommonResponse<Void>> resetEventsStartedOn() {
        jdbcTemplate.update("DELETE FROM sort_meta WHERE k = 'events_started_on'");
        snapshots.reloadCurrent();
        return ResponseEntity.ok(CommonResponse.success(null));
    }

    @Operation(summary = "집계에서 뺄 팀 시험 기기 목록")
    @GetMapping("/admin/sort/excluded-devices")
    public ResponseEntity<CommonResponse<List<ExcludedDevice>>> devices() {
        return ResponseEntity.ok(CommonResponse.success(jdbcTemplate.query(
                "SELECT anonymous_id, memo FROM sort_excluded_devices ORDER BY created_at DESC",
                (rs, i) -> new ExcludedDevice(rs.getString(1), rs.getString(2)))));
    }

    @Operation(summary = "팀 시험 기기 더하기",
            description = "기기 익명 ID(X-Anonymous-Id, UUID)를 넣으면 다음 새벽 계산부터 내 기록 · 인기 집계에서 뺍니다. 인기 검색어는 다음 정각부터, 관리자 조회 · 검색 · 재방문 통계는 바로 뺍니다(지난 기록 포함). 이미 있으면 메모만 바꿉니다.")
    @PostMapping("/admin/sort/excluded-devices")
    public ResponseEntity<CommonResponse<Void>> addDevice(@RequestBody ExcludedDevice req) {
        String id = req == null || req.anonymousId() == null ? "" : req.anonymousId().trim();
        if (!UUID.matcher(id).matches()) {
            throw new CustomException(ErrorCode.BAD_REQUEST, "anonymousId 는 기기 익명 ID(UUID 36자)여야 합니다.");
        }
        String memo = req.memo() == null ? null : req.memo().trim();
        if (memo != null && memo.length() > 200) memo = memo.substring(0, 200);
        jdbcTemplate.update("INSERT INTO sort_excluded_devices (anonymous_id, memo) VALUES (?, ?)"
                + " ON CONFLICT (anonymous_id) DO UPDATE SET memo = EXCLUDED.memo", id.toLowerCase(), memo);
        return ResponseEntity.ok(CommonResponse.success(null));
    }

    @Operation(summary = "팀 시험 기기 빼기", description = "없는 ID 를 지워도 200.")
    @DeleteMapping("/admin/sort/excluded-devices/{anonymousId}")
    public ResponseEntity<CommonResponse<Void>> removeDevice(@PathVariable String anonymousId) {
        jdbcTemplate.update("DELETE FROM sort_excluded_devices WHERE anonymous_id = ?", anonymousId.trim().toLowerCase());
        return ResponseEntity.ok(CommonResponse.success(null));
    }
}