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
        Instant createdAt,
        Instant updatedAt
) {
}
