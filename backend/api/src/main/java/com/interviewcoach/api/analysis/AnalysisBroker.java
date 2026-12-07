package com.interviewcoach.api.analysis;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AnalysisBroker {
    static final String JOBS = "interview.jobs";
    static final String EVALUATE = "interview.evaluate";
    static final String RESULTS = "interview.results";
    static final String ANALYSIS_RESULTS = "analysis.results";
    static final String RESULTS_DLQ = "analysis.results.dlq";

    @Bean
    Declarables analysisQueues() {
        var jobs = new DirectExchange(JOBS);
        var results = new DirectExchange(RESULTS);
        var evaluate = QueueBuilder.durable(EVALUATE)
            .deadLetterExchange(JOBS).deadLetterRoutingKey(EVALUATE + ".dlq").build();
        var evaluateDlq = QueueBuilder.durable(EVALUATE + ".dlq").build();
        var analysisResults = QueueBuilder.durable(ANALYSIS_RESULTS)
            .deadLetterExchange(RESULTS).deadLetterRoutingKey(RESULTS_DLQ).build();
        var resultsDlq = QueueBuilder.durable(RESULTS_DLQ).build();
        return new Declarables(jobs, results, evaluate, evaluateDlq, analysisResults, resultsDlq,
            BindingBuilder.bind(evaluate).to(jobs).with(EVALUATE),
            BindingBuilder.bind(evaluateDlq).to(jobs).with(EVALUATE + ".dlq"),
            BindingBuilder.bind(analysisResults).to(results).with(ANALYSIS_RESULTS),
            BindingBuilder.bind(resultsDlq).to(results).with(RESULTS_DLQ));
    }
}
