package com.example.ticketEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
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
import com.example.ticketEvent.domain.entities.OrderStatus;
import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.domain.entities.TicketType;
import com.example.ticketEvent.domain.entities.TicketValidation;
import com.example.ticketEvent.domain.entities.TicketValidationMethod;
import com.example.ticketEvent.domain.entities.TicketValidationStatus;
import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.exceptions.EventNotFoundException;
import com.example.ticketEvent.exceptions.InvalidQrCodeException;
import com.example.ticketEvent.exceptions.QrCodeNotFoundException;
import com.example.ticketEvent.exceptions.TicketLimitExceededException;
import com.example.ticketEvent.exceptions.TicketPurchaseNotAllowedException;
import com.example.ticketEvent.exceptions.TicketSoldOutException;
import com.example.ticketEvent.exceptions.UpdateEventException;
import com.example.ticketEvent.repositories.EventRepository;
import com.example.ticketEvent.repositories.QrCodeRepository;
import com.example.ticketEvent.repositories.TicketOrderRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.TicketTypeRepository;
import com.example.ticketEvent.repositories.TicketValidationRepository;
import com.example.ticketEvent.repositories.UserRepository;
import com.example.ticketEvent.service.QrCodeService;
import com.example.ticketEvent.service.imple.EventServiceImpl;
import com.example.ticketEvent.service.imple.QrCodeServiceImpl;
import com.example.ticketEvent.service.imple.TicketTypeServiceImpl;
import com.example.ticketEvent.service.imple.TicketValidationServiceImple;
import com.example.ticketEvent.ulti.QrCodeSigner;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;

@ExtendWith(MockitoExtension.class)
class TicketEventServiceTests {

    private static final String TEST_QR_SECRET = "unit-test-qr-hmac-secret-key-2026";

    @Mock
    private UserRepository userRepository;
    @Mock
    private EventRepository eventRepository;
    @Mock
    private TicketTypeRepository ticketTypeRepository;
    @Mock
    private TicketRepository ticketRepository;
    @Mock
    private TicketOrderRepository ticketOrderRepository;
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

    private QrCodeSigner qrCodeSigner;
    private TicketValidationServiceImple ticketValidationService;

    @BeforeEach
    void setUp() {
        qrCodeSigner = new QrCodeSigner(TEST_QR_SECRET);
        ticketValidationService = new TicketValidationServiceImple(
                ticketValidationRepository,
                qrCodeRepository,
                ticketRepository,
                eventRepository,
                qrCodeSigner,
                qrCodeService);
    }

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
        when(ticketRepository.existsActiveTicketsForEvent(eq(eventId), any(LocalDateTime.class))).thenReturn(false);

        Event updated = eventService.updateEventByOrganizer(organizerId, eventId, updateReq);
        assertEquals("Concert Updated", updated.getName());
        assertEquals("VIP+", updated.getTicketTypes().get(0).getName());

        // Block update and delete once active (PURCHASED or unexpired HELD) tickets exist
        when(ticketRepository.existsActiveTicketsForEvent(eq(eventId), any(LocalDateTime.class))).thenReturn(true);
        assertThrows(UpdateEventException.class,
                () -> eventService.updateEventByOrganizer(organizerId, eventId, updateReq));
        assertThrows(UpdateEventException.class,
                () -> eventService.deleteEventByOrganizer(organizerId, eventId));

