package uz.devlopers.payment.dto;

import java.time.Instant;
import uz.devlopers.payment.entity.PaymentStatus;

public record PaymentResponse(
        Long id,
        Long bookingId,
        long amountMinor,
        String currency,
        PaymentStatus status,
        String providerReference,
        String failureReason,
        boolean bookingConfirmed,
        /* the background work on this payment stopped (permanent error or too many attempts); support handles it */
        boolean needsAttention,
        Instant createdAt,
        Instant updatedAt
) {
}
