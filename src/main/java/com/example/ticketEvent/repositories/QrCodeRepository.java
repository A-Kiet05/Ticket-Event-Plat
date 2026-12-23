package com.example.ticketEvent.repositories;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;

@Repository
public interface QrCodeRepository extends JpaRepository<QrCode, UUID> {

    Optional<QrCode> findByTicketIdAndTicketPurchaserId(UUID ticketId, UUID purchaserId);

    Optional<QrCode> findFirstByTicketIdAndTicketPurchaserIdAndStatus(
            UUID ticketId,
            UUID purchaserId,
            QrCodeStatus status);

    Optional<QrCode> findByTicketIdAndStatus(UUID ticketId, QrCodeStatus status);

    List<QrCode> findAllByTicketIdAndStatus(UUID ticketId, QrCodeStatus status);

    Optional<QrCode> findByIdAndStatus(UUID id, QrCodeStatus status);

    Optional<QrCode> findByIdAndTicketId(UUID id, UUID ticketId);
}
