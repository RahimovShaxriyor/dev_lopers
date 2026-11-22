package uz.devlopers.booking.controller;

import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.booking.dto.BookingResponse;
import uz.devlopers.booking.dto.CreateBookingRequest;
import uz.devlopers.booking.service.BookingService;

/**
 * Public API (exposed through the gateway as /api/bookings/**).
 * Stage 1 has no authentication: the caller identifies itself with the X-User-Id header (decision D3).
 */
@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    public static final String USER_HEADER = "X-User-Id";

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping
    public ResponseEntity<BookingResponse> create(@RequestHeader(USER_HEADER) @NotBlank @Size(max = 64) String userId,
                                                  @Valid @RequestBody CreateBookingRequest request) {
        BookingResponse created = bookingService.create(userId, request.seatId());
        return ResponseEntity.created(URI.create("/api/bookings/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    public BookingResponse get(@PathVariable Long id,
                               @RequestHeader(USER_HEADER) @NotBlank @Size(max = 64) String userId) {
        return bookingService.getForUser(id, userId);
    }

    @PostMapping("/{id}/cancel")
    public BookingResponse cancel(@PathVariable Long id,
                                  @RequestHeader(USER_HEADER) @NotBlank @Size(max = 64) String userId) {
        return bookingService.cancel(id, userId);
    }
}
