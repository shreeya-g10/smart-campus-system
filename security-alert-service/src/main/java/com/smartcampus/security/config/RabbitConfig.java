package com.smartcampus.security.config;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Asynchronous side of the system: visitor-pass-service publishes gate events to the
 * "pass.events" queue and this service stores them as security logs.
 */
@Configuration
public class RabbitConfig {

    public static final String PASS_EVENTS_QUEUE = "pass.events";

    /** Durable queue, so events survive a RabbitMQ restart and wait while this service is down. */
    @Bean
    public Queue passEventsQueue() {
        return new Queue(PASS_EVENTS_QUEUE, true);
    }

    /** Messages are JSON, not Java-serialized objects. */
    @Bean
    public MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
