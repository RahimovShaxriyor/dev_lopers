package uz.devlopers.booking.mapper;

import org.springframework.stereotype.Component;
import uz.devlopers.booking.dto.BookingResponse;
import uz.devlopers.booking.entity.Booking;

@Component
public class BookingMapper {

    /** The hold token is intentionally not part of the response. */
    public BookingResponse toResponse(Booking booking) {
        return new BookingResponse(
                booking.getId(),
                booking.getUserId(),
                booking.getEventId(),
                booking.getSeatId(),
                booking.getAmountMinor(),
                booking.getCurrency(),
                booking.getStatus(),
                booking.getExpiresAt(),
                booking.getPaymentId(),
                booking.getTicketId(),
                booking.getRefundReason(),
                booking.getCreatedAt(),
                booking.getUpdatedAt());
    }
}
