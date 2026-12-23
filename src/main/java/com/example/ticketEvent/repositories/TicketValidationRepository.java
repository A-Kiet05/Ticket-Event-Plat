package com.example.ticketEvent.repositories;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.example.ticketEvent.domain.entities.TicketValidation;
import com.example.ticketEvent.domain.entities.TicketValidationStatus;

@Repository
public interface TicketValidationRepository extends JpaRepository<TicketValidation, UUID> {

    boolean existsByTicketIdAndStatus(UUID ticketId, TicketValidationStatus status);
}
