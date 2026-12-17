package com.example.nutriuniv.domain.push.entity;

import com.example.nutriuniv.common.security.Owner;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 웹 푸시 구독 (RTN_008) — 브라우저 하나의 PushSubscription. 소유자는 user_id XOR anonymous_id, 로그인 때 계정으로 옮긴다.
 * endpoint 가 같으면 같은 브라우저라 한 줄만 둔다(다시 구독하면 소유자 · 키만 바꾼다).
 */
@Entity
@Table(name = "push_subscriptions", indexes = {
        @Index(name = "uk_push_subscriptions_endpoint", columnList = "endpoint", unique = true),
        @Index(name = "idx_push_subscriptions_user", columnList = "user_id"),
        @Index(name = "idx_push_subscriptions_anon", columnList = "anonymous_id")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PushSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "anonymous_id", length = 36)
    private String anonymousId;

    @Column(name = "endpoint", nullable = false, length = 1024)
    private String endpoint;

    @Column(name = "p256dh", nullable = false, length = 100)
    private String p256dh;

    @Column(name = "auth", nullable = false, length = 40)
    private String auth;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_success_at")
    private LocalDateTime lastSuccessAt;

    public static PushSubscription of(Owner owner, String endpoint, String p256dh, String auth, LocalDateTime at) {
        PushSubscription s = new PushSubscription();
        s.endpoint = endpoint;
        s.createdAt = at;
        s.assign(owner, p256dh, auth);
        return s;
    }

    /** 같은 브라우저가 다시 구독 — 지금 소유자 · 키로 바꾼다. */
    public void assign(Owner owner, String p256dh, String auth) {
        this.userId = owner.userId();
        this.anonymousId = owner.anonymousId();
        this.p256dh = p256dh;
        this.auth = auth;
    }
}
