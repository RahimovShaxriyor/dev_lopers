package uz.devlopers.seat.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.common.security.Roles;
import uz.devlopers.seat.client.EventClient;
import uz.devlopers.seat.dto.CreateSeatsRequest;
import uz.devlopers.seat.dto.EventSummary;
import uz.devlopers.seat.dto.HoldSeatRequest;
import uz.devlopers.seat.dto.SeatItem;
import uz.devlopers.seat.entity.Seat;
import uz.devlopers.seat.entity.SeatStatus;
import uz.devlopers.seat.mapper.SeatMapper;
import uz.devlopers.seat.repository.SeatRepository;

@ExtendWith(MockitoExtension.class)
class SeatServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");
    private static final CurrentUser ORGANIZER = new CurrentUser("organizer-1", Set.of(Roles.USER, Roles.ORGANIZER));

    @Mock
    private SeatRepository seatRepository;

    @Mock
    private EventClient eventClient;

    private SeatService seatService;

    @BeforeEach
    void setUp() {
        seatService = new SeatService(seatRepository, new SeatMapper(), eventClient,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(30), Duration.ofSeconds(30), 5000);
    }

    @Test
    void holdLongerThanMaximumIsRejected() {
        HoldSeatRequest request = new HoldSeatRequest(UUID.randomUUID(), NOW.plus(Duration.ofHours(2)));

        assertThatThrownBy(() -> seatService.hold(1L, request))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("code", "INVALID_HOLD_TIME");
        verifyNoInteractions(eventClient);
    }

    @Test
    void zeroUpdatedRowsMeansSeatIsTaken() {
        Seat seat = seat(5L);
        when(seatRepository.findById(1L)).thenReturn(Optional.of(seat));
        when(eventClient.getEvent(5L)).thenReturn(new EventSummary(5L, "PUBLISHED", NOW.plus(Duration.ofDays(1)),
                "organizer-1"));
        when(seatRepository.hold(eq(1L), any(), any(), eq(NOW.minusSeconds(30)), eq(NOW))).thenReturn(0);

        assertThatThrownBy(() -> seatService.hold(1L, new HoldSeatRequest(UUID.randomUUID(), NOW.plusSeconds(60))))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("code", "SEAT_NOT_AVAILABLE");
    }

    @Test
    void pastEventIsNotBookable() {
        when(seatRepository.findById(1L)).thenReturn(Optional.of(seat(5L)));
        when(eventClient.getEvent(5L)).thenReturn(new EventSummary(5L, "PUBLISHED", NOW.minusSeconds(1),
                "organizer-1"));

        assertThatThrownBy(() -> seatService.hold(1L, new HoldSeatRequest(UUID.randomUUID(), NOW.plusSeconds(60))))
                .hasFieldOrPropertyWithValue("code", "EVENT_NOT_BOOKABLE");
        verify(seatRepository, never()).hold(anyLong(), any(), any(), any(), any());
    }

    @Test
    void duplicateSeatsInOneRequestAreRejected() {
        when(eventClient.getEvent(5L)).thenReturn(new EventSummary(5L, "DRAFT", NOW.plus(Duration.ofDays(1)),
                "organizer-1"));
        CreateSeatsRequest request = new CreateSeatsRequest(5L, null,
                List.of(new SeatItem("A", 1, 100L), new SeatItem(" A ", 1, 200L)));

        assertThatThrownBy(() -> seatService.createSeats(request, ORGANIZER))
                .hasFieldOrPropertyWithValue("code", "DUPLICATE_SEAT_IN_REQUEST");
    }

    @Test
    void seatsOfAnotherOrganizersEventAreRefusedAsNotFound() {
        when(eventClient.getEvent(5L)).thenReturn(new EventSummary(5L, "PUBLISHED", NOW.plus(Duration.ofDays(1)),
                "organizer-2"));
        CreateSeatsRequest request = new CreateSeatsRequest(5L, null, List.of(new SeatItem("A", 1, 100L)));

        assertThatThrownBy(() -> seatService.createSeats(request, ORGANIZER))
                .isInstanceOf(NotFoundException.class)
                .hasFieldOrPropertyWithValue("code", "EVENT_NOT_FOUND");
        verify(seatRepository, never()).saveAllAndFlush(any());
    }

    private static Seat seat(Long eventId) {
        Seat seat = new Seat();
        seat.setEventId(eventId);
        seat.setRowLabel("A");
        seat.setSeatNumber(1);
        seat.setCurrency("UZS");
        seat.setStatus(SeatStatus.AVAILABLE);
        return seat;
    }
}
