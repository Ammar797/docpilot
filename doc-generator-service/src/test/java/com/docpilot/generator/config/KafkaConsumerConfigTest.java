package com.docpilot.generator.config;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;

import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression coverage for the Kafka error-handler wiring: a persistence failure (DataAccessException,
 * the type GeneratedDocRepository.save() throws) must be classified non-retryable — retrying it just
 * re-runs the whole (expensive) AI generation pass for a failure a retry can't fix, so it should go
 * straight to the dead-letter topic. Transient failures should still get the configured retries first.
 *
 * This intentionally stays at "does the classifier route correctly" via DefaultErrorHandler's public
 * handleOne() entry point, rather than spinning up an embedded Kafka broker — a full integration test
 * here would be significantly heavier than this config warrants.
 */
class KafkaConsumerConfigTest {

    @SuppressWarnings("unchecked")
    private final KafkaOperations<Object, Object> kafkaOperations = mock(KafkaOperations.class);
    private final Consumer<?, ?> consumer = mock(Consumer.class);
    private final MessageListenerContainer container = mock(MessageListenerContainer.class);

    @SuppressWarnings("unchecked")
    private void stubDlqSend() {
        when(kafkaOperations.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
    }

    @Test
    void dataAccessException_goesStraightToDeadLetter_noRetry() {
        stubDlqSend();
        DefaultErrorHandler handler = new KafkaConsumerConfig().kafkaErrorHandler(kafkaOperations);

        handler.handleOne(new DataAccessResourceFailureException("db down"), dummyRecord(), consumer, container);

        verify(kafkaOperations, times(1)).send(any(ProducerRecord.class));
    }

    @Test
    void transientException_doesNotDeadLetterOnFirstFailure() {
        stubDlqSend();
        DefaultErrorHandler handler = new KafkaConsumerConfig().kafkaErrorHandler(kafkaOperations);

        // FixedBackOff(2000, 2): the first failure of a retryable exception should be retried,
        // not immediately dead-lettered.
        handler.handleOne(new KafkaException("transient broker error"), dummyRecord(), consumer, container);

        verify(kafkaOperations, never()).send(any(ProducerRecord.class));
    }

    private ConsumerRecord<?, ?> dummyRecord() {
        return new ConsumerRecord<>("scan.completed", 0, 0L, "key", "value");
    }
}
