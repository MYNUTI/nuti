package com.example.nutriuniv.domain.sort;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 정렬 새벽 계산 자동 실행 — 매일 03:30(한국 시간, sort.snapshot.cron 으로 바꾼다).
 * 서버가 켜질 때 중단된 판을 정리하고, DONE 판이 하나도 없으면 바로 한 번 만든다.
 * 계산은 전용 스레드에서 돌려 다른 예약 작업(스케줄러 스레드 하나)을 막지 않는다. sort.snapshot.enabled=false 면 끈다(운영자 API 는 그대로).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "sort.snapshot.enabled", havingValue = "true", matchIfMissing = true)
public class SortSnapshotScheduler {

    private final SortSnapshotService snapshots;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "sort-snapshot");
        t.setDaemon(true);
        return t;
    });

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        worker.submit(() -> {
            snapshots.failInterrupted();
            if (!snapshots.hasDone()) {
                log.info("[SORT] 계산 판이 없어 지금 만듭니다");
                snapshots.build();
            }
        });
    }

    @Scheduled(cron = "${sort.snapshot.cron:0 30 3 * * *}", zone = "Asia/Seoul")
    public void nightly() {
        worker.submit(snapshots::build);
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }
}