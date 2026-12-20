package com.example.ticketEvent;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.example.ticketEvent.domain.dto.CreateEventRequestDTO;
import com.example.ticketEvent.domain.dto.CreateTicketTypeRequestDTO;
import com.example.ticketEvent.domain.dto.PurchaseTicketRequestDTO;
import com.example.ticketEvent.domain.dto.TicketValidationRequestDTO;
import com.example.ticketEvent.domain.dto.UpdateEventRequestDTO;
import com.example.ticketEvent.domain.dto.UpdateTicketTypeRequestDTO;
import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.domain.entities.EventStatus;
import com.example.ticketEvent.domain.entities.TicketValidationMethod;
import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.repositories.EventRepository;
import com.example.ticketEvent.repositories.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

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

    @Test
    void fullEndToEndEventPurchaseTicketAndValidationFlow() throws Exception {
        UUID organizerId = UUID.randomUUID();
        UUID attendeeId = UUID.randomUUID();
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
                .andExpect(jsonPath("$.content", hasSize(1)));

        mockMvc.perform(get("/api/v1/published-events/{eventId}", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Spring Rock Fest"))
                .andExpect(jsonPath("$.ticketTypes[0].totalAvailable").doesNotExist());

        mockMvc.perform(get("/api/v1/published-events/search").param("searchTerm", "Dinh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].name").value("Spring Rock Fest"));

        // Invalid UUID returns 400 ErrorDTO
        mockMvc.perform(get("/api/v1/published-events/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Organizer gets event by ID & updates event BEFORE any tickets are purchased
        mockMvc.perform(get("/api/v1/events/{eventId}", eventId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketTypes", hasSize(1)));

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

        // Organizer cannot purchase tickets without ROLE_ATTENDEE
        mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Unauthenticated purchase returns 401
        mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Attendee purchases 1 ticket with empty body (defaults to quantity=1) -> 201 Created
        MvcResult purchaseResult = mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j
                        .subject(attendeeId.toString())
                        .claim("preferred_username", "buyer_user")
                        .claim("email", "buyer@example.com"))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(1))
                .andExpect(jsonPath("$.tickets", hasSize(1)))
                .andExpect(jsonPath("$.tickets[0].status").value("PURCHASED"))
                .andExpect(jsonPath("$.tickets[0].eventName").value("Spring Rock Fest 2"))
                .andReturn();

        UUID ticketId = UUID.fromString(objectMapper.readTree(purchaseResult.getResponse().getContentAsString())
                .get("tickets").get(0).get("id").asText());

        // Quantity > 10 returns 400 validation ErrorDTO
        mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new PurchaseTicketRequestDTO(11))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Only 1 ticket remains out of 2 -> requesting quantity=2 must fail atomically with 409 Conflict
        mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", eventId, ticketTypeId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new PurchaseTicketRequestDTO(2))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Mismatched eventId & ticketTypeId returns 404
        mockMvc.perform(post("/api/v1/published-events/{eventId}/ticket-types/{ticketTypeId}/purchase", UUID.randomUUID(), ticketTypeId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Once tickets are purchased, updating or deleting the event is blocked (409 Conflict)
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

        // List tickets for attendee (plural /api/v1/tickets)
        mockMvc.perform(get("/api/v1/tickets")
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].ticketStatus").value("PURCHASED"));

        // Non-attendee cannot access /api/v1/tickets
        mockMvc.perform(get("/api/v1/tickets")
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isForbidden());

        // Get ticket details & QR code PNG
        mockMvc.perform(get("/api/v1/tickets/{ticketId}", ticketId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventName").value("Spring Rock Fest 2"));

        mockMvc.perform(get("/api/v1/tickets/{ticketId}/qr-codes", ticketId)
                .with(jwt().jwt(j -> j.subject(attendeeId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));

        // Ticket validation DTO error check (missing body fields -> 400)
        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j.subject(staffId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        TicketValidationRequestDTO validationReq = new TicketValidationRequestDTO(ticketId, TicketValidationMethod.MANUAL);

        // Unassigned staff cannot validate ticket for this event (403)
        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j
                        .subject(unassignedStaffId.toString())
                        .claim("preferred_username", "other_staff")
                        .claim("email", "other@example.com"))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(validationReq)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Assign staff to event directly (Staff assignment CRUD API is scheduled for Round 3)
        User staffUser = userRepository.save(User.builder()
                .id(staffId)
                .name("staff_user")
                .email("staff@example.com")
                .build());
        Event eventEntity = eventRepository.findById(eventId).orElseThrow();
        staffUser.getStaffedEvents().add(eventEntity);
        userRepository.save(staffUser);

        // Assigned staff manual validation (1st time VALID, 2nd time INVALID)
        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j.subject(staffId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(validationReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALID"));

        mockMvc.perform(post("/api/v1/ticket-validations")
                .with(jwt().jwt(j -> j.subject(staffId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(validationReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVALID"));

        // Event without any sold tickets can be deleted by its organizer (204)
        MvcResult secondCreate = mockMvc.perform(post("/api/v1/events")
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID deletableEventId = UUID.fromString(
                objectMapper.readTree(secondCreate.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(delete("/api/v1/events/{eventId}", deletableEventId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isNoContent());

        // Deleting already-deleted event returns 404
        mockMvc.perform(delete("/api/v1/events/{eventId}", deletableEventId)
                .with(jwt().jwt(j -> j.subject(organizerId.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").isNotEmpty());
    }
}
