package com.example.ticketEvent.service.imple;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketValidation;
import com.example.ticketEvent.domain.entities.TicketValidationMethod;
import com.example.ticketEvent.domain.entities.TicketValidationStatus;
import com.example.ticketEvent.exceptions.InvalidQrCodeException;
import com.example.ticketEvent.exceptions.QrCodeNotFoundException;
import com.example.ticketEvent.exceptions.TicketNotFoundException;
import com.example.ticketEvent.repositories.EventRepository;
import com.example.ticketEvent.repositories.QrCodeRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.TicketValidationRepository;
import com.example.ticketEvent.service.QrCodeService;
import com.example.ticketEvent.service.TicketValidationService;
import com.example.ticketEvent.ulti.QrCodeSigner;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Service
public class TicketValidationServiceImple implements TicketValidationService {

    private final TicketValidationRepository ticketValidationRepository;
    private final QrCodeRepository qrCodeRepository;
    private final TicketRepository ticketRepository;
    private final EventRepository eventRepository;
    private final QrCodeSigner qrCodeSigner;
    private final QrCodeService qrCodeService;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TicketValidation verifyByQrPayload(UUID staffId, String qrPayload) {
        // Verify HMAC-SHA256 signature before hitting the database to reject forged/tampered QR strings early
        QrCodeSigner.ParsedQrPayload parsed = qrCodeSigner.parseAndVerify(qrPayload);

        // Acquire a PESSIMISTIC_WRITE row lock on the Ticket first to prevent concurrent double check-in races
        Ticket ticket = ticketRepository.findByIdWithLock(parsed.ticketId())
                .orElseThrow(() -> new QrCodeNotFoundException(
                        String.format("QR code with ID '%s' not found", parsed.qrCodeId())));

        UUID eventId = ticket.getTicketType().getEvent().getId();
        enforceStaffAssignment(eventId, staffId);

        if (!parsed.eventId().equals(eventId)) {
            throw new InvalidQrCodeException("QR code does not match the ticket event.");
        }

        QrCode qrCode = qrCodeRepository.findByIdAndTicketId(parsed.qrCodeId(), parsed.ticketId())
                .orElseThrow(() -> new QrCodeNotFoundException(
                        String.format("QR code with ID '%s' not found", parsed.qrCodeId())));

        if (qrCode.getPayload() != null
                && !MessageDigest.isEqual(
                        qrCode.getPayload().getBytes(StandardCharsets.UTF_8),
                        qrPayload.trim().getBytes(StandardCharsets.UTF_8))) {
            throw new InvalidQrCodeException("QR code payload does not match stored record.");
        }

        boolean isTicketPurchased = TicketEventStatus.PURCHASED.equals(ticket.getStatus());
        boolean isQrActive = QrCodeStatus.ACTIVE.equals(qrCode.getStatus());
        boolean alreadyValidated = ticketValidationRepository
                .existsByTicketIdAndStatus(ticket.getId(), TicketValidationStatus.VALID);

        TicketValidationStatus validationStatus = (isTicketPurchased && isQrActive && !alreadyValidated)
                ? TicketValidationStatus.VALID
                : TicketValidationStatus.INVALID;

        TicketValidation savedValidation = recordValidation(ticket, TicketValidationMethod.QR_CODE, validationStatus);

        if (TicketValidationStatus.VALID.equals(validationStatus)) {
            // Mark the QR code USED so subsequent scans are rejected immediately and the image can no longer be downloaded
            qrCode.setStatus(QrCodeStatus.USED);
            qrCodeRepository.save(qrCode);
            qrCodeService.invalidateActiveQrCodes(ticket.getId(), QrCodeStatus.USED);
        }

        return savedValidation;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TicketValidation verifyByTicketId(UUID staffId, UUID ticketId) {
        // Acquire a PESSIMISTIC_WRITE row lock on the Ticket to prevent concurrent manual/QR double check-in races
        Ticket ticket = ticketRepository.findByIdWithLock(ticketId)
                .orElseThrow(() -> new TicketNotFoundException(
                        String.format("Ticket with ID '%s' not found", ticketId)));

        UUID eventId = ticket.getTicketType().getEvent().getId();
        enforceStaffAssignment(eventId, staffId);

        boolean isTicketPurchased = TicketEventStatus.PURCHASED.equals(ticket.getStatus());
        boolean alreadyValidated = ticketValidationRepository
                .existsByTicketIdAndStatus(ticket.getId(), TicketValidationStatus.VALID);

        TicketValidationStatus validationStatus = (isTicketPurchased && !alreadyValidated)
                ? TicketValidationStatus.VALID
                : TicketValidationStatus.INVALID;

        TicketValidation savedValidation = recordValidation(ticket, TicketValidationMethod.MANUAL, validationStatus);

        if (TicketValidationStatus.VALID.equals(validationStatus)) {
            // Also mark any active QR code USED after manual check-in so the QR cannot be reused later
            qrCodeService.invalidateActiveQrCodes(ticket.getId(), QrCodeStatus.USED);
        }

        return savedValidation;
    }

    private void enforceStaffAssignment(UUID eventId, UUID staffId) {
        if (!eventRepository.existsByIdAndStaffMembersId(eventId, staffId)) {
            throw new AccessDeniedException("Staff member is not assigned to validate tickets for this event");
        }
    }

    private TicketValidation recordValidation(
            Ticket ticket,
            TicketValidationMethod method,
            TicketValidationStatus status) {
        TicketValidation ticketValidation = new TicketValidation();
        ticketValidation.setTicket(ticket);
        ticketValidation.setValidationMethod(method);
        ticketValidation.setStatus(status);
        return ticketValidationRepository.save(ticketValidation);
    }
}
