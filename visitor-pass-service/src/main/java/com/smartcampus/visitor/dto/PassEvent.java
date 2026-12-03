package com.smartcampus.visitor.dto;

/**
 * Event published to the "pass.events" RabbitMQ queue.
 * eventType: PASS_CREATED | CHECK_IN | CHECK_OUT
 */
public record PassEvent(Long passId, String visitorName, Long hostId, String eventType, String message) {
}
