package com.bogeum.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 정해진 시각마다 도는 작업(@Scheduled)을 켠다. 기한 안내 알림 등이 쓴다 (NOTIFY_018) */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
