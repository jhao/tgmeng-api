package com.tgmeng.common.guard;

import com.tgmeng.common.alert.RuntimeAlertService;
import com.tgmeng.common.util.CacheUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(value = "my-config.runtime-guard.memory.enabled", havingValue = "true", matchIfMissing = true)
public class MemoryGuardService {

    private final CacheUtil cacheUtil;
    private final RuntimeAlertService runtimeAlertService;

    private final AtomicBoolean highPressure = new AtomicBoolean(false);

    @org.springframework.beans.factory.annotation.Value("${my-config.runtime-guard.memory.max-mb:500}")
    private long maxMb;

    @org.springframework.beans.factory.annotation.Value("${my-config.runtime-guard.memory.recover-threshold-mb:420}")
    private long recoverThresholdMb;

    @org.springframework.beans.factory.annotation.Value("${my-config.runtime-guard.memory.gc-wait-ms:1000}")
    private long gcWaitMs;

    @Scheduled(fixedDelayString = "${my-config.runtime-guard.memory.check-interval-ms:10000}", initialDelay = 15000)
    public void monitor() {
        long usedMb = getUsedMb();
        if (usedMb >= maxMb) {
            highPressure.set(true);
            log.warn("内存告警: used={}MB, limit={}MB, 启动降级与回收", usedMb, maxMb);
            runtimeAlertService.notify("Tgmeng内存告警", "JVM内存达到阈值: " + usedMb + "MB / " + maxMb + "MB，开始降级处理");

            cacheUtil.remove();
            System.gc();
            try {
                Thread.sleep(gcWaitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            long afterGc = getUsedMb();
            if (afterGc >= maxMb) {
                runtimeAlertService.notify("Tgmeng内存持续高位", "清理缓存+GC后仍高于阈值: " + afterGc + "MB / " + maxMb + "MB");
                log.error("内存仍超限: used={}MB, limit={}MB", afterGc, maxMb);
            }
            return;
        }

        if (usedMb <= recoverThresholdMb) {
            highPressure.set(false);
        }
    }

    public boolean isHighPressure() {
        return highPressure.get();
    }

    public long getUsedMb() {
        Runtime runtime = Runtime.getRuntime();
        long used = runtime.totalMemory() - runtime.freeMemory();
        return used / (1024 * 1024);
    }
}
