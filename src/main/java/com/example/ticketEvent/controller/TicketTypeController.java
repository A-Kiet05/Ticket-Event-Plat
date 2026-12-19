package com.example.ticketEvent.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.ticketEvent.domain.dto.GetTicketResponseDTO;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.mappers.TicketMapper;
import com.example.ticketEvent.service.TicketTypeService;
import com.example.ticketEvent.ulti.JwtUtil;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/published-events/{eventId}/ticket-types")
@RequiredArgsConstructor
public class TicketTypeController {

    private final TicketTypeService ticketTypeService;
    private final TicketMapper ticketMapper;

    @PostMapping("/{ticketTypeId}/purchase")
    public ResponseEntity<GetTicketResponseDTO> purchaseTicket(
            @PathVariable UUID eventId,
            @PathVariable UUID ticketTypeId,
            @AuthenticationPrincipal Jwt jwt) {

        UUID userId = JwtUtil.parseUserId(jwt);
        Ticket purchasedTicket = ticketTypeService.purchaseTicket(userId, eventId, ticketTypeId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ticketMapper.toGetTicketResponseDTO(purchasedTicket));
    }
}