        // Block delete when no active tickets remain but historical orders exist (preserves FK & audit trail)
        when(ticketRepository.existsActiveTicketsForEvent(eq(eventId), any(LocalDateTime.class))).thenReturn(false);
        when(ticketOrderRepository.existsByEventId(eventId)).thenReturn(true);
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
    void reserveTicketsCreatesPendingOrderWithHeldTicketsAndEnforcesLocksAndLimits() {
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
        when(ticketRepository.countActiveTicketsByEventIdAndPurchaserId(eq(eventId), eq(userId), any(LocalDateTime.class)))
                .thenReturn(0);
        when(ticketRepository.countActiveTicketsByTicketTypeId(eq(ticketTypeId), any(LocalDateTime.class)))
                .thenReturn(0);
        when(ticketOrderRepository.save(any(TicketOrder.class))).thenAnswer(inv -> {
            TicketOrder o = inv.getArgument(0);
            o.setId(UUID.randomUUID());
            return o;
        });
        when(ticketRepository.save(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));

        // Atomic multi-ticket hold with deterministic lock order (User -> TicketType), no QR generated yet
        TicketOrder order = ticketTypeService.reserveTickets(userId, eventId, ticketTypeId, 3);
        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(150.0, order.getTotalAmount());
        assertNotNull(order.getHoldExpiresAt());
        assertEquals(3, order.getTickets().size());
        assertEquals(TicketEventStatus.HELD, order.getTickets().get(0).getStatus());
        assertEquals(order.getHoldExpiresAt(), order.getTickets().get(0).getHoldExpiresAt());
        assertEquals(user, order.getTickets().get(0).getPurchaser());
        verify(qrCodeService, never()).generateQrCode(any(Ticket.class));

        InOrder lockOrder = inOrder(userRepository, ticketTypeRepository);
        lockOrder.verify(userRepository).findByIdWithLock(userId);
        lockOrder.verify(ticketTypeRepository).findByIdAndEventIdWithLock(ticketTypeId, eventId);

        // Invalid quantity bounds rejected before touching locks
        assertThrows(IllegalArgumentException.class,
                () -> ticketTypeService.reserveTickets(userId, eventId, ticketTypeId, 0));
        assertThrows(IllegalArgumentException.class,
                () -> ticketTypeService.reserveTickets(userId, eventId, ticketTypeId, 11));

        // Atomic insufficient stock check: 3 already active out of 5 -> requesting 3 fails (not partial)
        when(ticketRepository.countActiveTicketsByTicketTypeId(eq(ticketTypeId), any(LocalDateTime.class)))
                .thenReturn(3);
        assertThrows(TicketSoldOutException.class,
                () -> ticketTypeService.reserveTickets(userId, eventId, ticketTypeId, 3));

        // Per-user max 10 tickets per event check: 8 active + 3 requested > 10
        when(ticketRepository.countActiveTicketsByEventIdAndPurchaserId(eq(eventId), eq(userId), any(LocalDateTime.class)))
                .thenReturn(8);
        assertThrows(TicketLimitExceededException.class,
                () -> ticketTypeService.reserveTickets(userId, eventId, ticketTypeId, 3));

        // Draft event rejected
        publishedEvent.setStatus(EventStatus.DRAFT);
        assertThrows(TicketPurchaseNotAllowedException.class,
                () -> ticketTypeService.reserveTickets(userId, eventId, ticketTypeId, 1));

        // Closed sales window rejected
        publishedEvent.setStatus(EventStatus.PUBLISHED);
        publishedEvent.setSalesEnd(LocalDateTime.now().minusMinutes(5));
        assertThrows(TicketPurchaseNotAllowedException.class,
                () -> ticketTypeService.reserveTickets(userId, eventId, ticketTypeId, 1));
    }

