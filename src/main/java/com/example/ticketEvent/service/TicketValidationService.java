package com.example.ticketEvent.service;

import java.util.UUID;

import com.example.ticketEvent.domain.entities.TicketValidation;

public interface TicketValidationService {

    TicketValidation verifyByQrCodeId(UUID staffId, UUID qrCodeId);

    TicketValidation verifyByTicketId(UUID staffId, UUID ticketId);

}
