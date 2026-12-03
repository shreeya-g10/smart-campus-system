package com.smartcampus.visitor;

import com.smartcampus.visitor.client.ResidentClient;
import com.smartcampus.visitor.client.SecurityAlertClient;
import com.smartcampus.visitor.config.RabbitConfig;
import com.smartcampus.visitor.dto.CreatePassRequest;
import com.smartcampus.visitor.dto.PassEvent;
import com.smartcampus.visitor.dto.ResidentDto;
import com.smartcampus.visitor.dto.SecurityAlertRequest;
import com.smartcampus.visitor.entity.VisitorPass;
import com.smartcampus.visitor.repository.VisitorPassRepository;
import com.smartcampus.visitor.service.VisitorPassService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VisitorPassServiceTest {

    @Mock
    private VisitorPassRepository repository;
    @Mock
    private ResidentClient residentClient;
    @Mock
    private SecurityAlertClient securityAlertClient;
    @Mock
    private RabbitTemplate rabbitTemplate;

    private VisitorPassService service;

    @BeforeEach
    void setUp() {
        service = new VisitorPassService(repository, residentClient, securityAlertClient, rabbitTemplate);
    }

    @Test
    void createPassApprovesActiveHostAndPublishesPassCreatedEvent() {
        CreatePassRequest request = new CreatePassRequest("Vikram Malhotra", "9876543210", "Project", 1L);
        when(repository.findByVisitorPhoneAndStatusIn("9876543210", List.of("APPROVED", "CHECKED_IN")))
                .thenReturn(List.of());
        when(residentClient.getById(1L))
                .thenReturn(new ResidentDto(1L, "Aarav Sharma", "A-101", "9876500001", "aarav@campus.edu", true));
        when(repository.save(any(VisitorPass.class))).thenAnswer(inv -> {
            VisitorPass p = inv.getArgument(0);
            p.setId(1L);
            return p;
        });

        VisitorPass result = service.createPass(request);

        assertEquals("APPROVED", result.getStatus());
        ArgumentCaptor<PassEvent> captor = ArgumentCaptor.forClass(PassEvent.class);
        verify(rabbitTemplate).convertAndSend(eq(RabbitConfig.PASS_EVENTS_QUEUE), captor.capture());
        assertEquals("PASS_CREATED", captor.getValue().eventType());
        assertEquals(1L, captor.getValue().passId());
        assertEquals("Vikram Malhotra", captor.getValue().visitorName());
        verify(securityAlertClient, never()).createAlert(any());
    }

    @Test
    void createPassRejectsInactiveHostAndSendsHighFeignAlert() {
        CreatePassRequest request = new CreatePassRequest("Neha Sen", "9876543211", "Books", 3L);
        when(repository.findByVisitorPhoneAndStatusIn("9876543211", List.of("APPROVED", "CHECKED_IN")))
                .thenReturn(List.of());
        when(residentClient.getById(3L))
                .thenReturn(new ResidentDto(3L, "Rohan Iyer", "B-205", "9876500003", "rohan@campus.edu", false));
        when(repository.save(any(VisitorPass.class))).thenAnswer(inv -> {
            VisitorPass p = inv.getArgument(0);
            p.setId(2L);
            return p;
        });

        VisitorPass result = service.createPass(request);

        assertEquals("REJECTED", result.getStatus());
        verify(rabbitTemplate, never()).convertAndSend(any(String.class), any(Object.class));
        ArgumentCaptor<SecurityAlertRequest> alertCaptor = ArgumentCaptor.forClass(SecurityAlertRequest.class);
        verify(securityAlertClient).createAlert(alertCaptor.capture());
        assertEquals("UNAUTHORIZED_HOST_ATTEMPT", alertCaptor.getValue().alertType());
        assertEquals("HIGH", alertCaptor.getValue().severity());
    }

    @Test
    void checkInAndCheckOutPublishEventsEvenWhenRabbitMqIsTemporarilyDown() {
        VisitorPass pass = new VisitorPass("Vikram Malhotra", "9876543210", "Project", 1L, "APPROVED");
        pass.setId(1L);
        when(repository.findById(1L)).thenReturn(Optional.of(pass));
        when(repository.save(any(VisitorPass.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new AmqpException("Broker down")).when(rabbitTemplate).convertAndSend(eq(RabbitConfig.PASS_EVENTS_QUEUE), any(PassEvent.class));

        VisitorPass checkedIn = service.checkIn(1L);
        assertEquals("CHECKED_IN", checkedIn.getStatus());
        assertNotNull(checkedIn.getCheckInTime());

        VisitorPass checkedOut = service.checkOut(1L);
        assertEquals("CHECKED_OUT", checkedOut.getStatus());
        assertNotNull(checkedOut.getCheckOutTime());
    }

    @Test
    void createPassThrows503WhenResidentServiceIsUnavailable() {
        CreatePassRequest request = new CreatePassRequest("Kabir", "9000000099", "Visit", 1L);
        when(repository.findByVisitorPhoneAndStatusIn("9000000099", List.of("APPROVED", "CHECKED_IN")))
                .thenReturn(List.of());
        when(residentClient.getById(1L)).thenThrow(new RuntimeException("Connection refused"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.createPass(request));
        assertEquals(503, ex.getStatusCode().value());
        verify(repository, never()).save(any());
        verify(securityAlertClient, never()).createAlert(any());
    }
}
