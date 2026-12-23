package com.example.ticketEvent.domain.dto;

import java.util.UUID;

import com.example.ticketEvent.domain.entities.TicketValidationMethod;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TicketValidationRequestDTO {

    // Ticket ID used when validationMethod is MANUAL
    private UUID id;

    // Signed HMAC QR payload used when validationMethod is QR_CODE
    private String qrPayload;

    @NotNull(message = "Validation method is required")
    private TicketValidationMethod validationMethod;

    public TicketValidationRequestDTO(UUID id, TicketValidationMethod validationMethod) {
        this.id = id;
        this.validationMethod = validationMethod;
    }

    public static TicketValidationRequestDTO forQrPayload(String qrPayload) {
        return new TicketValidationRequestDTO(null, qrPayload, TicketValidationMethod.QR_CODE);
    }

    public static TicketValidationRequestDTO forManualTicket(UUID ticketId) {
        return new TicketValidationRequestDTO(ticketId, null, TicketValidationMethod.MANUAL);
    }
}
