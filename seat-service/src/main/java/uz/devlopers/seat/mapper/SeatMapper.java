package uz.devlopers.seat.mapper;

import java.time.Instant;
import org.springframework.stereotype.Component;
import uz.devlopers.seat.dto.SeatHoldResponse;
import uz.devlopers.seat.dto.SeatResponse;
import uz.devlopers.seat.entity.Seat;
import uz.devlopers.seat.entity.SeatStatus;

@Component
public class SeatMapper {

    /** @param expiredBefore holds that ended before this moment are shown as AVAILABLE */
    public SeatResponse toResponse(Seat seat, Instant expiredBefore) {
        boolean expiredHold = seat.getStatus() == SeatStatus.HELD && seat.isAvailableAt(expiredBefore);
        return new SeatResponse(
                seat.getId(),
                seat.getEventId(),
                seat.getRowLabel(),
                seat.getSeatNumber(),
                seat.getPriceMinor(),
                seat.getCurrency(),
                expiredHold ? SeatStatus.AVAILABLE : seat.getStatus(),
                expiredHold ? null : seat.getHeldUntil());
    }

    public SeatHoldResponse toHoldResponse(Seat seat) {
        return new SeatHoldResponse(
                seat.getId(),
                seat.getEventId(),
                seat.getRowLabel(),
                seat.getSeatNumber(),
                seat.getPriceMinor(),
                seat.getCurrency(),
                seat.getHoldToken(),
                seat.getHeldUntil());
    }
}
