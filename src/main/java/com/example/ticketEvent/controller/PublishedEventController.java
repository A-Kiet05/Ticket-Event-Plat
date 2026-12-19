package com.example.ticketEvent.controller;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.ticketEvent.domain.dto.GetPublishedEventDetailsResponseDTO;
import com.example.ticketEvent.domain.dto.ListPublishedEventResponseDTO;
import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.mappers.EventMapper;
import com.example.ticketEvent.service.EventService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping(path = "/api/v1/published-events")
@RequiredArgsConstructor
public class PublishedEventController {

    private final EventService eventService;
    private final EventMapper eventMapper;

    @GetMapping
    public ResponseEntity<Page<ListPublishedEventResponseDTO>> listPublishedEvents(Pageable pageable) {
        Page<Event> events = eventService.listPublishedEvents(pageable);
        return ResponseEntity.ok(events.map(eventMapper::toListPublishedEventDto));
    }

    @GetMapping(path = "/{eventId}")
    public ResponseEntity<GetPublishedEventDetailsResponseDTO> getPublishedEventById(@PathVariable UUID eventId) {
        Optional<Event> eventOptional = eventService.getPublishedEventById(eventId);
        return eventOptional
                .map(eventMapper::toGetPublishedEventDetailsResponseDto)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping(path = "/search")
    public ResponseEntity<Page<ListPublishedEventResponseDTO>> searchEvents(
            @RequestParam(required = false) String searchTerm,
            Pageable pageable) {

        Page<Event> events;
        if (null != searchTerm && !searchTerm.trim().isEmpty()) {
            events = eventService.searchEvent(searchTerm, pageable);
        } else {
            events = eventService.listPublishedEvents(pageable);
        }

        return ResponseEntity.ok(events.map(eventMapper::toListPublishedEventDto));
    }

}

