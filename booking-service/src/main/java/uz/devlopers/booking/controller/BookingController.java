package uz.devlopers.booking.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.booking.dto.BookingResponse;
import uz.devlopers.booking.dto.CreateBookingRequest;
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

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping
    public ResponseEntity<BookingResponse> create(CurrentUser user, @Valid @RequestBody CreateBookingRequest request) {
        BookingResponse created = bookingService.create(user.id(), request.seatId());
        return ResponseEntity.created(URI.create("/api/bookings/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    public BookingResponse get(@PathVariable Long id, CurrentUser user) {
        return bookingService.getForUser(id, user.id());
    }

    @PostMapping("/{id}/cancel")
    public BookingResponse cancel(@PathVariable Long id, CurrentUser user) {
        return bookingService.cancel(id, user.id());
    }
}
