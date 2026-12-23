package com.example.ticketEvent.domain.dto;

import java.time.LocalDateTime;
import java.util.UUID;

import com.example.ticketEvent.domain.entities.OrderStatus;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ListOrderResponseDTO {

    private UUID id;
    private OrderStatus status;
    private Double totalAmount;
    private LocalDateTime holdExpiresAt;
    private LocalDateTime paidAt;
    private UUID eventId;
    private String eventName;
    private int quantity;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
