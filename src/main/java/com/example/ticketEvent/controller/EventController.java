package com.example.ticketEvent.controller;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.ticketEvent.domain.CreateEventRequest;
import com.example.ticketEvent.domain.UpdateEventRequest;
import com.example.ticketEvent.domain.dto.CreateEventRequestDTO;
import com.example.ticketEvent.domain.dto.CreateEventResponseDTO;
import com.example.ticketEvent.domain.dto.EventDetailsResponseDTO;
import com.example.ticketEvent.domain.dto.ListEventResponseDTO;
import com.example.ticketEvent.domain.dto.UpdateEventRequestDTO;
import com.example.ticketEvent.domain.dto.UpdateEventResponseDTO;
import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.mappers.EventMapper;
import com.example.ticketEvent.service.EventService;
import com.example.ticketEvent.ulti.JwtUtil;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping(path = "/api/v1/events")
@RequiredArgsConstructor
public class EventController {

    private final EventMapper eventMapper;
    private final EventService eventService;

    @PostMapping
    public ResponseEntity<CreateEventResponseDTO> createEvent(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateEventRequestDTO createEventRequestDto) {

        CreateEventRequest createEventRequest = eventMapper.fromDto(createEventRequestDto);
        UUID userId = JwtUtil.parseUserId(jwt);

        Event createdEvent = eventService.createEvent(userId, createEventRequest);
        CreateEventResponseDTO createEventResponseDto = eventMapper.toDto(createdEvent);
        return new ResponseEntity<>(createEventResponseDto, HttpStatus.CREATED);
    }

    @GetMapping
    public ResponseEntity<Page<ListEventResponseDTO>> getEvent(
            @AuthenticationPrincipal Jwt jwt,
            Pageable pageable) {
        UUID organizerId = JwtUtil.parseUserId(jwt);
        Page<Event> events = eventService.listEventByOrganizerId(organizerId, pageable);
        return ResponseEntity.ok(events.map(eventMapper::toListEventDto));
    }

    @GetMapping(path = "/{eventId}")
    public ResponseEntity<EventDetailsResponseDTO> getEventById(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID eventId) {

        UUID organizerId = JwtUtil.parseUserId(jwt);
        return eventService.getEventById(organizerId, eventId)
                .map(eventMapper::toEventDetailsResponseDto)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping(path = "/{eventId}")
    public ResponseEntity<UpdateEventResponseDTO> updateEvent(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID eventId,
            @Valid @RequestBody UpdateEventRequestDTO updateEventRequestDto) {
        UUID organizerId = JwtUtil.parseUserId(jwt);
        UpdateEventRequest updateEventRequest = eventMapper.fromDto(updateEventRequestDto);
        Event updatedEvent = eventService.updateEventByOrganizer(organizerId, eventId, updateEventRequest);
        UpdateEventResponseDTO updateEventResponseDto = eventMapper.toUpdateEventResponseDto(updatedEvent);
        return ResponseEntity.ok(updateEventResponseDto);
    }

    @DeleteMapping(path = "/{eventId}")
    public ResponseEntity<Void> deleteEvent(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID eventId) {
        UUID organizerId = JwtUtil.parseUserId(jwt);
        eventService.deleteEventByOrganizer(organizerId, eventId);
        return ResponseEntity.noContent().build();
    }

}

