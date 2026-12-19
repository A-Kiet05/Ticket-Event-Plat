package com.example.ticketEvent.domain.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import com.example.ticketEvent.domain.entities.EventStatus;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class UpdateEventRequestDTO {

    @NotNull(message = "Event ID is required")
    private UUID id;

    @NotBlank(message = "Event name is required")
    private String name;

    @NotNull(message = "Start date is required")
    private LocalDateTime start;

    @NotNull(message = "End date is required")
    private LocalDateTime end;

    @NotBlank(message = "Venue information is required")
    private String venue;

    @NotNull(message = "Sales start date is required")
    private LocalDateTime salesStart;

    @NotNull(message = "Sales end date is required")
    private LocalDateTime salesEnd;

    @NotNull(message = "Event status must be provided")
    private EventStatus status;

    @NotEmpty(message = "At least one ticket type is required")
    @Valid
    private List<UpdateTicketTypeRequestDTO> ticketTypes;

}

