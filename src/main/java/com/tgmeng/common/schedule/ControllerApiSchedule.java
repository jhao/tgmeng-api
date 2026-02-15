package com.tgmeng.common.schedule;

import cn.hutool.core.date.StopWatch;
import com.tgmeng.common.bean.ResultTemplateBean;
import com.tgmeng.common.alert.RuntimeAlertService;
import com.tgmeng.common.config.ScheduleRequestConfigManager;
import com.tgmeng.common.guard.MemoryGuardService;
import com.tgmeng.common.enums.system.RequestFromEnum;
import com.tgmeng.common.forest.client.system.ISystemLocalClient;
import com.tgmeng.common.util.CacheUtil;
import com.tgmeng.common.util.HotPointDataParquetUtil;
import com.tgmeng.common.util.SubscriptionUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(
        value = "my-config.schedule.controller-api-top-search.enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class ControllerApiSchedule {

    private final ISystemLocalClient systemLocalClient;

    private final ThreadPoolTaskExecutor executor;

    // 所有接口的配置
    private final ScheduleRequestConfigManager scheduleRequestConfigManager;
    private final CacheUtil cacheUtil;
    private final SubscriptionUtil subscriptionUtil;
    private final HotPointDataParquetUtil hotPointDataParquetUtil;
    private final MemoryGuardService memoryGuardService;
    private final RuntimeAlertService runtimeAlertService;

    // 启动后5s执行一次，完成后，每隔1分钟执行一次
    @Scheduled(fixedDelay = 60_000, initialDelay = 5_000)
    public void endpointsOneMinutesRefresh() {
        scanAndInvokeControllers(scheduleRequestConfigManager.getAllEnabledConfigsByRequestCycle(60L));
    }

    // 启动后30s执行一次，完成后，每隔5分钟执行一次
    @Scheduled(fixedDelay = 300_000, initialDelay = 30_000)
    public void endpointsFiveMinutesRefresh() {
        scanAndInvokeControllers(scheduleRequestConfigManager.getAllEnabledConfigsByRequestCycle(300L));
    }

    // 启动后30s执行一次，完成后，每隔20分钟执行一次
    @Scheduled(fixedDelay = 1_200_000, initialDelay = 30_000)
    public void endpointsTwentyMinutesRefresh() {
        scanAndInvokeControllers(scheduleRequestConfigManager.getAllEnabledConfigsByRequestCycle(1200L));
    }

    // 定时处理订阅
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void subscriptionSchedule() {
        subscriptionUtil.subscriptionOption();
    }

    // 热点数据定时存储
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void hotPointDataParquetUtilSchedule() {
        hotPointDataParquetUtil.saveToParquet();
    }

    //// 每年 1 月 1 号早上 6 点执行一次 TODO 每年的数据就先不压缩了，不然单个文件会到20G，那样不论是说转移到云存储还是读取文件内容，效率上都会低很多
    //@Scheduled(cron = "0 0 6 1 1 ?")
    //public void mergeLastYearSchedule() {
    //    hotPointDataParquetUtil.mergeLastYearSchedule();
    //}

    // 每月1号凌晨4点，合并上一个月的数据
    @Scheduled(cron = "0 0 4 1 * ?")
    public void mergeLastMonthSchedule() {
        hotPointDataParquetUtil.mergeLastMonthSchedule();
    }

    // 每天2点，把昨天的热点数据合并到天级别
    @Scheduled(cron = "0 0 2 * * ?")
    public void mergeYesterdaySchedule() {
        hotPointDataParquetUtil.mergeYesterdaySchedule();
    }

    // 每小时的第10分钟，合并上一个小时的数据（）
    @Scheduled(cron = "0 10 * * * ?")
    public void mergeLastHourSchedule() {
        hotPointDataParquetUtil.mergeLastHourSchedule();
    }

    // 定时清理历史热点数据，每天3点清理数天前的历史数据，可以在yml中配置
    @Scheduled(cron = "0 0 3 * * ?")
    public void hotPointDataParquetCleanSchedule() {
        hotPointDataParquetUtil.cleanForParquet();
    }

    public void scanAndInvokeControllers(Map<String, ScheduleRequestConfigManager.PlatformConfig> configs) {
        log.info("🤖 开始系统定时任务缓存数据，共 {} 个接口", configs.size());
        // 所有接口异步并行执行，互不阻塞
        configs.forEach((endpointKey, config) -> {
            long delayMillis = config.getRequestDelay();

            executor.execute(() -> {
                // 如果配置了延迟，先 sleep
                if (delayMillis > 0) {
                    try {
                        Thread.sleep(delayMillis);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        log.warn("接口 {} 延迟被中断", endpointKey);
                        return;
                    }
                }
                StopWatch stopWatch = new StopWatch(endpointKey);
                stopWatch.start();

                if (memoryGuardService.isHighPressure()) {
                    try {
                        Thread.sleep(500L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                try {
                    ResultTemplateBean result = systemLocalClient.systemLocalClient(
                            RequestFromEnum.INTERNAL.getValue(),
                            endpointKey
                    );

                    if (result.getData() != null) {
                        if (endpointKey.contains("/schedule/tonghuashun/kuaixunzhongyao")){
                            System.out.println(endpointKey);
                        }
                        cacheUtil.put(endpointKey, result.getData());
                    } else {
                        log.warn("🚨 接口 {} 返回异常，data = null", endpointKey);
                    }
                } catch (Exception e) {
                    log.error("🚨 接口 {} 执行异常", endpointKey, e);
                    runtimeAlertService.notifyError("定时任务接口执行异常", "endpoint=" + endpointKey, e);
                } finally {
                    stopWatch.stop();
                    long cost = stopWatch.getTotalTimeMillis();
                    log.info("🕒 接口 {} 执行结束，耗时 {} ms", endpointKey, cost);

                    if (cost > 60_000) {
                        log.warn("⚠️ 接口 {} 执行超过 1 分钟，用时 {} ms", endpointKey, cost);
                    }
                }
            });
        });
    }
}