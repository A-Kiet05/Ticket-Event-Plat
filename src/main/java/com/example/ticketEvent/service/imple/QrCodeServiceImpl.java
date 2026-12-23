package com.example.ticketEvent.service.imple;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.exceptions.QrCodeGenerateException;
import com.example.ticketEvent.exceptions.QrCodeNotFoundException;
import com.example.ticketEvent.repositories.QrCodeRepository;
import com.example.ticketEvent.service.QrCodeService;
import com.example.ticketEvent.ulti.QrCodeSigner;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RequiredArgsConstructor
@Service
@Slf4j
public class QrCodeServiceImpl implements QrCodeService {

    private final QRCodeWriter qrCodeWriter;
    private final QrCodeRepository qrCodeRepository;
    private final QrCodeSigner qrCodeSigner;

    private static final int QR_CODE_IMAGE_WIDTH = 200;
    private static final int QR_CODE_IMAGE_HEIGHT = 200;

    @Override
    @Transactional
    public QrCode generateQrCode(Ticket ticket) {
        if (ticket == null || ticket.getId() == null
                || ticket.getTicketType() == null
                || ticket.getTicketType().getEvent() == null
                || ticket.getTicketType().getEvent().getId() == null) {
            throw new QrCodeGenerateException("Ticket and event identifiers are required to generate QR code");
        }

        try {
            UUID uniqueId = UUID.randomUUID();
            UUID eventId = ticket.getTicketType().getEvent().getId();
            // Embed an HMAC-SHA256 signed payload inside the QR image instead of a raw predictable UUID
            String signedPayload = qrCodeSigner.sign(uniqueId, ticket.getId(), eventId);
            String qrCodeImage = generateQrCodeImage(signedPayload);

            QrCode qrCode = new QrCode();
            qrCode.setId(uniqueId);
            qrCode.setValue(qrCodeImage);
            qrCode.setPayload(signedPayload);
            qrCode.setStatus(QrCodeStatus.ACTIVE);
            qrCode.setTicket(ticket);

            return qrCodeRepository.saveAndFlush(qrCode);

        } catch (WriterException | IOException ex) {
            throw new QrCodeGenerateException("Failed to generate QR code", ex);
        }
    }

    private String generateQrCodeImage(String signedPayload) throws WriterException, IOException {
        BitMatrix bitMatrix = qrCodeWriter.encode(
                signedPayload,
                BarcodeFormat.QR_CODE,
                QR_CODE_IMAGE_WIDTH,
                QR_CODE_IMAGE_HEIGHT);

        BufferedImage qrCodeImage = MatrixToImageWriter.toBufferedImage(bitMatrix);
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            ImageIO.write(qrCodeImage, "PNG", outputStream);
            byte[] qrCodeBytes = outputStream.toByteArray();
            return Base64.getEncoder().encodeToString(qrCodeBytes);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] getQrCodeImageForTicketAndUser(UUID ticketId, UUID userId) {
        // Only serve active QR codes belonging to PURCHASED tickets; HELD, CANCELLED, EXPIRED, and USED tickets return 404
        QrCode qrCode = qrCodeRepository
                .findFirstByTicketIdAndTicketPurchaserIdAndStatus(ticketId, userId, QrCodeStatus.ACTIVE)
                .orElseThrow(QrCodeNotFoundException::new);

        if (qrCode.getTicket() == null || !TicketEventStatus.PURCHASED.equals(qrCode.getTicket().getStatus())) {
            throw new QrCodeNotFoundException();
        }

        try {
            return Base64.getDecoder().decode(qrCode.getValue());
        } catch (IllegalArgumentException ex) {
            log.error("Invalid Base 64 qr code for ticketID :{}", ticketId, ex);
            throw new QrCodeNotFoundException();
        }
    }

    @Override
    @Transactional
    public void invalidateActiveQrCodes(UUID ticketId, QrCodeStatus targetStatus) {
        if (targetStatus != QrCodeStatus.USED && targetStatus != QrCodeStatus.EXPIRED) {
            throw new IllegalArgumentException("Target invalidation status must be USED or EXPIRED");
        }
        List<QrCode> activeQrCodes = qrCodeRepository.findAllByTicketIdAndStatus(ticketId, QrCodeStatus.ACTIVE);
        if (activeQrCodes.isEmpty()) {
            return;
        }
        for (QrCode qrCode : activeQrCodes) {
            qrCode.setStatus(targetStatus);
        }
        qrCodeRepository.saveAll(activeQrCodes);
    }
}
