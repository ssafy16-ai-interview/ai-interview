package com.interviewcoach.worker.chat;

import com.interviewcoach.worker.rag.KnowledgeIndexJob;
import com.interviewcoach.worker.rag.KnowledgeRetriever;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import java.util.List;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 보고서 질문 답변(CHAT-01). WORKER_CHAT_ENABLED 로 켠다.
 * QDRANT_HOST 와 임베딩(EMBEDDING_PROVIDER)을 주면 면접 가이드를 벡터로 찾고, 없으면 보고서 자료만으로 답한다.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "worker.chat.enabled", havingValue = "true")
class ChatConfig {

    @Bean
    @ConditionalOnExpression("'${worker.chat.qdrant-host:}' != ''")
    QdrantKnowledge qdrantKnowledge(JdbcTemplate jdbc, EmbeddingModel embedding,
                                    @Value("${worker.chat.qdrant-host}") String host,
                                    @Value("${worker.chat.qdrant-port:6334}") int port,
                                    @Value("${spring.ai.openai.embedding.options.model}") String embeddingModel,
                                    @Value("${worker.chat.embedding-dimensions:1536}") int dimensions) {
        var client = new QdrantClient(QdrantGrpcClient.newBuilder(host, port, false).build());
        String collection = KnowledgeIndexJob.collectionName(embeddingModel, dimensions);
        var store = QdrantVectorStore.builder(client, embedding).collectionName(collection).initializeSchema(true).build();
        try {
            store.afterPropertiesSet();
        } catch (Exception e) {
            throw new IllegalStateException("Qdrant 컬렉션을 준비하지 못했다: " + collection, e);
        }
        return new QdrantKnowledge(jdbc, client, store, collection, 3, KnowledgeRetriever.THRESHOLD_TEXT_EMBEDDING_3_SMALL);
    }

    @Bean
    ChatAnswerJob chatAnswerJob(JdbcTemplate jdbc, TransactionTemplate tx, ChatModel chatModel, Environment environment,
                                ObjectProvider<QdrantKnowledge> knowledge) {
        String modelProperty = switch (environment.getRequiredProperty("spring.ai.model.chat")) {
            case "anthropic" -> "spring.ai.anthropic.chat.model";
            case "openai" -> "spring.ai.openai.chat.options.model";
            default -> throw new IllegalStateException("Unsupported provider for report chat");
        };
        QdrantKnowledge guide = knowledge.getIfAvailable();
        if (guide == null) {
            LoggerFactory.getLogger(ChatConfig.class).warn("QDRANT_HOST 가 없어 면접 가이드 검색 없이 보고서 자료로만 답한다");
        }
        return new ChatAnswerJob(jdbc, tx, chatModel, guide == null ? question -> List.of() : guide,
            environment.getRequiredProperty(modelProperty));
    }
}
