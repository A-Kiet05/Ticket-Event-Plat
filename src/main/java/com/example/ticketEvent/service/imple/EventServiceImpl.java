package com.example.ticketEvent.service.imple;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.ticketEvent.domain.CreateEventRequest;
import com.example.ticketEvent.domain.UpdateEventRequest;
import com.example.ticketEvent.domain.UpdateTicketTypeRequest;
import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.domain.entities.EventStatus;
import com.example.ticketEvent.domain.entities.TicketType;
import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.exceptions.EventNotFoundException;
import com.example.ticketEvent.exceptions.TicketTypeNotFoundException;
import com.example.ticketEvent.exceptions.UpdateEventException;
import com.example.ticketEvent.exceptions.UserNotFoundException;
import com.example.ticketEvent.repositories.EventRepository;
import com.example.ticketEvent.repositories.TicketOrderRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.UserRepository;
import com.example.ticketEvent.service.EventService;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Service
public class EventServiceImpl implements EventService {

    private final UserRepository userRepository;
    private final EventRepository eventRepository;
    private final TicketRepository ticketRepository;
    private final TicketOrderRepository ticketOrderRepository;

    @Override
    @Transactional
    public Event createEvent(UUID organizerId, CreateEventRequest eventRequest) {
        validateEventSchedule(
                eventRequest.getStart(),
                eventRequest.getEnd(),
                eventRequest.getSalesStart(),
                eventRequest.getSalesEnd());

        User organizer = userRepository.findById(organizerId).orElseThrow(() -> new UserNotFoundException(
                String.format("User with the ID '%s' not found", organizerId)));

        Event eventCreate = new Event();

        List<TicketType> ticketTypeCreatedList = eventRequest.getTicketTypes().stream().map(ticketType -> {
            TicketType ticketTypeCreate = new TicketType();
            ticketTypeCreate.setName(ticketType.getName());
            ticketTypeCreate.setPrice(ticketType.getPrice());
            ticketTypeCreate.setTotalAvailable(ticketType.getTotalAvailable());
            ticketTypeCreate.setDescription(ticketType.getDescription());
            ticketTypeCreate.setEvent(eventCreate);
            return ticketTypeCreate;
        }).collect(Collectors.toList());

        eventCreate.setName(eventRequest.getName());
        eventCreate.setOrganizer(organizer);
        eventCreate.setStart(eventRequest.getStart());
        eventCreate.setEnd(eventRequest.getEnd());
        eventCreate.setVenue(eventRequest.getVenue());
        eventCreate.setSalesStart(eventRequest.getSalesStart());
        eventCreate.setSalesEnd(eventRequest.getSalesEnd());
        eventCreate.setStatus(eventRequest.getStatus());
        eventCreate.setTicketTypes(ticketTypeCreatedList);

        return eventRepository.save(eventCreate);
    }

    @Override
    public Page<Event> listEventByOrganizerId(UUID organizerId, Pageable pageable) {
        return eventRepository.findByOrganizerId(organizerId, pageable);
    }

    @Override
    public Optional<Event> getEventById(UUID organizerId, UUID id) {
        return eventRepository.findByIdAndOrganizerId(id, organizerId);
    }

