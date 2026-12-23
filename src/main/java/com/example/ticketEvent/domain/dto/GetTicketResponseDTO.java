package com.example.ticketEvent.domain.dto;

import java.time.LocalDateTime;
import java.util.UUID;

import com.example.ticketEvent.domain.entities.TicketEventStatus;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class GetTicketResponseDTO {

    private UUID id;
    private UUID orderId;
    private TicketEventStatus status;
    private LocalDateTime holdExpiresAt;
    private Double price;
    private String description;
    private String eventVenue;
    private String eventName;
    private LocalDateTime eventStart;
    private LocalDateTime eventEnd;
}
