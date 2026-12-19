package com.example.ticketEvent.service.imple;

import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketValidation;
import com.example.ticketEvent.domain.entities.TicketValidationMethod;
import com.example.ticketEvent.domain.entities.TicketValidationStatus;
import com.example.ticketEvent.exceptions.QrCodeNotFoundException;
import com.example.ticketEvent.exceptions.TicketNotFoundException;
import com.example.ticketEvent.repositories.EventRepository;
import com.example.ticketEvent.repositories.QrCodeRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.TicketValidationRepository;
import com.example.ticketEvent.service.TicketValidationService;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Service
@Transactional
public class TicketValidationServiceImple implements TicketValidationService {

    private final TicketValidationRepository ticketValidationRepository;
    private final QrCodeRepository qrCodeRepository;
    private final TicketRepository ticketRepository;
    private final EventRepository eventRepository;

    @Override
    public TicketValidation verifyByQrCodeId(UUID staffId, UUID qrCodeId) {
        QrCode qrCode = qrCodeRepository.findByIdAndStatus(qrCodeId, QrCodeStatus.ACTIVE)
                .orElseThrow(() -> new QrCodeNotFoundException(
                        String.format("QR code with ID '%s' not found", qrCodeId)));

        Ticket ticket = qrCode.getTicket();
        return validate(staffId, ticket, TicketValidationMethod.QR_CODE);
    }

    @Override
    public TicketValidation verifyByTicketId(UUID staffId, UUID ticketId) {
        Ticket ticket = ticketRepository.findById(ticketId)
                .orElseThrow(() -> new TicketNotFoundException(
                        String.format("Ticket with ID '%s' not found", ticketId)));

        return validate(staffId, ticket, TicketValidationMethod.MANUAL);
    }

    private TicketValidation validate(UUID staffId, Ticket ticket, TicketValidationMethod validationMethod) {
        UUID eventId = ticket.getTicketType().getEvent().getId();

        // Restrict validation strictly to staff assigned to this event by its organizer
        if (!eventRepository.existsByIdAndStaffMembersId(eventId, staffId)) {
            throw new AccessDeniedException("Staff member is not assigned to validate tickets for this event");
        }

        TicketValidation ticketValidation = new TicketValidation();
        ticketValidation.setTicket(ticket);
        ticketValidation.setValidationMethod(validationMethod);

        // Only active purchased tickets without a previous VALID check-in may pass
        boolean isTicketActive = TicketEventStatus.PURCHASED.equals(ticket.getStatus());
        boolean alreadyValidated = ticket.getValidations().stream()
                .anyMatch(v -> TicketValidationStatus.VALID.equals(v.getStatus()));

        ticketValidation.setStatus(isTicketActive && !alreadyValidated
                ? TicketValidationStatus.VALID
                : TicketValidationStatus.INVALID);

        return ticketValidationRepository.save(ticketValidation);
    }
}
