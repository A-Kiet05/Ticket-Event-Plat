package com.example.ticketEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.mockito.InOrder;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import com.example.ticketEvent.config.JwtAuthenticationConverter;
import com.example.ticketEvent.domain.CreateEventRequest;
import com.example.ticketEvent.domain.CreateTicketTypeRequest;
import com.example.ticketEvent.domain.UpdateEventRequest;
import com.example.ticketEvent.domain.UpdateTicketTypeRequest;
import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.domain.entities.EventStatus;
import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketType;
import com.example.ticketEvent.domain.entities.TicketValidation;
import com.example.ticketEvent.domain.entities.TicketValidationMethod;
import com.example.ticketEvent.domain.entities.TicketValidationStatus;
import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.exceptions.EventNotFoundException;
import com.example.ticketEvent.exceptions.TicketLimitExceededException;
import com.example.ticketEvent.exceptions.TicketPurchaseNotAllowedException;
import com.example.ticketEvent.exceptions.TicketSoldOutException;
import com.example.ticketEvent.exceptions.UpdateEventException;
import com.example.ticketEvent.repositories.EventRepository;
import com.example.ticketEvent.repositories.QrCodeRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.TicketTypeRepository;
import com.example.ticketEvent.repositories.TicketValidationRepository;
import com.example.ticketEvent.repositories.UserRepository;
import com.example.ticketEvent.service.QrCodeService;
import com.example.ticketEvent.service.imple.EventServiceImpl;
import com.example.ticketEvent.service.imple.QrCodeServiceImpl;
import com.example.ticketEvent.service.imple.TicketTypeServiceImpl;
import com.example.ticketEvent.service.imple.TicketValidationServiceImple;
import com.google.zxing.qrcode.QRCodeWriter;

@ExtendWith(MockitoExtension.class)
class TicketEventServiceTests {

    @Mock
    private UserRepository userRepository;
    @Mock
    private EventRepository eventRepository;
    @Mock
    private TicketTypeRepository ticketTypeRepository;
    @Mock
    private TicketRepository ticketRepository;
    @Mock
    private QrCodeRepository qrCodeRepository;
    @Mock
    private TicketValidationRepository ticketValidationRepository;
    @Mock
    private QrCodeService qrCodeService;

    @InjectMocks
    private EventServiceImpl eventService;

    @InjectMocks
    private TicketTypeServiceImpl ticketTypeService;

    @InjectMocks
    private TicketValidationServiceImple ticketValidationService;

    @Test
    void jwtAuthenticationConverterExtractsRolePrefixAuthorities() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        Jwt jwt = new Jwt(
                "token-value",
                Instant.now(),
                Instant.now().plusSeconds(300),
                Map.of("alg", "none"),
                Map.of(
                        "sub", UUID.randomUUID().toString(),
                        "realm_access", Map.of("roles", List.of("ROLE_ATTENDEE", "default-roles"))));

