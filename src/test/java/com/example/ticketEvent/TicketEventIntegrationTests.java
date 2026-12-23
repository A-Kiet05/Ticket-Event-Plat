package com.example.ticketEvent;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.example.ticketEvent.domain.dto.ConfirmPaymentRequestDTO;
import com.example.ticketEvent.domain.dto.CreateEventRequestDTO;
import com.example.ticketEvent.domain.dto.CreateTicketTypeRequestDTO;
import com.example.ticketEvent.domain.dto.PurchaseTicketRequestDTO;
import com.example.ticketEvent.domain.dto.TicketValidationRequestDTO;
import com.example.ticketEvent.domain.dto.UpdateEventRequestDTO;
import com.example.ticketEvent.domain.dto.UpdateTicketTypeRequestDTO;
import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.domain.entities.EventStatus;
import com.example.ticketEvent.domain.entities.OrderStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.domain.entities.TicketValidationMethod;
import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.repositories.EventRepository;
import com.example.ticketEvent.repositories.TicketOrderRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

@SpringBootTest
@AutoConfigureMockMvc
class TicketEventIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private TicketOrderRepository ticketOrderRepository;

    @Autowired
    private TicketRepository ticketRepository;

    @Test
    void fullEndToEndHoldPaymentQrAndValidationFlow() throws Exception {
        UUID organizerId = UUID.randomUUID();
        UUID attendeeId = UUID.randomUUID();
        UUID otherAttendeeId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        UUID unassignedStaffId = UUID.randomUUID();

        CreateEventRequestDTO createRequest = new CreateEventRequestDTO(
                "Spring Rock Fest",
                LocalDateTime.now().plusDays(10),
                LocalDateTime.now().plusDays(11),
                "My Dinh Stadium",
                LocalDateTime.now().minusDays(1),
                LocalDateTime.now().plusDays(9),
                EventStatus.PUBLISHED,
                List.of(new CreateTicketTypeRequestDTO("Standard", 250.0, "General admission", 2)));

        // Unauthenticated organizer endpoint should return 401 with ErrorDTO
        mockMvc.perform(post("/api/v1/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Non-organizer JWT should return 403 with ErrorDTO
        mockMvc.perform(post("/api/v1/events")
                .with(jwt().jwt(j -> j
                        .subject(attendeeId.toString())
                        .claim("preferred_username", "buyer_user")
                        .claim("email", "buyer@example.com"))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Organizer creates event
        MvcResult createResult = mockMvc.perform(post("/api/v1/events")
                .with(jwt().jwt(j -> j
                        .subject(organizerId.toString())
                        .claim("preferred_username", "org_user")
                        .claim("email", "org@example.com"))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Spring Rock Fest"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        UUID eventId = UUID.fromString(createdJson.get("id").asText());
        UUID ticketTypeId = UUID.fromString(createdJson.get("ticketTypes").get(0).get("id").asText());

        // Public published events list, detail (without internal totalAvailable), and search work without auth
        mockMvc.perform(get("/api/v1/published-events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());

        mockMvc.perform(get("/api/v1/published-events/{eventId}", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Spring Rock Fest"))
                .andExpect(jsonPath("$.ticketTypes[0].totalAvailable").doesNotExist());

        mockMvc.perform(get("/api/v1/published-events/search").param("searchTerm", "Dinh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Spring Rock Fest"));

        // Invalid UUID returns 400 ErrorDTO
        mockMvc.perform(get("/api/v1/published-events/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Organizer updates event BEFORE any tickets are reserved
        UpdateEventRequestDTO updateRequest = new UpdateEventRequestDTO(
                eventId,
                "Spring Rock Fest 2",
                LocalDateTime.now().plusDays(10),
                LocalDateTime.now().plusDays(11),
                "My Dinh Stadium",
                LocalDateTime.now().minusDays(1),
                LocalDateTime.now().plusDays(9),
                EventStatus.PUBLISHED,
                List.of(new UpdateTicketTypeRequestDTO(ticketTypeId, "Standard Plus", 300.0, "Updated", 2)));

        mockMvc.perform(put("/api/v1/events/{eventId}", eventId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Spring Rock Fest 2"));

        // Organizer cannot reserve tickets without ROLE_ATTENDEE
        mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Unauthenticated purchase returns 401
        mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Attendee reserves 1 ticket -> 201 Created with PENDING order and HELD ticket (no QR yet)
        MvcResult reserveResult = mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j
                        .subject(attendeeId.toString())
                        .claim("preferred_username", "buyer_user")
                        .claim("email", "buyer@example.com"))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId").isNotEmpty())
                .andExpect(jsonPath("$.orderStatus").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(300.0))
                .andExpect(jsonPath("$.holdExpiresAt").isNotEmpty())
                .andExpect(jsonPath("$.quantity").value(1))
                .andExpect(jsonPath("$.tickets", hasSize(1)))
                .andExpect(jsonPath("$.tickets[0].status").value("HELD"))
                .andExpect(jsonPath("$.tickets[0].eventName").value("Spring Rock Fest 2"))
                .andReturn();

        JsonNode reserveJson = objectMapper.readTree(reserveResult.getResponse().getContentAsString());
        UUID orderId = UUID.fromString(reserveJson.get("orderId").asText());
        UUID ticketId = UUID.fromString(reserveJson.get("tickets").get(0).get("id").asText());

        // QR code is NOT available while ticket is HELD (404)
        mockMvc.perform(get("/api/v1/tickets/{ticketId}/qr-codes", ticketId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Quantity > 10 returns 400 validation ErrorDTO
        mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new PurchaseTicketRequestDTO(11))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Only 1 ticket remains out of 2 (1 is HELD) -> requesting quantity=2 fails atomically with 409 Conflict
        mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new PurchaseTicketRequestDTO(2))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Organizer cannot update or delete event while an active HELD reservation exists (409)
        mockMvc.perform(put("/api/v1/events/{eventId}", eventId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty());

        mockMvc.perform(delete("/api/v1/events/{eventId}", eventId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Orders security: unauthenticated (401), non-attendee (403), another attendee cannot access owner's order (404)
        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/orders")
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/orders/{orderId}", orderId)
                .with(jwt().jwt(j -> j
                        .subject(otherAttendeeId.toString())
                        .claim("preferred_username", "other_buyer")
                        .claim("email", "other@example.com"))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").isNotEmpty());

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                .with(jwt().jwt(j -> j.subject(otherAttendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isNotFound());

        // Owner lists & inspects PENDING order
        mockMvc.perform(get("/api/v1/orders")
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].status").value("PENDING"));

        // Simulated failed payment returns 402 Payment Required and keeps order PENDING
        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                .header("Idempotency-Key", "pay-fail-1")
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ConfirmPaymentRequestDTO(false))))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Retry payment with success -> 200 OK, Order PAID, Ticket PURCHASED
        MvcResult payResult = mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                .header("Idempotency-Key", "pay-ok-1")
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ConfirmPaymentRequestDTO(true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.paymentReference").isNotEmpty())
                .andExpect(jsonPath("$.tickets[0].status").value("PURCHASED"))
                .andReturn();

        String paymentRef = objectMapper.readTree(payResult.getResponse().getContentAsString())
                .get("paymentReference").asText();

        // Idempotent replay with same Idempotency-Key returns 200 with identical paymentReference
        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                .header("Idempotency-Key", "pay-ok-1")
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentReference").value(paymentRef));

        // Duplicate payment attempt with a different Idempotency-Key returns 409 Conflict
        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                .header("Idempotency-Key", "pay-ok-2")
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // List & view ticket now show PURCHASED, and QR PNG is downloadable
        mockMvc.perform(get("/api/v1/tickets")
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].ticketStatus").value("PURCHASED"));

        MvcResult qrResult = mockMvc.perform(get("/api/v1/tickets/{ticketId}/qr-codes", ticketId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andReturn();

        // Decode the actual generated PNG image with ZXing to obtain the HMAC-signed QR payload
        String decodedQrPayload = decodeQrPng(qrResult.getResponse().getContentAsByteArray());
        assertNotNull(decodedQrPayload);

        // Validation missing fields returns 400
        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j.subject(staffId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Tampered QR payload returns 400 Bad Request
        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j.subject(staffId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        TicketValidationRequestDTO.forQrPayload(decodedQrPayload + "X"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Unassigned staff cannot validate valid QR payload (403)
        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j
                        .subject(unassignedStaffId.toString())
                        .claim("preferred_username", "other_staff")
                        .claim("email", "other_staff@example.com"))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        TicketValidationRequestDTO.forQrPayload(decodedQrPayload))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Assign staff to event directly
        User staffUser = userRepository.save(User.builder()
                .id(staffId)
                .name("staff_user")
                .email("staff@example.com")
                .build());
        Event eventEntity = eventRepository.findById(eventId).orElseThrow();
        staffUser.getStaffedEvents().add(eventEntity);
        userRepository.save(staffUser);

        // Assigned staff scans signed QR payload -> 1st time VALID, 2nd time INVALID
        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j.subject(staffId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        TicketValidationRequestDTO.forQrPayload(decodedQrPayload))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALID"));

        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j.subject(staffId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        TicketValidationRequestDTO.forQrPayload(decodedQrPayload))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVALID"));

        // Manual validation after QR check-in is also INVALID
        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j.subject(staffId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        new TicketValidationRequestDTO(ticketId, TicketValidationMethod.MANUAL))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVALID"));

        // After VALID check-in, QR image is marked USED so downloading returns 404
        mockMvc.perform(get("/api/v1/tickets/{ticketId}/qr-codes", ticketId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isNotFound());

        // Checked-in ticket cannot be cancelled (409 Conflict)
        mockMvc.perform(post("/api/v1/tickets/{ticketId}/cancel", ticketId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void pendingCancellationPurchasedTicketCancellationAndLazyExpirationFlow() throws Exception {
        UUID organizerId = UUID.randomUUID();
        UUID attendeeId = UUID.randomUUID();

        CreateEventRequestDTO createRequest = new CreateEventRequestDTO(
                "Autumn Jazz Night",
                LocalDateTime.now().plusDays(15),
                LocalDateTime.now().plusDays(16),
                "Opera House",
                LocalDateTime.now().minusDays(1),
                LocalDateTime.now().plusDays(14),
                EventStatus.PUBLISHED,
                List.of(new CreateTicketTypeRequestDTO("Balcony", 120.0, "Upper tier", 2)));

        MvcResult createResult = mockMvc.perform(post("/api/v1/events")
                .with(jwt().jwt(j -> j
                        .subject(organizerId.toString())
                        .claim("preferred_username", "jazz_org")
                        .claim("email", "jazz_org@example.com"))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        UUID eventId = UUID.fromString(createdJson.get("id").asText());
        UUID ticketTypeId = UUID.fromString(createdJson.get("ticketTypes").get(0).get("id").asText());

        // 1) Reserve all 2 seats -> cancel PENDING order -> inventory immediately reclaimed
        MvcResult hold1 = mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j
                        .subject(attendeeId.toString())
                        .claim("preferred_username", "jazz_buyer")
                        .claim("email", "jazz_buyer@example.com"))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new PurchaseTicketRequestDTO(2))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID hold1OrderId = UUID.fromString(
                objectMapper.readTree(hold1.getResponse().getContentAsString()).get("orderId").asText());

        mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", hold1OrderId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.tickets[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$.tickets[1].status").value("CANCELLED"));

        // 2) Reserve 2 seats again -> pay -> cancel 1st ticket (order stays PAID) -> cancel 2nd ticket (order -> CANCELLED)
        MvcResult hold2 = mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new PurchaseTicketRequestDTO(2))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode hold2Json = objectMapper.readTree(hold2.getResponse().getContentAsString());
        UUID hold2OrderId = UUID.fromString(hold2Json.get("orderId").asText());
        UUID ticketA = UUID.fromString(hold2Json.get("tickets").get(0).get("id").asText());
        UUID ticketB = UUID.fromString(hold2Json.get("tickets").get(1).get("id").asText());

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", hold2OrderId)
                .header("Idempotency-Key", "jazz-pay-2")
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        // Bulk cancel on PAID order is rejected (must cancel individual tickets)
        mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", hold2OrderId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isConflict());

        // Cancel 1st ticket -> ticket CANCELLED, QR revoked (404), order remains PAID
        mockMvc.perform(post("/api/v1/tickets/{ticketId}/cancel", ticketA)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(get("/api/v1/tickets/{ticketId}/qr-codes", ticketA)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/orders/{orderId}", hold2OrderId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        // Cancel 2nd ticket -> entire order transitions to CANCELLED
        mockMvc.perform(post("/api/v1/tickets/{ticketId}/cancel", ticketB)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(get("/api/v1/orders/{orderId}", hold2OrderId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // 3) Reserve 1 seat -> force holdExpiresAt into the past -> pay fails 409 AND commits EXPIRED in DB
        MvcResult hold3 = mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode hold3Json = objectMapper.readTree(hold3.getResponse().getContentAsString());
        UUID hold3OrderId = UUID.fromString(hold3Json.get("orderId").asText());
        UUID hold3TicketId = UUID.fromString(hold3Json.get("tickets").get(0).get("id").asText());

        LocalDateTime past = LocalDateTime.now().minusMinutes(1);
        TicketOrder orderEntity = ticketOrderRepository.findById(hold3OrderId).orElseThrow();
        orderEntity.setHoldExpiresAt(past);
        ticketOrderRepository.saveAndFlush(orderEntity);
        Ticket ticketEntity = ticketRepository.findById(hold3TicketId).orElseThrow();
        ticketEntity.setHoldExpiresAt(past);
        ticketRepository.saveAndFlush(ticketEntity);

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", hold3OrderId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Verify EXPIRED was committed despite throwing 409 (noRollbackFor)
        assertEquals(OrderStatus.EXPIRED, ticketOrderRepository.findById(hold3OrderId).orElseThrow().getStatus());
        assertEquals(TicketEventStatus.EXPIRED, ticketRepository.findById(hold3TicketId).orElseThrow().getStatus());

        // With zero active tickets remaining, organizer can update the event (200 OK),
        // while hard-deleting an event with historical order records is safely blocked with 409 Conflict (never 500)
        UpdateEventRequestDTO postExpiryUpdate = new UpdateEventRequestDTO(
                eventId,
                "Autumn Jazz Night Rescheduled",
                LocalDateTime.now().plusDays(15),
                LocalDateTime.now().plusDays(16),
                "Opera House",
                LocalDateTime.now().minusDays(1),
                LocalDateTime.now().plusDays(14),
                EventStatus.PUBLISHED,
                List.of(new UpdateTicketTypeRequestDTO(ticketTypeId, "Balcony", 130.0, "Updated price", 2)));
        mockMvc.perform(put("/api/v1/events/{eventId}", eventId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(postExpiryUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Autumn Jazz Night Rescheduled"));

        mockMvc.perform(delete("/api/v1/events/{eventId}", eventId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // An event with zero orders/tickets can still be deleted cleanly (204)
        MvcResult freshEventResult = mockMvc.perform(post("/api/v1/events")
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID freshEventId = UUID.fromString(
                objectMapper.readTree(freshEventResult.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(delete("/api/v1/events/{eventId}", freshEventId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isNoContent());
    }

    private String decodeQrPng(byte[] pngBytes) throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(pngBytes));
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
        return new QRCodeReader().decode(bitmap).getText();
    }
}
