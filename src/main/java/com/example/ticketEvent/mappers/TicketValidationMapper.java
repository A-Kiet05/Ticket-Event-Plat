package com.example.ticketEvent.mappers;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import com.example.ticketEvent.domain.dto.TicketValidationResponseDTO;
import com.example.ticketEvent.domain.entities.TicketValidation;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface TicketValidationMapper{

    @Mapping(target = "ticketId", source = "ticket.id")
    TicketValidationResponseDTO getTicketValidationResponseDto(TicketValidation ticketValidation);
}