        JwtAuthenticationToken token = converter.convert(jwt);
        assertEquals(1, token.getAuthorities().size());
        assertEquals("ROLE_ATTENDEE", token.getAuthorities().iterator().next().getAuthority());
    }

    @Test
    void createAndUpdateEventSuccessAndRejectInvalidScheduleOrActiveTickets() {
        UUID organizerId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID ticketTypeId = UUID.randomUUID();
        User organizer = User.builder().id(organizerId).name("org").email("org@test.com").build();

        CreateEventRequest invalidDates = new CreateEventRequest(
                "Bad Dates",
                LocalDateTime.now().plusDays(5),
                LocalDateTime.now().plusDays(2),
                "Hanoi",
                LocalDateTime.now(),
                LocalDateTime.now().plusDays(1),
                EventStatus.DRAFT,
                organizer,
                List.of(new CreateTicketTypeRequest("VIP", 100.0, "Front row", 50)));
        assertThrows(IllegalArgumentException.class, () -> eventService.createEvent(organizerId, invalidDates));

        CreateEventRequest createReq = new CreateEventRequest(
                "Concert",
                LocalDateTime.now().plusDays(2),
                LocalDateTime.now().plusDays(3),
                "Hanoi",
                LocalDateTime.now(),
                LocalDateTime.now().plusDays(2),
                EventStatus.DRAFT,
                organizer,
                List.of(new CreateTicketTypeRequest("VIP", 100.0, "Front row", 50)));

        when(userRepository.findById(organizerId)).thenReturn(Optional.of(organizer));
        when(eventRepository.save(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));

        Event created = eventService.createEvent(organizerId, createReq);
        assertEquals("Concert", created.getName());
        assertEquals(1, created.getTicketTypes().size());

        TicketType existingTt = TicketType.builder()
                .id(ticketTypeId)
                .name("VIP")
                .price(100.0)
                .totalAvailable(50)
                .build();
        Event existing = Event.builder()
                .id(eventId)
                .name("Concert")
                .organizer(organizer)
                .ticketTypes(new ArrayList<>(List.of(existingTt)))
                .build();

        UpdateEventRequest updateReq = new UpdateEventRequest(
                eventId,
                "Concert Updated",
                LocalDateTime.now().plusDays(2),
                LocalDateTime.now().plusDays(3),
                "Saigon",
                LocalDateTime.now(),
                LocalDateTime.now().plusDays(2),
                EventStatus.PUBLISHED,
                organizer,
                List.of(new UpdateTicketTypeRequest(ticketTypeId, "VIP+", 150.0, "Updated", 40)));

        when(eventRepository.findByIdAndOrganizerId(eventId, organizerId)).thenReturn(Optional.of(existing));
        when(ticketRepository.existsByTicketTypeEventIdAndStatusIn(eq(eventId), any(Collection.class))).thenReturn(false);

        Event updated = eventService.updateEventByOrganizer(organizerId, eventId, updateReq);
        assertEquals("Concert Updated", updated.getName());
        assertEquals("VIP+", updated.getTicketTypes().get(0).getName());

        // Block update and delete once active tickets exist
        when(ticketRepository.existsByTicketTypeEventIdAndStatusIn(eq(eventId), any(Collection.class))).thenReturn(true);
        assertThrows(UpdateEventException.class,
                () -> eventService.updateEventByOrganizer(organizerId, eventId, updateReq));
        assertThrows(UpdateEventException.class,
                () -> eventService.deleteEventByOrganizer(organizerId, eventId));

        // Missing event on delete throws EventNotFoundException (404)
        UUID missingEventId = UUID.randomUUID();
        when(eventRepository.findByIdAndOrganizerId(missingEventId, organizerId)).thenReturn(Optional.empty());
        assertThrows(EventNotFoundException.class,
                () -> eventService.deleteEventByOrganizer(organizerId, missingEventId));

        UpdateEventRequest mismatchedReq = new UpdateEventRequest();
        mismatchedReq.setId(UUID.randomUUID());
        assertThrows(UpdateEventException.class,
                () -> eventService.updateEventByOrganizer(organizerId, eventId, mismatchedReq));

        UpdateEventRequest nullIdReq = new UpdateEventRequest();
        assertThrows(UpdateEventException.class,
                () -> eventService.updateEventByOrganizer(organizerId, eventId, nullIdReq));
    }

    @Test
    void purchaseTicketEnforcesPublishedWindowLimitAndInventory() {
        UUID userId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID ticketTypeId = UUID.randomUUID();
        User user = User.builder().id(userId).name("buyer").email("buyer@test.com").build();
        Event publishedEvent = Event.builder()
                .id(eventId)
                .status(EventStatus.PUBLISHED)
                .salesStart(LocalDateTime.now().minusHours(1))
                .salesEnd(LocalDateTime.now().plusHours(2))
                .build();
        TicketType ticketType = TicketType.builder()
                .id(ticketTypeId)
                .event(publishedEvent)
                .name("GA")
                .price(50.0)
                .totalAvailable(5)
                .build();

        when(userRepository.findByIdWithLock(userId)).thenReturn(Optional.of(user));
        when(ticketTypeRepository.findByIdAndEventIdWithLock(ticketTypeId, eventId)).thenReturn(Optional.of(ticketType));
        when(ticketRepository.countByTicketTypeEventIdAndPurchaserIdAndStatusIn(eq(eventId), eq(userId), any(Collection.class)))
                .thenReturn(0);
        when(ticketRepository.countByTicketTypeIdAndStatusIn(eq(ticketTypeId), any(Collection.class))).thenReturn(0);
        when(ticketRepository.save(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));

        // Atomic multi-ticket purchase with deterministic lock order (User -> TicketType)
        List<Ticket> batch = ticketTypeService.purchaseTickets(userId, eventId, ticketTypeId, 3);
        assertEquals(3, batch.size());
        assertEquals(TicketEventStatus.PURCHASED, batch.get(0).getStatus());
        assertEquals(user, batch.get(0).getPurchaser());
        verify(qrCodeService, times(3)).generateQrCode(any(Ticket.class));

        InOrder lockOrder = inOrder(userRepository, ticketTypeRepository);
        lockOrder.verify(userRepository).findByIdWithLock(userId);
        lockOrder.verify(ticketTypeRepository).findByIdAndEventIdWithLock(ticketTypeId, eventId);

        // Invalid quantity bounds rejected before touching locks
        assertThrows(IllegalArgumentException.class, () -> ticketTypeService.purchaseTickets(userId, eventId, ticketTypeId, 0));
        assertThrows(IllegalArgumentException.class, () -> ticketTypeService.purchaseTickets(userId, eventId, ticketTypeId, 11));

        // Atomic insufficient stock check: 3 already sold out of 5 -> requesting 3 fails (not partial)
        when(ticketRepository.countByTicketTypeIdAndStatusIn(eq(ticketTypeId), any(Collection.class))).thenReturn(3);
        assertThrows(TicketSoldOutException.class, () -> ticketTypeService.purchaseTickets(userId, eventId, ticketTypeId, 3));

        // Per-user max 10 tickets per event check: 8 active + 3 requested > 10
        when(ticketRepository.countByTicketTypeEventIdAndPurchaserIdAndStatusIn(eq(eventId), eq(userId), any(Collection.class)))
                .thenReturn(8);
        assertThrows(TicketLimitExceededException.class,
                () -> ticketTypeService.purchaseTickets(userId, eventId, ticketTypeId, 3));

        // Draft event rejected
        publishedEvent.setStatus(EventStatus.DRAFT);
        assertThrows(TicketPurchaseNotAllowedException.class,
                () -> ticketTypeService.purchaseTicket(userId, eventId, ticketTypeId));

        // Closed sales window rejected
        publishedEvent.setStatus(EventStatus.PUBLISHED);
        publishedEvent.setSalesEnd(LocalDateTime.now().minusMinutes(5));
        assertThrows(TicketPurchaseNotAllowedException.class,
                () -> ticketTypeService.purchaseTicket(userId, eventId, ticketTypeId));
    }

    @Test
    void qrCodeServiceGeneratesAndDecodesPng() {
        QrCodeServiceImpl impl = new QrCodeServiceImpl(new QRCodeWriter(), qrCodeRepository);
        UUID userId = UUID.randomUUID();
        UUID ticketId = UUID.randomUUID();
        Ticket ticket = Ticket.builder().id(ticketId).build();

        when(qrCodeRepository.saveAndFlush(any(QrCode.class))).thenAnswer(inv -> inv.getArgument(0));
        QrCode generated = impl.generateQrCode(ticket);
        assertNotNull(generated.getValue());
        assertEquals(QrCodeStatus.ACTIVE, generated.getStatus());

        when(qrCodeRepository.findByTicketIdAndTicketPurchaserId(ticketId, userId)).thenReturn(Optional.of(generated));
        byte[] png = impl.getQrCodeImageForTicketAndUser(ticketId, userId);
        assertTrue(png.length > 8);
        // PNG magic header: 0x89 0x50 0x4E 0x47
        assertEquals((byte) 0x89, png[0]);
        assertEquals((byte) 'P', png[1]);
        assertEquals((byte) 'N', png[2]);
        assertEquals((byte) 'G', png[3]);
    }

    @Test
    void ticketValidationChecksStaffAssignmentTicketStatusAndDuplicates() {
        UUID staffId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID qrId = UUID.randomUUID();
        Event event = Event.builder().id(eventId).build();
        TicketType ticketType = TicketType.builder().id(UUID.randomUUID()).event(event).build();
        Ticket ticket = Ticket.builder()
                .id(UUID.randomUUID())
                .status(TicketEventStatus.PURCHASED)
                .ticketType(ticketType)
                .validations(new ArrayList<>())
                .build();
        QrCode qrCode = QrCode.builder().id(qrId).status(QrCodeStatus.ACTIVE).ticket(ticket).build();

        when(qrCodeRepository.findByIdAndStatus(qrId, QrCodeStatus.ACTIVE)).thenReturn(Optional.of(qrCode));

        // Unassigned staff is denied
        when(eventRepository.existsByIdAndStaffMembersId(eventId, staffId)).thenReturn(false);
        assertThrows(AccessDeniedException.class, () -> ticketValidationService.verifyByQrCodeId(staffId, qrId));

        // Assigned staff validates 1st scan VALID, 2nd scan INVALID
        when(eventRepository.existsByIdAndStaffMembersId(eventId, staffId)).thenReturn(true);
        when(ticketValidationRepository.save(any(TicketValidation.class))).thenAnswer(inv -> inv.getArgument(0));

        TicketValidation first = ticketValidationService.verifyByQrCodeId(staffId, qrId);
        assertEquals(TicketValidationStatus.VALID, first.getStatus());
        assertEquals(TicketValidationMethod.QR_CODE, first.getValidationMethod());

        ticket.getValidations().add(first);
        TicketValidation second = ticketValidationService.verifyByQrCodeId(staffId, qrId);
        assertEquals(TicketValidationStatus.INVALID, second.getStatus());

        // Cancelled ticket is always INVALID even without prior validations
        ticket.getValidations().clear();
        ticket.setStatus(TicketEventStatus.CANCELLED);
        TicketValidation cancelledScan = ticketValidationService.verifyByQrCodeId(staffId, qrId);
        assertEquals(TicketValidationStatus.INVALID, cancelledScan.getStatus());
    }
}
