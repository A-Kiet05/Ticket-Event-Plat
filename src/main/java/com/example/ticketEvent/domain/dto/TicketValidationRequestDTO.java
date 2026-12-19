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

    @NotNull(message = "ID is required")
    private UUID id; // either ticket or qr code id

    @NotNull(message = "Validation method is required")
    private TicketValidationMethod validationMethod;

}
