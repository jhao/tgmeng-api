package com.tgmeng;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "com.tgmeng")
@EnableAspectJAutoProxy
@EnableScheduling
@Slf4j
public class TgmengApiApplication {

    public static void main(String[] args) {
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) ->
                log.error("Uncaught exception in thread {}: {}", thread.getName(), throwable.getMessage(), throwable));
        SpringApplication.run(TgmengApiApplication.class, args);
    }

}
