package pl.io.backend.reservation.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pl.io.backend.reservation.adapter.external.CalendarPort;
import pl.io.backend.reservation.adapter.external.EventPort;
import pl.io.backend.reservation.adapter.external.NotificationPort;
import pl.io.backend.reservation.domain.Registration;
import pl.io.backend.reservation.domain.RegistrationStatus;
import pl.io.backend.reservation.dto.RegistrationResponse;
import pl.io.backend.reservation.exception.AlreadyRegisteredException;
import pl.io.backend.reservation.exception.EventNotAvailableException;
import pl.io.backend.reservation.repository.RegistrationRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class RegistrationManagerRegistrationTest {
    @Mock
    private RegistrationRepository registrationRepository;

    @Mock
    private EventPort eventPort;

    @Mock
    private CalendarPort calendarPort;

    @Mock
    private NotificationPort notificationPort;

    @Mock
    private WaitingListManager waitingListManager;

    @InjectMocks
    private RegistrationManager registrationManager;

    private UUID userId;
    private UUID eventId;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        eventId = UUID.randomUUID();
    }

    @Test
    void shouldRegisterParticipantOnMainListWhenSlotsAvailable() {
        when(eventPort.isRegistrationOpen(eventId)).thenReturn(true);
        when(registrationRepository.findActiveByEventAndUser(eventId, userId)).thenReturn(Optional.empty());
        when(registrationRepository.countByEventIdAndStatus(eventId, RegistrationStatus.MAIN_LIST)).thenReturn(5L);
        when(eventPort.getParticipantLimit(eventId)).thenReturn(50);
        when(registrationRepository.save(any(Registration.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RegistrationResponse response = registrationManager.registerParticipant(userId, eventId);

        assertEquals(RegistrationStatus.MAIN_LIST, response.status());
        assertNull(response.queuePosition());
        assertEquals(userId, response.userId());
        assertEquals(eventId, response.eventId());

        verify(calendarPort).addScheduleEntry(userId, eventId);
    }

    @Test
    void shouldRegisterParticipantOnWaitingListWhenEventIsFull() {
        when(eventPort.isRegistrationOpen(eventId)).thenReturn(true);
        when(registrationRepository.findActiveByEventAndUser(eventId, userId)).thenReturn(Optional.empty());
        when(registrationRepository.countByEventIdAndStatus(eventId, RegistrationStatus.MAIN_LIST)).thenReturn(50L);
        when(eventPort.getParticipantLimit(eventId)).thenReturn(50);

        Registration waitingReg = new Registration(userId, eventId, RegistrationStatus.WAITING_LIST);

        when(waitingListManager.addToWaitingList(userId, eventId)).thenReturn(waitingReg);
        when(waitingListManager.getQueuePosition(waitingReg)).thenReturn(3);

        RegistrationResponse response = registrationManager.registerParticipant(userId, eventId);

        assertEquals(RegistrationStatus.WAITING_LIST, response.status());
        assertEquals(3, response.queuePosition());

        verify(calendarPort, never()).addScheduleEntry(any(), any());
    }

    @Test
    void shouldThrowAlreadyRegisteredExceptionWhenActiveRegistrationExists() {
        Registration existing = new Registration(userId, eventId, RegistrationStatus.MAIN_LIST);
        when(eventPort.isRegistrationOpen(eventId)).thenReturn(true);
        when(registrationRepository.findActiveByEventAndUser(eventId, userId)).thenReturn(Optional.of(existing));

        assertThrows(AlreadyRegisteredException.class, () -> registrationManager.registerParticipant(userId, eventId));

        verify(registrationRepository, never()).save(any());
        verifyNoInteractions(calendarPort);
    }

    @Test
    void shouldThrowEventNotAvailableExceptionWhenRegistrationIsClosed() {
        when(eventPort.isRegistrationOpen(eventId)).thenReturn(false);

        assertThrows(EventNotAvailableException.class, () -> registrationManager.registerParticipant(userId, eventId));

        verifyNoInteractions(registrationRepository);
        verifyNoInteractions(calendarPort);
    }

    @Test
    void shouldReturnOnlyActiveParticipantRegistrations() {
        Registration mainReg = new Registration(userId, UUID.randomUUID(), RegistrationStatus.MAIN_LIST);
        Registration cancelledReg = new Registration(userId, UUID.randomUUID(), RegistrationStatus.CANCELLED);

        when(registrationRepository.findAllByUserId(userId)).thenReturn(List.of(mainReg, cancelledReg));

        List<RegistrationResponse> result = registrationManager.getParticipantRegistrations(userId);

        assertEquals(1, result.size());
        assertEquals(RegistrationStatus.MAIN_LIST, result.getFirst().status());
    }
}
