package com.example.ticketEvent.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.ticketEvent.domain.dto.GetTicketResponseDTO;
import com.example.ticketEvent.domain.dto.PurchaseTicketRequestDTO;
import com.example.ticketEvent.domain.dto.PurchaseTicketResponseDTO;
import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.mappers.TicketMapper;
import com.example.ticketEvent.service.TicketTypeService;
import com.example.ticketEvent.ulti.JwtUtil;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/published-events/{eventId}/ticket-types")
@RequiredArgsConstructor
public class TicketTypeController {

    private final TicketTypeService ticketTypeService;
    private final TicketMapper ticketMapper;

    @PostMapping("/{ticketTypeId}/purchase")
    public ResponseEntity<PurchaseTicketResponseDTO> purchaseTicket(
            @PathVariable UUID eventId,
            @PathVariable UUID ticketTypeId,
            @Valid @RequestBody(required = false) PurchaseTicketRequestDTO request,
            @AuthenticationPrincipal Jwt jwt) {

        int quantity = (request != null && request.getQuantity() != null) ? request.getQuantity() : 1;
        UUID userId = JwtUtil.parseUserId(jwt);
        TicketOrder order = ticketTypeService.reserveTickets(userId, eventId, ticketTypeId, quantity);
        List<GetTicketResponseDTO> ticketDtos = order.getTickets().stream()
                .map(ticketMapper::toGetTicketResponseDTO)
                .toList();

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new PurchaseTicketResponseDTO(
                        order.getId(),
                        order.getStatus(),
                        order.getTotalAmount(),
                        order.getHoldExpiresAt(),
                        ticketDtos.size(),
                        ticketDtos));
    }
}

