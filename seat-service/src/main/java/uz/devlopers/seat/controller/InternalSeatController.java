package uz.devlopers.seat.controller;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.seat.dto.HoldSeatRequest;
import uz.devlopers.seat.dto.SeatHoldResponse;
import uz.devlopers.seat.dto.SeatResponse;
import uz.devlopers.seat.dto.SeatTokenRequest;
import uz.devlopers.seat.service.SeatService;

/**
 * Service-to-service API used by booking-service. The gateway does NOT route /internal/**,
 * so external clients cannot hold, sell or release seats directly.
 */
@Hidden
@RestController
@RequestMapping("/internal/seats")
public class InternalSeatController {

    private final SeatService seatService;

    public InternalSeatController(SeatService seatService) {
        this.seatService = seatService;
    }

    @PostMapping("/{id}/hold")
    public SeatHoldResponse hold(@PathVariable Long id, @Valid @RequestBody HoldSeatRequest request) {
        return seatService.hold(id, request);
    }

    /** Booking-service started a payment: the same holder keeps the seat longer (same token). */
    @PostMapping("/{id}/extend")
    public SeatHoldResponse extend(@PathVariable Long id, @Valid @RequestBody HoldSeatRequest request) {
        return seatService.extendHold(id, request);
    }

    @PostMapping("/{id}/sell")
    public SeatResponse sell(@PathVariable Long id, @Valid @RequestBody SeatTokenRequest request) {
        return seatService.sell(id, request.holdToken());
    }

    /** The booking was refunded: the sold seat goes back on sale. Idempotent. */
    @PostMapping("/{id}/return")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void returnSold(@PathVariable Long id, @Valid @RequestBody SeatTokenRequest request) {
        seatService.returnSold(id, request.holdToken());
    }

    @PostMapping("/{id}/release")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@PathVariable Long id, @Valid @RequestBody SeatTokenRequest request) {
        seatService.release(id, request.holdToken());
    }
}
