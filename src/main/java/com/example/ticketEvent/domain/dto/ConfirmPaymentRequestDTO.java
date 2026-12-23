package com.example.ticketEvent.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ConfirmPaymentRequestDTO {

    // Defaults to true when omitted so standard confirmation calls succeed in mock mode;
    // set to false in tests or demos to simulate a declined payment while keeping the hold active
    private Boolean simulateSuccess = Boolean.TRUE;
}
