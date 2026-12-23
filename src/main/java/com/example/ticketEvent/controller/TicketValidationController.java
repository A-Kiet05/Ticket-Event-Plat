package com.example.ticketEvent.controller;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.ticketEvent.domain.dto.TicketValidationRequestDTO;
import com.example.ticketEvent.domain.dto.TicketValidationResponseDTO;
import com.example.ticketEvent.domain.entities.TicketValidation;
import com.example.ticketEvent.domain.entities.TicketValidationMethod;
import com.example.ticketEvent.mappers.TicketValidationMapper;
import com.example.ticketEvent.service.TicketValidationService;
import com.example.ticketEvent.ulti.JwtUtil;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RequestMapping(path = "/api/v1/ticket-validations")
@RestController
@RequiredArgsConstructor
public class TicketValidationController {

    private final TicketValidationService ticketValidationService;
    private final TicketValidationMapper ticketValidationMapper;

    @PostMapping
    public ResponseEntity<TicketValidationResponseDTO> verifyTicket(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody TicketValidationRequestDTO ticketValidationRequestDto) {
        UUID staffId = JwtUtil.parseUserId(jwt);
        TicketValidationMethod ticketValidationMethod = ticketValidationRequestDto.getValidationMethod();
        TicketValidation ticketValidation;
        if (TicketValidationMethod.QR_CODE.equals(ticketValidationMethod)) {
            String qrPayload = ticketValidationRequestDto.getQrPayload();
            if (qrPayload == null || qrPayload.isBlank()) {
                throw new IllegalArgumentException("QR payload is required for QR_CODE validation");
            }
            ticketValidation = ticketValidationService.verifyByQrPayload(staffId, qrPayload);
        } else {
            UUID ticketId = ticketValidationRequestDto.getId();
            if (ticketId == null) {
                throw new IllegalArgumentException("Ticket ID is required for MANUAL validation");
            }
            ticketValidation = ticketValidationService.verifyByTicketId(staffId, ticketId);
        }

        return ResponseEntity.ok(ticketValidationMapper.getTicketValidationResponseDto(ticketValidation));
    }
}

