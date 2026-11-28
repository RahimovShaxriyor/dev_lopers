package uz.devlopers.payment.mapper;

import org.springframework.stereotype.Component;
import uz.devlopers.payment.dto.PaymentResponse;
import uz.devlopers.payment.entity.Payment;

@Component
public class PaymentMapper {

    public PaymentResponse toResponse(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getBookingId(),
                payment.getAmountMinor(),
                payment.getCurrency(),
                payment.getStatus(),
                payment.getProviderReference(),
                payment.getFailureReason(),
                payment.isBookingConfirmed(),
                payment.isNeedsAttention(),
                payment.getCreatedAt(),
                payment.getUpdatedAt());
    }
}
