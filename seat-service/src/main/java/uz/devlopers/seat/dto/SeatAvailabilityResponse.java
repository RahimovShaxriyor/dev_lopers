package uz.devlopers.seat.dto;

import uz.devlopers.seat.entity.SeatStatus;

public record SeatAvailabilityResponse(Long seatId, Long eventId, boolean available, SeatStatus status) {
}