    @Test
    void qrCodeServiceGeneratesHmacSignedPngAndBlocksNonPurchasedDownloads() throws Exception {
        QrCodeServiceImpl impl = new QrCodeServiceImpl(new QRCodeWriter(), qrCodeRepository, qrCodeSigner);
        UUID userId = UUID.randomUUID();
        UUID ticketId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        Event event = Event.builder().id(eventId).build();
        TicketType ticketType = TicketType.builder().id(UUID.randomUUID()).event(event).build();
        Ticket ticket = Ticket.builder()
                .id(ticketId)
                .status(TicketEventStatus.PURCHASED)
                .ticketType(ticketType)
                .build();

        when(qrCodeRepository.saveAndFlush(any(QrCode.class))).thenAnswer(inv -> inv.getArgument(0));
        QrCode generated = impl.generateQrCode(ticket);
        assertNotNull(generated.getValue());
        assertNotNull(generated.getPayload());
        assertEquals(QrCodeStatus.ACTIVE, generated.getStatus());

        // Decoded PNG must contain the exact HMAC-signed payload
        when(qrCodeRepository.findFirstByTicketIdAndTicketPurchaserIdAndStatus(ticketId, userId, QrCodeStatus.ACTIVE))
                .thenReturn(Optional.of(generated));
        byte[] png = impl.getQrCodeImageForTicketAndUser(ticketId, userId);
        assertTrue(png.length > 8);
        assertEquals((byte) 0x89, png[0]);
        assertEquals((byte) 'P', png[1]);
        assertEquals((byte) 'N', png[2]);
        assertEquals((byte) 'G', png[3]);

        BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
        String decodedText = new QRCodeReader()
                .decode(new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(img))))
                .getText();
        assertEquals(generated.getPayload(), decodedText);
        QrCodeSigner.ParsedQrPayload parsed = qrCodeSigner.parseAndVerify(decodedText);
        assertEquals(generated.getId(), parsed.qrCodeId());
        assertEquals(ticketId, parsed.ticketId());
        assertEquals(eventId, parsed.eventId());

        // Cancelled or HELD ticket must NOT serve QR image even if an ACTIVE row was somehow found
        ticket.setStatus(TicketEventStatus.CANCELLED);
        assertThrows(QrCodeNotFoundException.class, () -> impl.getQrCodeImageForTicketAndUser(ticketId, userId));
    }

    @Test
    void ticketValidationVerifiesHmacLocksTicketMarksQrUsedAndRejectsDuplicatesOrTampering() {
        UUID staffId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID ticketId = UUID.randomUUID();
        UUID qrId = UUID.randomUUID();
        Event event = Event.builder().id(eventId).build();
        TicketType ticketType = TicketType.builder().id(UUID.randomUUID()).event(event).build();
        Ticket ticket = Ticket.builder()
                .id(ticketId)
                .status(TicketEventStatus.PURCHASED)
                .ticketType(ticketType)
                .build();
        String signedPayload = qrCodeSigner.sign(qrId, ticketId, eventId);
        QrCode qrCode = QrCode.builder()
                .id(qrId)
                .status(QrCodeStatus.ACTIVE)
                .payload(signedPayload)
                .ticket(ticket)
                .build();

        // Tampered payload rejected immediately before touching DB
        assertThrows(InvalidQrCodeException.class,
                () -> ticketValidationService.verifyByQrPayload(staffId, signedPayload + "tampered"));

        when(ticketRepository.findByIdWithLock(ticketId)).thenReturn(Optional.of(ticket));

        // Unassigned staff is denied
        when(eventRepository.existsByIdAndStaffMembersId(eventId, staffId)).thenReturn(false);
        assertThrows(AccessDeniedException.class,
                () -> ticketValidationService.verifyByQrPayload(staffId, signedPayload));

        // Assigned staff validates 1st scan VALID -> QR marked USED
        when(eventRepository.existsByIdAndStaffMembersId(eventId, staffId)).thenReturn(true);
        when(qrCodeRepository.findByIdAndTicketId(qrId, ticketId)).thenReturn(Optional.of(qrCode));
        when(ticketValidationRepository.existsByTicketIdAndStatus(ticketId, TicketValidationStatus.VALID))
                .thenReturn(false);
        when(ticketValidationRepository.save(any(TicketValidation.class))).thenAnswer(inv -> inv.getArgument(0));

        TicketValidation first = ticketValidationService.verifyByQrPayload(staffId, signedPayload);
        assertEquals(TicketValidationStatus.VALID, first.getStatus());
        assertEquals(TicketValidationMethod.QR_CODE, first.getValidationMethod());
        assertEquals(QrCodeStatus.USED, qrCode.getStatus());
        verify(qrCodeService).invalidateActiveQrCodes(ticketId, QrCodeStatus.USED);

        // 2nd scan on already-used QR returns INVALID
        when(ticketValidationRepository.existsByTicketIdAndStatus(ticketId, TicketValidationStatus.VALID))
                .thenReturn(true);
        TicketValidation second = ticketValidationService.verifyByQrPayload(staffId, signedPayload);
        assertEquals(TicketValidationStatus.INVALID, second.getStatus());

        // Cancelled ticket is always INVALID even without prior validations
        qrCode.setStatus(QrCodeStatus.ACTIVE);
        ticket.setStatus(TicketEventStatus.CANCELLED);
        when(ticketValidationRepository.existsByTicketIdAndStatus(ticketId, TicketValidationStatus.VALID))
                .thenReturn(false);
        TicketValidation cancelledScan = ticketValidationService.verifyByQrPayload(staffId, signedPayload);
        assertEquals(TicketValidationStatus.INVALID, cancelledScan.getStatus());
    }
}
