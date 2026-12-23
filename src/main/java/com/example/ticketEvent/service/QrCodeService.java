package com.example.ticketEvent.service;

import java.util.UUID;

import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;

public interface QrCodeService {

    QrCode generateQrCode(Ticket ticket);

    byte[] getQrCodeImageForTicketAndUser(UUID ticketId, UUID userId);

    void invalidateActiveQrCodes(UUID ticketId, QrCodeStatus targetStatus);
}
