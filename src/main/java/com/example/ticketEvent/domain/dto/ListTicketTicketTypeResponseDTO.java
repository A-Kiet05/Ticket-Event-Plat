package com.example.ticketEvent.domain.dto;

import java.util.UUID;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@AllArgsConstructor
@NoArgsConstructor
@Data
public class ListTicketTicketTypeResponseDTO {

    private UUID id;
    private String name;
    private String description;
    private Double price;

}
