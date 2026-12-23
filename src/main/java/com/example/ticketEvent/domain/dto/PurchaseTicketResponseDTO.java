package com.example.ticketEvent.domain.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import com.example.ticketEvent.domain.entities.OrderStatus;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class PurchaseTicketResponseDTO {

    private UUID orderId;
    private OrderStatus orderStatus;
    private Double totalAmount;
    private LocalDateTime holdExpiresAt;
    private int quantity;
    private List<GetTicketResponseDTO> tickets;
}
