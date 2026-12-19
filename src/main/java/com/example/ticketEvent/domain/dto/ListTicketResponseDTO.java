package com.example.ticketEvent.domain.dto;

import java.time.LocalDateTime;
import java.util.UUID;

import com.example.ticketEvent.domain.entities.TicketEventStatus;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@AllArgsConstructor
@NoArgsConstructor
@Data
public class ListTicketResponseDTO {

    private UUID ticketId;
    private TicketEventStatus ticketStatus;
    private ListTicketTicketTypeResponseDTO ticketType;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}
