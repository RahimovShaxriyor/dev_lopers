package uz.devlopers.booking.controller;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.booking.dto.BookingResponse;
import uz.devlopers.booking.dto.ConfirmBookingRequest;
import uz.devlopers.booking.service.BookingConfirmationService;
import uz.devlopers.booking.service.BookingService;

/** Service-to-service API used by payment-service; not routed by the gateway. */
@Hidden
@RestController
@RequestMapping("/internal/bookings")
public class InternalBookingController {

    private final BookingService bookingService;
    private final BookingConfirmationService bookingConfirmationService;

    public InternalBookingController(BookingService bookingService,
                                     BookingConfirmationService bookingConfirmationService) {
        this.bookingService = bookingService;
        this.bookingConfirmationService = bookingConfirmationService;
    }

    @GetMapping("/{id}")
    public BookingResponse get(@PathVariable Long id) {
        return bookingService.get(id);
    }

    @PostMapping("/{id}/confirm")
    public BookingResponse confirm(@PathVariable Long id, @Valid @RequestBody ConfirmBookingRequest request) {
        return bookingConfirmationService.confirm(id, request.paymentId());
    }
}
