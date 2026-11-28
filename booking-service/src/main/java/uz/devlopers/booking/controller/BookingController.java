package uz.devlopers.booking.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.booking.dto.BookingResponse;
import uz.devlopers.booking.dto.CreateBookingRequest;
import uz.devlopers.booking.dto.PageResponse;
import uz.devlopers.booking.service.BookingRefundService;
import uz.devlopers.booking.service.BookingService;
import uz.devlopers.common.security.CurrentUser;

/**
 * Public API (exposed through the gateway as /api/bookings/**).
 * The user is taken from the verified access token (JWT "sub"), never from a header.
 */
@Tag(name = "Bookings", description = "Own bookings")
@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingService bookingService;
    private final BookingRefundService bookingRefundService;

    public BookingController(BookingService bookingService, BookingRefundService bookingRefundService) {
        this.bookingService = bookingService;
        this.bookingRefundService = bookingRefundService;
    }

    /** 409 BOOKING_LIMIT_REACHED when the user already holds 10 unpaid seats of this event. */
    @PostMapping
    public ResponseEntity<BookingResponse> create(CurrentUser user, @Valid @RequestBody CreateBookingRequest request) {
        BookingResponse created = bookingService.create(user.id(), request.seatId());
        return ResponseEntity.created(URI.create("/api/bookings/" + created.id())).body(created);
    }

    /** The caller's own bookings, newest first. */
    @GetMapping
    public PageResponse<BookingResponse> list(@RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                              CurrentUser user) {
        return bookingService.listOwn(user.id(), page, size);
    }

    @GetMapping("/{id}")
    public BookingResponse get(@PathVariable Long id, CurrentUser user) {
        return bookingService.getForUser(id, user.id());
    }

    @PostMapping("/{id}/cancel")
    public BookingResponse cancel(@PathVariable Long id, CurrentUser user) {
        return bookingService.cancel(id, user.id());
    }

    /**
     * Full refund of a paid booking before the event starts (decision D5): REFUNDED, or REFUNDING while a step is
     * retried in the background. 409 BOOKING_NOT_REFUNDABLE / EVENT_ALREADY_STARTED / TICKET_ALREADY_USED.
     */
    @PostMapping("/{id}/refund")
    public BookingResponse refund(@PathVariable Long id, CurrentUser user) {
        return bookingRefundService.requestRefund(id, user.id());
    }
}
