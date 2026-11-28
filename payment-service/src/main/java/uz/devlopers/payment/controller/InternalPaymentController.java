package uz.devlopers.payment.controller;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.payment.dto.PaymentResponse;
import uz.devlopers.payment.dto.RefundPaymentRequest;
import uz.devlopers.payment.service.PaymentService;

/** Service-to-service API used by booking-service (refund of a paid booking); not routed by the gateway. */
@Hidden
@RestController
@RequestMapping("/internal/payments")
public class InternalPaymentController {

    private final PaymentService paymentService;

    public InternalPaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    /**
     * SUCCESS -> REFUND_PENDING -> REFUNDED (a failed refund is retried by the recovery job). Idempotent: a payment
     * that is already being refunded or refunded is returned as it is.
     */
    @PostMapping("/{id}/refund")
    public PaymentResponse refund(@PathVariable Long id, @Valid @RequestBody RefundPaymentRequest request) {
        return paymentService.refund(id, request.bookingId(), request.reason());
    }
}
