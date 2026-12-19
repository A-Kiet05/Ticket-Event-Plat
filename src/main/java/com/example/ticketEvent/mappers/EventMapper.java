package com.example.ticketEvent.mappers;

import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import com.example.ticketEvent.domain.CreateEventRequest;
import com.example.ticketEvent.domain.CreateTicketTypeRequest;
import com.example.ticketEvent.domain.UpdateEventRequest;
import com.example.ticketEvent.domain.UpdateTicketTypeRequest;
import com.example.ticketEvent.domain.dto.*;
import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.domain.entities.TicketType;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface EventMapper {

    CreateTicketTypeRequest fromDto(CreateTicketTypeRequestDTO dto);

    CreateEventRequest fromDto(CreateEventRequestDTO dto);

    CreateEventResponseDTO toDto(Event event);

    ListEventTicketTypeResponseDTO toDto(TicketType ticketType);

    ListEventResponseDTO toListEventDto(Event event);

    ListPublishedEventResponseDTO toListPublishedEventDto(Event event);

    EventTicketTypesDetailsResponseDTO toEventTicketTypesDetailsResponseDto(TicketType ticketType);

    EventDetailsResponseDTO toEventDetailsResponseDto(Event event);

    UpdateTicketTypeRequest fromDto(UpdateTicketTypeRequestDTO dto);

    UpdateEventRequest fromDto(UpdateEventRequestDTO dto);

    UpdateTicketTypeResponseDTO toUpdateTicketTypeResponseDto(TicketType ticketType);

    UpdateEventResponseDTO toUpdateEventResponseDto(Event event);

    GetPublishedEventTicketTypeDetailsResponseDTO toGetPublishedEventTicketTypeDetailsResponseDto(TicketType ticketType);

    GetPublishedEventDetailsResponseDTO toGetPublishedEventDetailsResponseDto(Event event);

}
