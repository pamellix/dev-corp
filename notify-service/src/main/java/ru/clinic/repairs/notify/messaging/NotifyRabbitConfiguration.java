package ru.clinic.repairs.notify.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.RepublishMessageRecoverer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;

@Configuration
@ConditionalOnProperty(name = "clinic.notify.messaging.enabled", havingValue = "true", matchIfMissing = true)
public class NotifyRabbitConfiguration {

    @Bean
    TopicExchange repairsDomainExchange() {
        return ExchangeBuilder.topicExchange(RepairMessagingContract.EXCHANGE).durable(true).build();
    }

    @Bean
    TopicExchange repairsDeadLetterExchange() {
        return ExchangeBuilder.topicExchange(RepairMessagingContract.DEAD_LETTER_EXCHANGE).durable(true).build();
    }

    @Bean
    Queue repairsAuditQueue() {
        return QueueBuilder.durable(RepairMessagingContract.AUDIT_QUEUE)
                .withArgument("x-dead-letter-exchange", RepairMessagingContract.DEAD_LETTER_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", RepairMessagingContract.AUDIT_DLQ)
                .build();
    }

    @Bean
    Queue repairsAuditDlq() {
        return QueueBuilder.durable(RepairMessagingContract.AUDIT_DLQ).build();
    }

    @Bean
    Binding repairsAuditBinding(TopicExchange repairsDomainExchange, Queue repairsAuditQueue) {
        return BindingBuilder.bind(repairsAuditQueue).to(repairsDomainExchange).with("repair.#");
    }

    @Bean
    Binding repairsAuditDlqBinding(TopicExchange repairsDeadLetterExchange, Queue repairsAuditDlq) {
        return BindingBuilder.bind(repairsAuditDlq)
                .to(repairsDeadLetterExchange)
                .with(RepairMessagingContract.AUDIT_DLQ);
    }

    @Bean
    SimpleRabbitListenerContainerFactory repairAuditListenerContainerFactory(
            ConnectionFactory connectionFactory, RabbitTemplate rabbitTemplate) {
        var factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setDefaultRequeueRejected(false);
        var recoverer = new RepublishMessageRecoverer(
                rabbitTemplate,
                RepairMessagingContract.DEAD_LETTER_EXCHANGE,
                RepairMessagingContract.AUDIT_DLQ);
        factory.setAdviceChain(RetryInterceptorBuilder.stateless()
                .maxRetries(2)
                .backOffOptions(250, 2.0, 500)
                .recoverer(recoverer)
                .build());
        return factory;
    }
}