    @Override
    @Transactional
    public Event updateEventByOrganizer(UUID organizerId, UUID id, UpdateEventRequest updateEventRequest) {
        if (updateEventRequest.getId() == null) {
            throw new UpdateEventException("Event ID in request body is required");
        }

        if (!updateEventRequest.getId().equals(id)) {
            throw new UpdateEventException("Event ID in request does not match the path ID");
        }

        validateEventSchedule(
                updateEventRequest.getStart(),
                updateEventRequest.getEnd(),
                updateEventRequest.getSalesStart(),
                updateEventRequest.getSalesEnd());

        Event existingEvent = eventRepository.findByIdAndOrganizerId(id, organizerId)
                .orElseThrow(() -> new EventNotFoundException(
                        String.format("Event with id '%s' not found", id)));

        // Block any modification once at least one PURCHASED or unexpired HELD ticket exists for this event
        if (ticketRepository.existsActiveTicketsForEvent(id, LocalDateTime.now())) {
            throw new UpdateEventException("Cannot update an event that already has active tickets");
        }

        existingEvent.setName(updateEventRequest.getName());
        existingEvent.setStart(updateEventRequest.getStart());
        existingEvent.setEnd(updateEventRequest.getEnd());
        existingEvent.setVenue(updateEventRequest.getVenue());
        existingEvent.setSalesStart(updateEventRequest.getSalesStart());
        existingEvent.setSalesEnd(updateEventRequest.getSalesEnd());
        existingEvent.setStatus(updateEventRequest.getStatus());

        Map<UUID, TicketType> existingById = existingEvent.getTicketTypes().stream()
                .collect(Collectors.toMap(TicketType::getId, Function.identity()));

        Set<UUID> seenRequestIds = new HashSet<>();
        for (UpdateTicketTypeRequest ticketTypeRequest : updateEventRequest.getTicketTypes()) {
            UUID ticketTypeId = ticketTypeRequest.getId();
            if (!seenRequestIds.add(ticketTypeId)) {
                throw new UpdateEventException(
                        String.format("Duplicate ticket type ID '%s' in request", ticketTypeId));
            }

            TicketType existingTicketType = existingById.get(ticketTypeId);
            if (existingTicketType == null) {
                throw new TicketTypeNotFoundException(
                        String.format("Ticket type with id '%s' not found in event '%s'", ticketTypeId, id));
            }

            // Update fields in place instead of clearing the collection to avoid accidental orphan deletion
            existingTicketType.setName(ticketTypeRequest.getName());
            existingTicketType.setPrice(ticketTypeRequest.getPrice());
            existingTicketType.setTotalAvailable(ticketTypeRequest.getTotalAvailable());
            existingTicketType.setDescription(ticketTypeRequest.getDescription());
        }

        return eventRepository.save(existingEvent);
    }

    @Override
    @Transactional
    public void deleteEventByOrganizer(UUID organizerId, UUID id) {
        Event existingEvent = eventRepository.findByIdAndOrganizerId(id, organizerId)
                .orElseThrow(() -> new EventNotFoundException(
                        String.format("Event with id '%s' not found", id)));

        // Prevent cascade-deleting tickets or breaking foreign keys to historical order records
        if (ticketRepository.existsActiveTicketsForEvent(id, LocalDateTime.now())) {
            throw new UpdateEventException("Cannot delete an event that already has active tickets");
        }
        if (ticketOrderRepository.existsByEventId(id)) {
            throw new UpdateEventException("Cannot delete an event that has existing order history");
        }

        eventRepository.delete(existingEvent);
    }

    @Override
    public Page<Event> listPublishedEvents(Pageable pageable) {
        return eventRepository.findByStatus(EventStatus.PUBLISHED, pageable);
    }

    @Override
    public Optional<Event> getPublishedEventById(UUID eventId) {
        return eventRepository.findByIdAndStatus(eventId, EventStatus.PUBLISHED);
    }

    @Override
    public Page<Event> searchEvent(String searchTerm, Pageable pageable) {
        return eventRepository.searchEvents(searchTerm, pageable);
    }

    private void validateEventSchedule(
            LocalDateTime start,
            LocalDateTime end,
            LocalDateTime salesStart,
            LocalDateTime salesEnd) {
        if (start == null || end == null || salesStart == null || salesEnd == null) {
            throw new IllegalArgumentException("Event start, end, salesStart, and salesEnd are required");
        }
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("Event start date must be before end date");
        }
        if (!salesStart.isBefore(salesEnd)) {
            throw new IllegalArgumentException("Sales start date must be before sales end date");
        }
        if (salesEnd.isAfter(end)) {
            throw new IllegalArgumentException("Sales end date must not be after event end date");
        }
    }
}
