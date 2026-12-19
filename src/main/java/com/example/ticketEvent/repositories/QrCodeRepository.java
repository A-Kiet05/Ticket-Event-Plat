package com.example.ticketEvent.repositories;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;

@Repository
public interface QrCodeRepository extends JpaRepository<QrCode, UUID> {

    Optional<QrCode> findByTicketIdAndTicketPurchaserId(UUID ticketId, UUID purchaserId);

    Optional<QrCode> findByTicketIdAndStatus(UUID ticketId, QrCodeStatus status);

    Optional<QrCode> findByIdAndStatus(UUID id, QrCodeStatus status);
}
