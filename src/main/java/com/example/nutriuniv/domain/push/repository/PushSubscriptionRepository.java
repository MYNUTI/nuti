package com.example.nutriuniv.domain.push.repository;

import com.example.nutriuniv.domain.push.entity.PushSubscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {

    Optional<PushSubscription> findByEndpoint(String endpoint);

    List<PushSubscription> findByUserIdIn(Collection<Long> userIds);

    List<PushSubscription> findByAnonymousIdIn(Collection<String> anonymousIds);

    /** 구독 해제 · 만료(발송 404 · 410) 정리. 지운 행 수. */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM PushSubscription s WHERE s.endpoint = :endpoint")
    int deleteByEndpoint(@Param("endpoint") String endpoint);

    /** 로그아웃 — 그 계정으로 더는 보내지 않는다. */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM PushSubscription s WHERE s.userId = :userId")
    int deleteByUserId(@Param("userId") Long userId);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("UPDATE PushSubscription s SET s.lastSuccessAt = :at WHERE s.id = :id")
    int markSent(@Param("id") Long id, @Param("at") LocalDateTime at);

    /** 로그인 병합 — 기기 구독을 계정으로. 옮긴 행 수. */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE PushSubscription s SET s.userId = :userId, s.anonymousId = null WHERE s.anonymousId = :anonymousId")
    int transferToUser(@Param("anonymousId") String anonymousId, @Param("userId") Long userId);
}
