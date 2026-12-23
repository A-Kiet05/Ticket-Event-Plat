package com.example.ticketEvent.controller;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.ticketEvent.domain.dto.GetTicketResponseDTO;
import com.example.ticketEvent.domain.dto.ListTicketResponseDTO;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.mappers.TicketMapper;
import com.example.ticketEvent.service.QrCodeService;
import com.example.ticketEvent.service.TicketService;
import com.example.ticketEvent.ulti.JwtUtil;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping(path = "/api/v1/tickets")
@RequiredArgsConstructor
public class TicketController {

    private final TicketService ticketService;
    private final TicketMapper ticketMapper;
    private final QrCodeService qrCodeService;

    @GetMapping
    public Page<ListTicketResponseDTO> getTicket(@AuthenticationPrincipal Jwt jwt, Pageable pageable) {
        return ticketService.viewTickets(JwtUtil.parseUserId(jwt), pageable)
                .map(ticketMapper::toListTicketResponseDTO);
    }

    @GetMapping(path = "/{ticketId}")
    public ResponseEntity<GetTicketResponseDTO> getTicketForUser(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID ticketId) {

        return ticketService.getTicketForUser(JwtUtil.parseUserId(jwt), ticketId)
                .map(ticketMapper::toGetTicketResponseDTO)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping(path = "/{ticketId}/qr-codes")
    public ResponseEntity<byte[]> getQrCodeForTicketAndUser(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID ticketId) {

        byte[] qrCodeImage = qrCodeService.getQrCodeImageForTicketAndUser(ticketId, JwtUtil.parseUserId(jwt));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.IMAGE_PNG);
        headers.setContentLength(qrCodeImage.length);

        return ResponseEntity.ok()
                .headers(headers)
                .body(qrCodeImage);
    }

    @PostMapping(path = "/{ticketId}/cancel")
    public ResponseEntity<GetTicketResponseDTO> cancelPurchasedTicket(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID ticketId) {
        Ticket cancelledTicket = ticketService.cancelPurchasedTicket(JwtUtil.parseUserId(jwt), ticketId);
        return ResponseEntity.ok(ticketMapper.toGetTicketResponseDTO(cancelledTicket));
    }

}

