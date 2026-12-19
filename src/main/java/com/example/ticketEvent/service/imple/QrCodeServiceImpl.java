package com.example.ticketEvent.service.imple;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.springframework.stereotype.Service;

import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.exceptions.QrCodeGenerateException;
import com.example.ticketEvent.exceptions.QrCodeNotFoundException;
import com.example.ticketEvent.repositories.QrCodeRepository;
import com.example.ticketEvent.service.QrCodeService;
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

    private static final int QR_CODE_IMAGE_WIDTH = 200;
    private static final int QR_CODE_IMAGE_HEIGHT = 200;

    @Override
    public QrCode generateQrCode(Ticket ticket) {

        try {
            UUID uniqueId = UUID.randomUUID();
            String qrCodeImage = generateQrCodeImage(uniqueId);

            QrCode qrCode = new QrCode();
            qrCode.setId(uniqueId);
            qrCode.setValue(qrCodeImage);
            qrCode.setStatus(QrCodeStatus.ACTIVE);
            qrCode.setTicket(ticket);

            return qrCodeRepository.saveAndFlush(qrCode);

        } catch (WriterException | IOException ex) {
            throw new QrCodeGenerateException("Failed to generate QR code", ex);
        }
    }

    private String generateQrCodeImage(UUID uniqueId) throws WriterException, IOException {
        BitMatrix bitMatrix = qrCodeWriter.encode(
                uniqueId.toString(),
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
    public byte[] getQrCodeImageForTicketAndUser(UUID ticketId, UUID userId) {
        QrCode qrCode = qrCodeRepository.findByTicketIdAndTicketPurchaserId(ticketId, userId)
                .orElseThrow(QrCodeNotFoundException::new);

        try {
            return Base64.getDecoder().decode(qrCode.getValue());
        } catch (IllegalArgumentException ex) {
            log.error("Invalid Base 64 qr code for ticketID :{}", ticketId, ex);
            throw new QrCodeNotFoundException();
        }
    }
}
