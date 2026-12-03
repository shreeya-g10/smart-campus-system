package com.smartcampus.security.dto;

import java.util.List;

/**
 * Response of GET /security/audit/room/{roomNumber}.
 * warning is null normally; it is set when part of the data could not be fetched
 * (e.g. visitor-pass-service is down), so an empty activeVisitors list is not mistaken for "no visitors".
 */
public record RoomAudit(
        ResidentDto resident,
        List<VisitorPassDto> activeVisitors,
        String warning) {
}
