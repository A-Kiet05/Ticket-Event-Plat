package com.example.ticketEvent.ulti;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.example.ticketEvent.exceptions.InvalidQrCodeException;

@Component
public class QrCodeSigner {

    private static final String VERSION = "v1";
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final byte[] secretKeyBytes;

    public QrCodeSigner(@Value("${app.qr.hmac-secret}") String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("app.qr.hmac-secret must be configured");
        }
        this.secretKeyBytes = secret.getBytes(StandardCharsets.UTF_8);
    }

    // Signs QR metadata as v1.<qrCodeId>.<ticketId>.<eventId>.<hmacBase64Url> to prevent forging or tampering
    public String sign(UUID qrCodeId, UUID ticketId, UUID eventId) {
        if (qrCodeId == null || ticketId == null || eventId == null) {
            throw new IllegalArgumentException("qrCodeId, ticketId, and eventId are required for QR signing");
        }
        String unsignedBody = buildUnsignedBody(qrCodeId, ticketId, eventId);
        String signature = Base64.getUrlEncoder().withoutPadding().encodeToString(computeHmac(unsignedBody));
        return unsignedBody + "." + signature;
    }

    // Verifies payload format and constant-time HMAC signature before any DB lookup occurs
    public ParsedQrPayload parseAndVerify(String payload) {
        if (payload == null || payload.isBlank()) {
            throw new InvalidQrCodeException("QR payload is required.");
        }

        String[] parts = payload.trim().split("\\.", -1);
        if (parts.length != 5 || !VERSION.equals(parts[0])) {
            throw new InvalidQrCodeException("Invalid QR code format.");
        }

        UUID qrCodeId = parseUuid(parts[1]);
        UUID ticketId = parseUuid(parts[2]);
        UUID eventId = parseUuid(parts[3]);

        byte[] providedSignature;
        try {
            providedSignature = Base64.getUrlDecoder().decode(parts[4]);
        } catch (IllegalArgumentException ex) {
            throw new InvalidQrCodeException("Invalid QR code signature encoding.");
        }

        String unsignedBody = buildUnsignedBody(qrCodeId, ticketId, eventId);
        byte[] expectedSignature = computeHmac(unsignedBody);

        // Constant-time comparison prevents timing side-channel leaks of the HMAC digest
        if (!MessageDigest.isEqual(expectedSignature, providedSignature)) {
            throw new InvalidQrCodeException("Invalid QR code signature.");
        }

        return new ParsedQrPayload(qrCodeId, ticketId, eventId);
    }

    private String buildUnsignedBody(UUID qrCodeId, UUID ticketId, UUID eventId) {
        return VERSION + "." + qrCodeId + "." + ticketId + "." + eventId;
    }

    private UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw new InvalidQrCodeException("Invalid QR code identifier.");
        }
    }

    private byte[] computeHmac(String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secretKeyBytes, HMAC_ALGORITHM));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 for QR payload", ex);
        }
    }

    public record ParsedQrPayload(UUID qrCodeId, UUID ticketId, UUID eventId) {
    }
}
