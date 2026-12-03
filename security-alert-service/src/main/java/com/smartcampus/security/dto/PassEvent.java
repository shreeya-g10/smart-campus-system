package com.smartcampus.security.dto;

/**
 * Event received from the "pass.events" queue.
 * eventType: PASS_CREATED | CHECK_IN | CHECK_OUT
 */
public record PassEvent(Long passId, String visitorName, Long hostId, String eventType, String message) {
}
