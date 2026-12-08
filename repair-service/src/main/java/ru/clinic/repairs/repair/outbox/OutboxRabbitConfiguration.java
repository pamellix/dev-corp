package ru.clinic.repairs.repair.outbox;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "clinic.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRabbitConfiguration {

    public static final String AUDIT_QUEUE = "repairs.notify.audit.v1";
    public static final String DEAD_LETTER_EXCHANGE = "repairs.dead-letter.v1";
    public static final String AUDIT_DLQ = "repairs.notify.audit.dlq.v1";

    @Bean
    RabbitTemplate repairOutboxRabbitTemplate(ConnectionFactory connectionFactory) {
        if (connectionFactory instanceof CachingConnectionFactory caching) {
            caching.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
            caching.setPublisherReturns(true);
        }
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMandatory(true);
        return template;
    }

    @Bean
    TopicExchange repairsDomainExchange() {
        return ExchangeBuilder.topicExchange(RepairMessagingContract.EXCHANGE)
                .durable(true)
                .build();
    }

    @Bean
    TopicExchange repairsDeadLetterExchange() {
        return ExchangeBuilder.topicExchange(DEAD_LETTER_EXCHANGE).durable(true).build();
    }

    @Bean
    Queue repairsAuditQueue() {
        return QueueBuilder.durable(AUDIT_QUEUE)
                .withArgument("x-dead-letter-exchange", DEAD_LETTER_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", AUDIT_DLQ)
                .build();
    }

    @Bean
    Queue repairsAuditDlq() {
        return QueueBuilder.durable(AUDIT_DLQ).build();
    }

    @Bean
    Binding repairsAuditBinding(TopicExchange repairsDomainExchange, Queue repairsAuditQueue) {
        return BindingBuilder.bind(repairsAuditQueue).to(repairsDomainExchange).with("repair.#");
    }

    @Bean
    Binding repairsAuditDlqBinding(TopicExchange repairsDeadLetterExchange, Queue repairsAuditDlq) {
        return BindingBuilder.bind(repairsAuditDlq).to(repairsDeadLetterExchange).with(AUDIT_DLQ);
    }
}