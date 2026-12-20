package com.example.ticketEvent.domain.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class PurchaseTicketResponseDTO {

    private int quantity;
    private List<GetTicketResponseDTO> tickets;
}
