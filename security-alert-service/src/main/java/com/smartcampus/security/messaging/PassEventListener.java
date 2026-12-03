package com.smartcampus.security.messaging;

import com.smartcampus.security.config.RabbitConfig;
import com.smartcampus.security.dto.PassEvent;
import com.smartcampus.security.entity.SecurityLog;
import com.smartcampus.security.repository.SecurityLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Consumes gate events asynchronously. The sender (visitor-pass-service) does not wait for this;
 * if this service is down, events stay in the queue and are saved when it comes back.
 */
@Component
public class PassEventListener {

    private static final Logger log = LoggerFactory.getLogger(PassEventListener.class);

    private final SecurityLogRepository logRepository;

    public PassEventListener(SecurityLogRepository logRepository) {
        this.logRepository = logRepository;
    }

    @RabbitListener(queues = RabbitConfig.PASS_EVENTS_QUEUE)
    public void onPassEvent(PassEvent event) {
        if (event == null || event.eventType() == null || event.eventType().isBlank()) {
            log.warn("Ignoring pass event without eventType: {}", event);
            return;
        }
        SecurityLog entry = new SecurityLog();
        entry.setPassId(event.passId());
        entry.setVisitorName(event.visitorName());
        entry.setHostId(event.hostId());
        entry.setEventType(event.eventType());
        entry.setMessage(event.message());
        logRepository.save(entry);
        log.info("Saved {} log from queue for pass {} ({})", event.eventType(), event.passId(), event.visitorName());
    }
}
