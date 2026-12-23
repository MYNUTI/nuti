package com.example.nutriuniv.domain.goal.service;

import com.example.nutriuniv.common.exception.CustomException;
import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.common.security.Actor;
import com.example.nutriuniv.common.security.Owner;
import com.example.nutriuniv.domain.consent.service.OwnerResolver;
import com.example.nutriuniv.domain.goal.dto.GoalResponse;
import com.example.nutriuniv.domain.goal.dto.GoalUpdateRequest;
import com.example.nutriuniv.domain.goal.dto.GoalUpdateResponse;
import com.example.nutriuniv.domain.goal.entity.GoalType;
import com.example.nutriuniv.domain.goal.entity.UserGoal;
import com.example.nutriuniv.domain.goal.repository.UserGoalRepository;
import com.example.nutriuniv.domain.body.service.KcalBandResolver;
import com.example.nutriuniv.domain.grade.calc.EerBand;
import com.example.nutriuniv.domain.grade.service.GradeLookupService;
import com.example.nutriuniv.domain.product.entity.Product;
import com.example.nutriuniv.domain.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;

/**
 * 목표 조회·설정 (기능명세서 2.4).
 *
 * <p>v3(ONB_004 · ONB_009 · ACCT_002): 로그인 전 목표는 기기에 둔다. 로그인한 사람은 동의 없이 목표를 계정에 저장한다
 * (12-18 「목표 계정 저장」 동의 없앰 — 고른 목표는 필수 PRIVACY 에 들어간다).
 */
@Service
@RequiredArgsConstructor
public class GoalService {

    private final UserGoalRepository userGoalRepository;
    private final OwnerResolver ownerResolver;
    private final GradeLookupService gradeLookupService;
    private final KcalBandResolver kcalBandResolver;
    private final ProductRepository productRepository;

    // ── GET /me/goal ────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public GoalResponse getGoal(Actor actor) {
        Owner owner = ownerResolver.resolveOrNull(actor);          // 기기 ID 도 없으면 감량(DEFAULT) 으로 정상 응답
        Optional<UserGoal> saved = owner == null ? Optional.empty() : find(owner);
        GoalType goal = saved.map(UserGoal::getGoal).orElse(GoalType.DEFAULT);
        return GoalResponse.builder()
                .goal(goal.name())
                .label(goal.label())
                .goalAccountConsented(owner != null && owner.isUser())   // 12-18 동의가 없어져 로그인했으면 늘 계정에 저장
                .appliedAt(saved.map(UserGoal::getAppliedAt).orElse(null))
                .build();
    }

    // ── PUT /me/goal ────────────────────────────────────────────────────────────────

    @Transactional
    public GoalUpdateResponse setGoal(Actor actor, GoalUpdateRequest request) {
        Owner owner = requireLoggedIn(actor);                       // 로그인 401 (목표 저장 동의는 12-18 에 없어짐)
        GoalType goal = GoalType.from(request.getGoal());          // 허용값 외 → 400

        GoalType before = find(owner).map(UserGoal::getGoal).orElse(GoalType.DEFAULT);
        UserGoal ug = changeGoal(owner, goal);

        GoalUpdateResponse.Recalculation recalculation =
                request.getRecalcProductId() == null ? null : recalculate(request.getRecalcProductId(), before, goal, kcalBandResolver.resolve(actor));

        return GoalUpdateResponse.builder()
                .goal(goal.name())
                .label(goal.label())
                .appliedAt(ug.getAppliedAt())
                .recalculation(recalculation)
                .build();
    }

    /** 계정(또는 기기)에 목표 저장 — 설정 화면 · 가입 · 로그인 병합. 동의는 필요 없다(12-18 ONB_009). */
    @Transactional
    public UserGoal changeGoal(Owner owner, GoalType goal) {
        UserGoal ug = find(owner).orElse(null);
        if (ug == null) {
            return userGoalRepository.save(UserGoal.create(owner, goal));
        }
        ug.change(goal);
        return ug;
    }

    /** 다른 도메인(bootstrap)에서 쓰는 현재 목표. 미설정·기기 ID 없음은 감량(DEFAULT). */
    @Transactional(readOnly = true)
    public GoalType currentGoal(Owner owner) {
        return gradeLookupService.resolveGoalType(owner);
    }

    // ── 내부 ──────────────────────────────────────────────────────────────────────

    private Optional<UserGoal> find(Owner owner) {
        return owner.isUser()
                ? userGoalRepository.findByUserId(owner.userId())
                : userGoalRepository.findByAnonymousId(owner.anonymousId());
    }

    /** 목표를 계정에 저장할 수 있는 주체 — 로그인한 사람(401). 동의는 묻지 않는다(12-18 ONB_009). */
    public static Owner requireLoggedIn(Actor actor) {
        if (!actor.isLoggedIn()) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return Owner.ofUser(actor.userId());
    }

    /**
     * 목표 변경 전/후 등급. 제품이 없거나 비활성·등급 미계산(INSUFFICIENT)이면 null → 화면 스킵.
     * 과거 기록을 재계산·저장하지 않는다 — 이후 조회부터 새 목표가 적용될 뿐이다.
     * reason 문장은 등급 근거(5.2) 도입 시 감점 요인 기반으로 대체한다.
     */
    private GoalUpdateResponse.Recalculation recalculate(Long productId, GoalType before, GoalType after, EerBand band) {
        Product product = productRepository.findById(productId).filter(Product::isActive).orElse(null);
        if (product == null) {
            return null;
        }
        String afterGrade = gradeLookupService.lookupGrade(productId, after, band);
        if (afterGrade == null) {
            return null;
        }
        String beforeGrade = gradeLookupService.lookupGrade(productId, before, band);
        boolean changed = !Objects.equals(beforeGrade, afterGrade);
        String reason = changed
                ? String.format("%s 목표 기준으로 다시 계산해 %s에서 %s로 바뀌었어요.", after.label(), beforeGrade, afterGrade)
                : String.format("%s 목표 기준으로도 %s 그대로예요.", after.label(), afterGrade);
        return GoalUpdateResponse.Recalculation.builder()
                .productId(product.getId())
                .name(product.getName())
                .before(GoalUpdateResponse.Grade.builder().grade(beforeGrade).label(gradeLookupService.label(before, beforeGrade)).build())
                .after(GoalUpdateResponse.Grade.builder().grade(afterGrade).label(gradeLookupService.label(after, afterGrade)).build())
                .changed(changed)
                .reason(reason)
                .build();
    }
}
