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
public class OrderResponseDTO {

    private UUID id;
    private OrderStatus status;
    private Double totalAmount;
    private LocalDateTime holdExpiresAt;
    private LocalDateTime paidAt;
    private String paymentReference;
    private UUID eventId;
    private String eventName;
    private int quantity;
    private List<GetTicketResponseDTO> tickets;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
