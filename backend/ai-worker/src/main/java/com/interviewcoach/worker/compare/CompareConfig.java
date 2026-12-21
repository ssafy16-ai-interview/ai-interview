package com.interviewcoach.worker.compare;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** 보고서 지표 저장·비교는 MySQL 이 필요하다. 평가 worker 를 켠 배포(WORKER_EVALUATE_ENABLED)에서 같이 켠다. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "worker.compare.enabled", havingValue = "true")
class CompareConfig {
    @Bean
    ReportComparisonJob reportComparisonJob(JdbcTemplate jdbc, TransactionTemplate tx) {
        return new ReportComparisonJob(jdbc, tx, JsonMapper.builder().build());
    }
}
