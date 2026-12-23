package com.example.ticketEvent.service;

import java.util.UUID;

import com.example.ticketEvent.domain.entities.TicketValidation;

public interface TicketValidationService {

    TicketValidation verifyByQrPayload(UUID staffId, String qrPayload);

    TicketValidation verifyByTicketId(UUID staffId, UUID ticketId);

}
