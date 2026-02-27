package com.tgmeng.common.alert;

import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
public class RuntimeAlertService {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final AtomicLong lastAlertTimeMillis = new AtomicLong(0L);

    @Value("${my-config.runtime-guard.alert.enabled:false}")
    private Boolean alertEnabled;

    @Value("${my-config.runtime-guard.alert.webhook:}")
    private String webhook;

    @Value("${my-config.runtime-guard.alert.cooldown-seconds:300}")
    private Long cooldownSeconds;

    public void notifyError(String title, String message, Throwable throwable) {
        String throwableMessage = throwable == null ? "" : throwable.toString();
        notify(title, message + "\n异常信息: " + throwableMessage);
    }

    public void notify(String title, String message) {
        if (!Boolean.TRUE.equals(alertEnabled) || webhook == null || webhook.isBlank()) {
            return;
        }

        long now = System.currentTimeMillis();
        long last = lastAlertTimeMillis.get();
        if (now - last < cooldownSeconds * 1000) {
            return;
        }
        if (!lastAlertTimeMillis.compareAndSet(last, now)) {
            return;
        }

        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("title", title);
            payload.put("message", message);
            payload.put("time", LocalDateTime.now().toString());

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(webhook))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JSONUtil.toJsonStr(payload)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("运行告警 webhook 推送失败, status={}, body={}", response.statusCode(), response.body());
            }
        } catch (Exception e) {
            log.warn("运行告警 webhook 推送异常: {}", e.getMessage());
        }
    }
}

