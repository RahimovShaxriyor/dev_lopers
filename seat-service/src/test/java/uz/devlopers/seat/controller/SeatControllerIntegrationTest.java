package uz.devlopers.seat.controller;

import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uz.devlopers.common.security.TestJwts.service;
import static uz.devlopers.common.security.TestJwts.user;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import uz.devlopers.seat.TestcontainersConfiguration;
import uz.devlopers.common.security.Roles;
import uz.devlopers.seat.client.EventClient;
import uz.devlopers.seat.dto.EventSummary;
import uz.devlopers.seat.repository.SeatRepository;

@SpringBootTest(properties = {"seat.scheduling.enabled=false",
        "security.service-client.client-secret=test-service-secret-0123456789abcdef"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SeatControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SeatRepository seatRepository;

    @MockitoBean
    private EventClient eventClient;

    private long eventId;

    @BeforeEach
    void setUp() {
        eventId = ThreadLocalRandom.current().nextLong(1_000, 1_000_000_000);
        when(eventClient.getEvent(anyLong())).thenAnswer(inv -> new EventSummary(inv.getArgument(0), "PUBLISHED",
                Instant.now().plus(10, ChronoUnit.DAYS), "organizer-1"));
    }

    @Test
    void createListAndCheckAvailability() throws Exception {
        long seatId = createSeat("A", 1, 15_000_000);

        mockMvc.perform(get("/api/seats").param("eventId", String.valueOf(eventId)).param("availableOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].priceMinor").value(15_000_000))
                .andExpect(jsonPath("$[0].currency").value("UZS"));

        mockMvc.perform(get("/api/seats/{id}/availability", seatId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
    }

    @Test
    void duplicateSeatReturns409() throws Exception {
        createSeat("A", 1, 100);
        createSeatRequest("A", 1, 100)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_ALREADY_EXISTS"));
    }

    @Test
    void holdSellAndReleaseLifecycle() throws Exception {
        long seatId = createSeat("B", 7, 5_000_000);
        UUID token = UUID.randomUUID();
        Instant until = Instant.now().plus(10, ChronoUnit.MINUTES);

        hold(seatId, token, until)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.holdToken").value(token.toString()))
                .andExpect(jsonPath("$.priceMinor").value(5_000_000));

        // a retry with the same token is safe
        hold(seatId, token, until).andExpect(status().isOk());

        // another booking cannot take the seat
        hold(seatId, UUID.randomUUID(), until)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_NOT_AVAILABLE"));

        // only the holder can sell
        tokenCall(seatId, "sell", UUID.randomUUID())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_HOLD_MISMATCH"));
        tokenCall(seatId, "sell", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SOLD"));

        // a sold seat is never released
        tokenCall(seatId, "release", token).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/seats/{id}", seatId))
                .andExpect(jsonPath("$.status").value("SOLD"));
    }

    @Test
    void releaseMakesSeatAvailableAgain() throws Exception {
        long seatId = createSeat("C", 1, 100);
        UUID token = UUID.randomUUID();
        hold(seatId, token, Instant.now().plus(5, ChronoUnit.MINUTES)).andExpect(status().isOk());

        tokenCall(seatId, "release", token).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/seats/{id}/availability", seatId))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
    }

    @Test
    void expiredHoldCanBeTakenByAnotherBooking() throws Exception {
        long seatId = createSeat("D", 1, 100);
        Instant past = Instant.now().minus(1, ChronoUnit.MINUTES);
        // simulate an old hold that expired a minute ago (longer than the 30s grace)
        Instant longAgo = past.minus(10, ChronoUnit.MINUTES);
        seatRepository.hold(seatId, UUID.randomUUID(), past, longAgo, longAgo);

        mockMvc.perform(get("/api/seats/{id}", seatId)).andExpect(jsonPath("$.status").value("AVAILABLE"));
        hold(seatId, UUID.randomUUID(), Instant.now().plus(5, ChronoUnit.MINUTES)).andExpect(status().isOk());
    }

    @Test
    void holdInGracePeriodStillBelongsToItsBooking() throws Exception {
        long seatId = createSeat("D", 2, 100);
        UUID owner = UUID.randomUUID();
        Instant justExpired = Instant.now().minus(5, ChronoUnit.SECONDS);
        Instant longAgo = justExpired.minus(10, ChronoUnit.MINUTES);
        // the deadline passed 5 seconds ago: still inside the 30s grace
        seatRepository.hold(seatId, owner, justExpired, longAgo, longAgo);

        mockMvc.perform(get("/api/seats/{id}", seatId)).andExpect(jsonPath("$.status").value("HELD"));
        hold(seatId, UUID.randomUUID(), Instant.now().plus(5, ChronoUnit.MINUTES))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_NOT_AVAILABLE"));
        // the payment that started before the deadline can still buy the seat
        tokenCall(seatId, "sell", owner).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SOLD"));
    }

    @Test
    void holderExtendsItsHoldButNobodyElseCanAndALostHoldIsNotRetaken() throws Exception {
        long seatId = createSeat("E", 1, 100);
        UUID owner = UUID.randomUUID();
        hold(seatId, owner, Instant.now().plus(1, ChronoUnit.MINUTES)).andExpect(status().isOk());

        Instant later = Instant.now().plus(15, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS);
        extend(seatId, owner, later)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.heldUntil").value(later.toString()));
        extend(seatId, UUID.randomUUID(), later)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_HOLD_MISMATCH"));
        extend(seatId, owner, Instant.now().plus(2, ChronoUnit.HOURS))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_HOLD_TIME"));

        // a hold that expired beyond the grace period (or was released) is not taken back by extend
        long otherSeat = createSeat("E", 2, 100);
        UUID lateOwner = UUID.randomUUID();
        Instant longAgo = Instant.now().minus(20, ChronoUnit.MINUTES);
        seatRepository.hold(otherSeat, lateOwner, Instant.now().minus(1, ChronoUnit.MINUTES), longAgo, longAgo);
        extend(otherSeat, lateOwner, later).andExpect(status().isConflict());
        tokenCall(seatId, "release", owner).andExpect(status().isNoContent());
        extend(seatId, owner, later).andExpect(status().isConflict());
    }

    @Test
    void seatInternalApiIsOnlyForBookingService() throws Exception {
        long seatId = createSeat("F", 1, 100);
        String body = """
                {"holdToken":"%s","heldUntil":"%s"}
                """.formatted(UUID.randomUUID(), Instant.now().plus(5, ChronoUnit.MINUTES));
        for (String action : new String[] {"hold", "extend"}) {
            mockMvc.perform(post("/internal/seats/{id}/" + action, seatId).with(service("payment-service"))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        mockMvc.perform(post("/internal/seats/{id}/sell", seatId).with(service("ticket-service"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"holdToken\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void holdIsRejectedForEventThatIsNotOpen() throws Exception {
        long seatId = createSeat("E", 1, 100);
        when(eventClient.getEvent(eventId)).thenReturn(new EventSummary(eventId, "CANCELLED",
                Instant.now().plus(1, ChronoUnit.DAYS), "organizer-1"));

        hold(seatId, UUID.randomUUID(), Instant.now().plus(5, ChronoUnit.MINUTES))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_BOOKABLE"));
    }

    @Test
    void cancelledEventStopsPaymentsInFlightAndRefundReturnsTheSeat() throws Exception {
        long extendSeat = createSeat("K", 1, 100);
        long sellSeat = createSeat("K", 2, 100);
        UUID extendToken = UUID.randomUUID();
        UUID sellToken = UUID.randomUUID();
        Instant until = Instant.now().plus(5, ChronoUnit.MINUTES);
        hold(extendSeat, extendToken, until).andExpect(status().isOk());
        hold(sellSeat, sellToken, until).andExpect(status().isOk());

        when(eventClient.getEvent(eventId)).thenReturn(new EventSummary(eventId, "CANCELLED",
                Instant.now().plus(1, ChronoUnit.DAYS), "organizer-1"));
        // a payment that starts or charges after the cancellation can neither keep nor buy the seat
        extend(extendSeat, extendToken, until.plus(5, ChronoUnit.MINUTES))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_BOOKABLE"));
        tokenCall(sellSeat, "sell", sellToken)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_BOOKABLE"));
        mockMvc.perform(get("/api/seats/{id}", sellSeat)).andExpect(jsonPath("$.status").value("HELD"));
    }

    @Test
    void retryOfASaleThatHappenedBeforeTheCancellationIsAnsweredAsBefore() throws Exception {
        long seatId = createSeat("K", 3, 100);
        UUID token = UUID.randomUUID();
        hold(seatId, token, Instant.now().plus(5, ChronoUnit.MINUTES)).andExpect(status().isOk());
        tokenCall(seatId, "sell", token).andExpect(status().isOk());

        when(eventClient.getEvent(eventId)).thenReturn(new EventSummary(eventId, "CANCELLED",
                Instant.now().plus(1, ChronoUnit.DAYS), "organizer-1"));
        tokenCall(seatId, "sell", token).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SOLD"));
        tokenCall(seatId, "sell", UUID.randomUUID()).andExpect(status().isConflict());
    }

    @Test
    void refundedSeatGoesBackOnSaleOnlyForItsBuyerAndOnlyOnce() throws Exception {
        long seatId = createSeat("L", 1, 100);
        UUID buyer = UUID.randomUUID();
        hold(seatId, buyer, Instant.now().plus(5, ChronoUnit.MINUTES)).andExpect(status().isOk());
        tokenCall(seatId, "sell", buyer).andExpect(status().isOk());

        tokenCall(seatId, "return", UUID.randomUUID()).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/seats/{id}", seatId)).andExpect(jsonPath("$.status").value("SOLD"));

        tokenCall(seatId, "return", buyer).andExpect(status().isNoContent());
        tokenCall(seatId, "return", buyer).andExpect(status().isNoContent()); // idempotent
        mockMvc.perform(get("/api/seats/{id}", seatId)).andExpect(jsonPath("$.status").value("AVAILABLE"));
        mockMvc.perform(post("/internal/seats/{id}/return", seatId).with(service("payment-service"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"holdToken\":\"" + buyer + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void seatsOfADraftAreHiddenFromEverybodyButItsOrganizerAndAdmins() throws Exception {
        long seatId = createSeat("M", 1, 7_000_000);
        when(eventClient.getEvent(eventId)).thenReturn(new EventSummary(eventId, "DRAFT",
                Instant.now().plus(3, ChronoUnit.DAYS), "organizer-1"));
        String event = String.valueOf(eventId);

        mockMvc.perform(get("/api/seats").param("eventId", event))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"));
        mockMvc.perform(get("/api/seats/{id}", seatId)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/seats/{id}/availability", seatId)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/seats").param("eventId", event)
                        .with(user("organizer-2", Roles.USER, Roles.ORGANIZER)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/seats").param("eventId", event).with(user("organizer-1", Roles.USER, Roles.ORGANIZER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].priceMinor").value(7_000_000));
        mockMvc.perform(get("/api/seats").param("eventId", event).with(user("admin-1", Roles.USER, Roles.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void anEventHasABoundedNumberOfSeats() throws Exception {
        StringBuilder seats = new StringBuilder();
        for (int i = 1; i <= 500; i++) {
            seats.append(i == 1 ? "" : ",").append("{\"rowLabel\":\"R\",\"seatNumber\":").append(i)
                    .append(",\"priceMinor\":100}");
        }
        // the limit is 5000: ten full requests fit, the eleventh does not
        for (int batch = 0; batch < 10; batch++) {
            String body = "{\"eventId\":" + eventId + ",\"seats\":["
                    + seats.toString().replace("\"R\"", "\"R" + batch + "\"") + "]}";
            mockMvc.perform(post("/api/seats").with(user("organizer-1", Roles.USER, Roles.ORGANIZER))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isCreated());
        }
        createSeatRequest("X", 1, 100)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_LIMIT_REACHED"));
        mockMvc.perform(get("/api/seats").param("eventId", String.valueOf(eventId)))
                .andExpect(jsonPath("$.length()").value(5000));
    }

    @Test
    void summaryGivesPricesAndFreeSeatsOfVisibleEventsOnly() throws Exception {
        long busy = eventId;
        long soldOut = eventId + 1;
        long draft = eventId + 2;
        long unknown = eventId + 3;
        long empty = eventId + 4;
        when(eventClient.getEvents(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return ids.stream().filter(id -> id != unknown)
                    .map(id -> new EventSummary(id, id == draft ? "DRAFT" : "PUBLISHED",
                            Instant.now().plus(5, ChronoUnit.DAYS), "organizer-1"))
                    .toList();
        });
        long cheap = createSeatFor(busy, "A", 1, 10_000_000);
        long middle = createSeatFor(busy, "A", 2, 20_000_000);
        createSeatFor(busy, "A", 3, 30_000_000);
        long expired = createSeatFor(busy, "A", 4, 25_000_000);
        UUID buyer = UUID.randomUUID();
        hold(cheap, buyer, Instant.now().plus(5, ChronoUnit.MINUTES)).andExpect(status().isOk());
        tokenCall(cheap, "sell", buyer).andExpect(status().isOk());
        hold(middle, UUID.randomUUID(), Instant.now().plus(5, ChronoUnit.MINUTES)).andExpect(status().isOk());
        // a hold that ended long ago counts as free
        Instant longAgo = Instant.now().minus(20, ChronoUnit.MINUTES);
        seatRepository.hold(expired, UUID.randomUUID(), Instant.now().minus(5, ChronoUnit.MINUTES), longAgo, longAgo);
        long last = createSeatFor(soldOut, "B", 1, 50_000_000);
        UUID lastBuyer = UUID.randomUUID();
        hold(last, lastBuyer, Instant.now().plus(5, ChronoUnit.MINUTES)).andExpect(status().isOk());
        tokenCall(last, "sell", lastBuyer).andExpect(status().isOk());
        createSeatFor(draft, "C", 1, 7_000_000);
        String ids = busy + "," + soldOut + "," + draft + "," + unknown + "," + empty;

        mockMvc.perform(get("/api/seats/summary").param("eventIds", ids))
                .andExpect(status().isOk())
                // the draft (anonymous caller) and the unknown event are left out; the order follows the request
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].eventId").value(busy))
                .andExpect(jsonPath("$[0].minPriceMinor").value(10_000_000))
                .andExpect(jsonPath("$[0].maxPriceMinor").value(30_000_000))
                .andExpect(jsonPath("$[0].minAvailablePriceMinor").value(25_000_000))
                .andExpect(jsonPath("$[0].currency").value("UZS"))
                .andExpect(jsonPath("$[0].totalSeats").value(4))
                .andExpect(jsonPath("$[0].availableSeats").value(2))
                .andExpect(jsonPath("$[1].eventId").value(soldOut))
                .andExpect(jsonPath("$[1].availableSeats").value(0))
                .andExpect(jsonPath("$[1].totalSeats").value(1))
                .andExpect(jsonPath("$[1].minAvailablePriceMinor").doesNotExist())
                .andExpect(jsonPath("$[1].minPriceMinor").value(50_000_000))
                .andExpect(jsonPath("$[2].eventId").value(empty))
                .andExpect(jsonPath("$[2].totalSeats").value(0))
                .andExpect(jsonPath("$[2].minPriceMinor").doesNotExist());
        mockMvc.perform(get("/api/seats/summary").param("eventIds", ids)
                        .with(user("organizer-2", Roles.USER, Roles.ORGANIZER)))
                .andExpect(jsonPath("$.length()").value(3));
        mockMvc.perform(get("/api/seats/summary").param("eventIds", ids)
                        .with(user("organizer-1", Roles.USER, Roles.ORGANIZER)))
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[2].eventId").value(draft))
                .andExpect(jsonPath("$[2].minPriceMinor").value(7_000_000));
        mockMvc.perform(get("/api/seats/summary").param("eventIds", String.valueOf(draft)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void summaryAsksForAtMostOneHundredEvents() throws Exception {
        String tooMany = LongStream.rangeClosed(1, 101).mapToObj(String::valueOf).collect(Collectors.joining(","));
        mockMvc.perform(get("/api/seats/summary").param("eventIds", tooMany))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/api/seats/summary"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
        mockMvc.perform(get("/api/seats/summary").param("eventIds", "1,abc"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/seats/summary").param("eventIds", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void holdTimeMustBeInTheFuture() throws Exception {
        long seatId = createSeat("F", 1, 100);
        hold(seatId, UUID.randomUUID(), Instant.now().minus(1, ChronoUnit.MINUTES))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_HOLD_TIME"));
    }

    @Test
    void negativePriceIsRejected() throws Exception {
        createSeatRequest("G", 1, -5)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void unknownSeatReturns404() throws Exception {
        mockMvc.perform(get("/api/seats/{id}", 987_654_321L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SEAT_NOT_FOUND"));
    }

    private long createSeat(String row, int number, long priceMinor) throws Exception {
        String response = createSeatRequest(row, number, priceMinor)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(response, "$[0].id")).longValue();
    }

    @Test
    void onlyStaffCreatesSeatsAndOnlyServicesHold() throws Exception {
        String body = """
                {"eventId":%d,"seats":[{"rowLabel":"Z","seatNumber":1,"priceMinor":100}]}
                """.formatted(eventId);
        mockMvc.perform(post("/api/seats").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/seats").with(user("user-1")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/internal/seats/{id}/hold", 1).with(user("user-1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"holdToken\":\"" + UUID.randomUUID() + "\",\"heldUntil\":\"2030-01-01T00:00:00Z\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyTheEventOrganizerOrAnAdminAddsSeats() throws Exception {
        createSeatRequest("H", 1, 100, user("organizer-2", Roles.USER, Roles.ORGANIZER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"));
        mockMvc.perform(get("/api/seats").param("eventId", String.valueOf(eventId)))
                .andExpect(jsonPath("$.length()").value(0));

        createSeatRequest("H", 1, 100, user("admin-1", Roles.USER, Roles.ADMIN)).andExpect(status().isCreated());
        createSeatRequest("H", 2, 100).andExpect(status().isCreated());
    }

    @Test
    void organizerAddsSeatsToOwnDraftButNotToAdminOwnedEvent() throws Exception {
        when(eventClient.getEvent(eventId)).thenReturn(new EventSummary(eventId, "DRAFT",
                Instant.now().plus(3, ChronoUnit.DAYS), "organizer-1"));
        createSeatRequest("I", 1, 100).andExpect(status().isCreated());

        long adminOwned = eventId + 1;
        when(eventClient.getEvent(adminOwned)).thenReturn(new EventSummary(adminOwned, "PUBLISHED",
                Instant.now().plus(3, ChronoUnit.DAYS), null));
        String body = """
                {"eventId":%d,"seats":[{"rowLabel":"I","seatNumber":1,"priceMinor":100}]}
                """.formatted(adminOwned);
        mockMvc.perform(post("/api/seats").with(user("organizer-1", Roles.USER, Roles.ORGANIZER))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/seats").with(user("admin-1", Roles.USER, Roles.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    private long createSeatFor(long event, String row, int number, long priceMinor) throws Exception {
        String body = """
                {"eventId":%d,"seats":[{"rowLabel":"%s","seatNumber":%d,"priceMinor":%d}]}
                """.formatted(event, row, number, priceMinor);
        String response = mockMvc.perform(post("/api/seats").with(user("organizer-1", Roles.USER, Roles.ORGANIZER))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(response, "$[0].id")).longValue();
    }

    private ResultActions createSeatRequest(String row, int number, long priceMinor) throws Exception {
        return createSeatRequest(row, number, priceMinor, user("organizer-1", Roles.USER, Roles.ORGANIZER));
    }

    private ResultActions createSeatRequest(String row, int number, long priceMinor, JwtRequestPostProcessor staff)
            throws Exception {
        String body = """
                {"eventId":%d,"seats":[{"rowLabel":"%s","seatNumber":%d,"priceMinor":%d}]}
                """.formatted(eventId, row, number, priceMinor);
        return mockMvc.perform(post("/api/seats").with(staff).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions hold(long seatId, UUID token, Instant until) throws Exception {
        String body = """
                {"holdToken":"%s","heldUntil":"%s"}
                """.formatted(token, until);
        return mockMvc.perform(post("/internal/seats/{id}/hold", seatId).with(service("booking-service"))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions extend(long seatId, UUID token, Instant until) throws Exception {
        String body = """
                {"holdToken":"%s","heldUntil":"%s"}
                """.formatted(token, until);
        return mockMvc.perform(post("/internal/seats/{id}/extend", seatId).with(service("booking-service"))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions tokenCall(long seatId, String action, UUID token) throws Exception {
        return mockMvc.perform(post("/internal/seats/{id}/" + action, seatId).with(service("booking-service"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"holdToken\":\"" + token + "\"}"));
    }
}
