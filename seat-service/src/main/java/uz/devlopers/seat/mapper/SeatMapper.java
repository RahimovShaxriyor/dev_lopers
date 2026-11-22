package uz.devlopers.seat.mapper;

import java.time.Instant;
import org.springframework.stereotype.Component;
import uz.devlopers.seat.dto.SeatHoldResponse;
import uz.devlopers.seat.dto.SeatResponse;
import uz.devlopers.seat.entity.Seat;
import uz.devlopers.seat.entity.SeatStatus;

@Component
public class SeatMapper {

    public SeatResponse toResponse(Seat seat, Instant now) {
        boolean expiredHold = seat.getStatus() == SeatStatus.HELD && seat.isAvailableAt(now);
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
