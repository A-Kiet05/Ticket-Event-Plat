package com.example.ticketEvent.mappers;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import com.example.ticketEvent.domain.dto.ListOrderResponseDTO;
import com.example.ticketEvent.domain.dto.OrderResponseDTO;
import com.example.ticketEvent.domain.entities.TicketOrder;

@Mapper(componentModel = "spring", uses = TicketMapper.class, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface OrderMapper {

    @Mapping(target = "eventId", source = "event.id")
    @Mapping(target = "eventName", source = "event.name")
    @Mapping(target = "quantity", expression = "java(order.getTickets() != null ? order.getTickets().size() : 0)")
    OrderResponseDTO toOrderResponseDTO(TicketOrder order);

    @Mapping(target = "eventId", source = "event.id")
    @Mapping(target = "eventName", source = "event.name")
    @Mapping(target = "quantity", expression = "java(order.getTickets() != null ? order.getTickets().size() : 0)")
    ListOrderResponseDTO toListOrderResponseDTO(TicketOrder order);
}
