package uz.devlopers.payment.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.payment.dto.CreatePaymentRequest;
import uz.devlopers.payment.dto.PageResponse;
import uz.devlopers.payment.dto.PaymentResponse;
import uz.devlopers.payment.service.PaymentService;

/** Public API (exposed through the gateway as /api/payments/**). The user comes from the access token. */
@Tag(name = "Payments", description = "Payments for own bookings")
@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    /** 201 for a new payment, 200 when the same Idempotency-Key is sent again. */
    @PostMapping
    public ResponseEntity<PaymentResponse> pay(
            CurrentUser user,
            @RequestHeader(IDEMPOTENCY_HEADER) @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody CreatePaymentRequest request) {
        PaymentService.PayResult result = paymentService.pay(user.id(), idempotencyKey, request);
        if (result.created()) {
            return ResponseEntity.created(URI.create("/api/payments/" + result.payment().id()))
                    .body(result.payment());
        }
        return ResponseEntity.ok(result.payment());
    }

    /** The caller's own payments, newest first. */
    @GetMapping
    public PageResponse<PaymentResponse> list(@RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                              CurrentUser user) {
        return paymentService.listOwn(user.id(), page, size);
    }

    @GetMapping("/{id}")
    public PaymentResponse get(@PathVariable Long id, CurrentUser user) {
        return paymentService.get(id, user.id());
    }
}
