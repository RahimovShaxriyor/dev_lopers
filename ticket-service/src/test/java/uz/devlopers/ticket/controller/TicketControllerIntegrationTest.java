package uz.devlopers.ticket.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uz.devlopers.common.security.TestJwts.service;
import static uz.devlopers.common.security.TestJwts.user;

import com.jayway.jsonpath.JsonPath;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import javax.sql.DataSource;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import uz.devlopers.ticket.TestcontainersConfiguration;
import uz.devlopers.common.security.Roles;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.ticket.client.EventClient;
import uz.devlopers.ticket.dto.EventSummary;
import uz.devlopers.ticket.dto.IssueTicketRequest;
import uz.devlopers.ticket.dto.TicketValidationResponse;
import uz.devlopers.ticket.dto.ValidateTicketRequest;
import uz.devlopers.ticket.entity.TicketStatus;
import uz.devlopers.ticket.migration.V3__RekeyLegacyQrTokens;
import uz.devlopers.ticket.service.QrTokens;
import uz.devlopers.ticket.repository.TicketRepository;
import uz.devlopers.ticket.service.TicketService;

@SpringBootTest(properties = {"ticket.qr.secret=test-qr-secret-0123456789abcdef0123456789",
        "security.service-client.client-secret=test-service-secret-0123456789abcdef"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TicketControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TicketService ticketService;

    @Autowired
    private TicketRepository ticketRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private V3__RekeyLegacyQrTokens rekeyMigration;

    @MockitoBean
    private EventClient eventClient;

    @BeforeEach
    void setUp() {
        // "staff-1" organizes every event unless a test says otherwise
        when(eventClient.getEvent(anyLong())).thenAnswer(inv -> new EventSummary(inv.getArgument(0), "staff-1"));
    }

    @Test
    void issueIsIdempotentAndTicketCanBeRead() throws Exception {
        long bookingId = randomId();
        String first = issue(bookingId, "user-1", 1, 10)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("VALID"))
                .andReturn().getResponse().getContentAsString();
        String ticketId = JsonPath.read(first, "$.id");
        String qrToken = JsonPath.read(first, "$.qrToken");
        assertThat(qrToken).hasSize(43);

        // same booking again -> same ticket, 200
        issue(bookingId, "user-1", 1, 10)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ticketId));

        mockMvc.perform(get("/api/tickets/{id}", ticketId).with(user("user-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId").value(bookingId));
        mockMvc.perform(get("/api/tickets").param("bookingId", String.valueOf(bookingId)).with(user("user-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ticketId));

        // only the hash of the token is stored
        var stored = ticketRepository.findByBookingId(bookingId).orElseThrow();
        assertThat(stored.getQrTokenHash()).isEqualTo(QrTokens.hash(qrToken)).isNotEqualTo(qrToken);
    }

    @Test
    void legacyPlainTokensAreRekeyedAndTheColumnDropped() throws Exception {
        assertThat(legacyColumnExists()).as("V3 dropped legacy_qr_token").isFalse();

        // replay V3 on a ticket stored the pre-V2 way
        long bookingId = randomId();
        String body = issue(bookingId, "user-1", 7, 10).andReturn().getResponse().getContentAsString();
        String ticketId = JsonPath.read(body, "$.id");
        String newToken = JsonPath.read(body, "$.qrToken");
        try {
            jdbcTemplate.execute("ALTER TABLE tickets ADD COLUMN legacy_qr_token VARCHAR(64)");
            jdbcTemplate.update("UPDATE tickets SET legacy_qr_token = 'old-plain', qr_token_hash = ? WHERE id = ?",
                    QrTokens.hash("old-plain"), UUID.fromString(ticketId));
            try (Connection connection = dataSource.getConnection()) {
                rekeyMigration.migrate(new Context() {
                    @Override
                    public Configuration getConfiguration() {
                        return null;
                    }

                    @Override
                    public Connection getConnection() {
                        return connection;
                    }
                });
            }
            assertThat(legacyColumnExists()).as("migrate() dropped the column").isFalse();
        } finally {
            // never leave the shared test schema changed, even if the migration fails
            jdbcTemplate.execute("ALTER TABLE tickets DROP COLUMN IF EXISTS legacy_qr_token");
        }

        validate("old-plain", 7).andExpect(jsonPath("$.reason").value("UNKNOWN_TOKEN"));
        validate(newToken, 7).andExpect(jsonPath("$.valid").value(true));
    }

    private boolean legacyColumnExists() {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_name = 'tickets' AND column_name = 'legacy_qr_token'
                """, Integer.class);
        return count != null && count > 0;
    }

    @Test
    void ticketIsUsedOnceAndSecondScanIsRefused() throws Exception {
        long bookingId = randomId();
        String body = issue(bookingId, "user-1", 7, 10).andReturn().getResponse().getContentAsString();
        String ticketId = JsonPath.read(body, "$.id");
        String qrToken = JsonPath.read(body, "$.qrToken");

        String first = validate(qrToken, 7)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.reason").doesNotExist())
                .andExpect(jsonPath("$.ticketId").value(ticketId))
                .andExpect(jsonPath("$.status").value("USED"))
                .andExpect(jsonPath("$.usedAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String usedAt = JsonPath.read(first, "$.usedAt");

        validate(qrToken, 7)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.reason").value("TICKET_ALREADY_USED"))
                .andExpect(jsonPath("$.status").value("USED"))
                .andExpect(jsonPath("$.usedAt").value(usedAt));

        var stored = ticketRepository.findByBookingId(bookingId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(TicketStatus.USED);
        assertThat(stored.getUsedBy()).isEqualTo("staff-1");
        // the owner still sees the same QR afterwards
        mockMvc.perform(get("/api/tickets/{id}", ticketId).with(user("user-1")))
                .andExpect(jsonPath("$.qrToken").value(qrToken))
                .andExpect(jsonPath("$.status").value("USED"));
    }

    @Test
    void ticketOfAnotherEventIsRefusedAndStaysValid() throws Exception {
        long bookingId = randomId();
        String body = issue(bookingId, "user-1", 7, 10).andReturn().getResponse().getContentAsString();
        String qrToken = JsonPath.read(body, "$.qrToken");

        validate(qrToken, 8)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.reason").value("WRONG_EVENT"))
                // nothing that would let the scanner retry with the right event
                .andExpect(jsonPath("$.eventId").doesNotExist())
                .andExpect(jsonPath("$.ticketId").doesNotExist());
        assertThat(ticketRepository.findByBookingId(bookingId).orElseThrow().getStatus())
                .isEqualTo(TicketStatus.VALID);

        validate(qrToken, 7).andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void cancelledTicketIsRefusedAtTheEntranceAndCancelIsIdempotent() throws Exception {
        long bookingId = randomId();
        String body = issue(bookingId, "user-1", 7, 10).andReturn().getResponse().getContentAsString();
        String ticketId = JsonPath.read(body, "$.id");
        String qrToken = JsonPath.read(body, "$.qrToken");

        cancel(ticketId, bookingId + 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TICKET_BOOKING_MISMATCH"));
        cancel(ticketId, bookingId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        cancel(ticketId, bookingId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        validate(qrToken, 7)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.reason").value("TICKET_CANCELLED"))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(post("/internal/tickets/{id}/cancel", ticketId).with(service("payment-service"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"bookingId\":" + bookingId + "}"))
                .andExpect(status().isForbidden());
        cancel(UUID.randomUUID().toString(), bookingId).andExpect(status().isNotFound());
    }

    @Test
    void usedTicketCannotBeCancelled() throws Exception {
        long bookingId = randomId();
        String body = issue(bookingId, "user-1", 7, 10).andReturn().getResponse().getContentAsString();
        validate(JsonPath.read(body, "$.qrToken"), 7).andExpect(jsonPath("$.valid").value(true));

        cancel(JsonPath.read(body, "$.id"), bookingId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TICKET_ALREADY_USED"));
    }

    @Test
    void ownTicketsAreListedNewestFirstWithPaging() throws Exception {
        String owner = "lister-" + randomId();
        String older = JsonPath.read(issue(randomId(), owner, 7, 1).andReturn().getResponse().getContentAsString(), "$.id");
        Thread.sleep(5);
        String newer = JsonPath.read(issue(randomId(), owner, 7, 2).andReturn().getResponse().getContentAsString(), "$.id");
        issue(randomId(), "someone-else", 7, 3);

        mockMvc.perform(get("/api/tickets").param("size", "1").with(user(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].id").value(newer));
        mockMvc.perform(get("/api/tickets").param("page", "1").param("size", "1").with(user(owner)))
                .andExpect(jsonPath("$.items[0].id").value(older));
        mockMvc.perform(get("/api/tickets").param("size", "101").with(user(owner)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/tickets")).andExpect(status().isUnauthorized());
    }

    @Test
    void validateRequiresEventId() throws Exception {
        mockMvc.perform(post("/api/tickets/validate").with(user("staff-1", Roles.USER, Roles.ORGANIZER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrToken\":\"abc\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void concurrentScansOfOneQrLetInExactlyOnePerson() throws Exception {
        long bookingId = randomId();
        String body = issue(bookingId, "user-1", 7, 10).andReturn().getResponse().getContentAsString();
        String qrToken = JsonPath.read(body, "$.qrToken");
        ValidateTicketRequest request = new ValidateTicketRequest(qrToken, 7L);
        CountDownLatch start = new CountDownLatch(1);
        List<TicketValidationResponse> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<TicketValidationResponse>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                CurrentUser staff = i % 2 == 0
                        ? new CurrentUser("staff-1", Set.of(Roles.USER, Roles.ORGANIZER))
                        : new CurrentUser("admin-" + i, Set.of(Roles.USER, Roles.ADMIN));
                futures.add(pool.submit(() -> {
                    start.await();
                    return ticketService.validate(request, staff);
                }));
            }
            start.countDown();
            for (Future<TicketValidationResponse> future : futures) {
                results.add(future.get());
            }
        }
        assertThat(results).filteredOn(TicketValidationResponse::valid).hasSize(1);
        assertThat(results).filteredOn(result -> !result.valid())
                .hasSize(7)
                .allSatisfy(result -> assertThat(result.reason()).isEqualTo("TICKET_ALREADY_USED"));
    }

    @Test
    void onlyOwnerOrAdminSeesTicketAndOnlyStaffValidates() throws Exception {
        long bookingId = randomId();
        String body = issue(bookingId, "user-1", 1, 10).andReturn().getResponse().getContentAsString();
        String ticketId = JsonPath.read(body, "$.id");
        String qrToken = JsonPath.read(body, "$.qrToken");

        mockMvc.perform(get("/api/tickets/{id}", ticketId)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/tickets/{id}", ticketId).with(user("user-2")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TICKET_NOT_FOUND"));
        mockMvc.perform(get("/api/tickets").param("bookingId", String.valueOf(bookingId)).with(user("user-2")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/tickets/{id}", ticketId).with(user("admin-1", Roles.USER, Roles.ADMIN)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/tickets/validate").with(user("user-1")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrToken\":\"" + qrToken + "\",\"eventId\":1}"))
                .andExpect(status().isForbidden());
        // a user cannot issue tickets through the internal API
        mockMvc.perform(post("/internal/tickets").with(user("user-1")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":1,\"userId\":\"user-1\",\"eventId\":1,\"seatId\":1}"))
                .andExpect(status().isForbidden());
        // neither can another service: only booking-service issues tickets
        mockMvc.perform(post("/internal/tickets").with(service("payment-service")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":1,\"userId\":\"user-1\",\"eventId\":1,\"seatId\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void onlyTheEventOrganizerOrAnAdminChecksItsTickets() throws Exception {
        long eventId = randomId();
        when(eventClient.getEvent(eventId)).thenReturn(new EventSummary(eventId, "organizer-a"));
        String body = issue(randomId(), "user-1", eventId, 10).andReturn().getResponse().getContentAsString();
        String scan = "{\"qrToken\":\"%s\",\"eventId\":%d}".formatted(JsonPath.read(body, "$.qrToken"), eventId);

        // another organizer cannot check in (and so cannot use up) a ticket of this event
        mockMvc.perform(post("/api/tickets/validate").with(user("staff-1", Roles.USER, Roles.ORGANIZER))
                        .contentType(MediaType.APPLICATION_JSON).content(scan))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertThat(ticketRepository.findByQrTokenHash(QrTokens.hash(JsonPath.read(body, "$.qrToken"))).orElseThrow()
                .getStatus()).isEqualTo(TicketStatus.VALID);

        mockMvc.perform(post("/api/tickets/validate").with(user("organizer-a", Roles.USER, Roles.ORGANIZER))
                        .contentType(MediaType.APPLICATION_JSON).content(scan))
                .andExpect(jsonPath("$.valid").value(true));
        mockMvc.perform(post("/api/tickets/validate").with(user("admin-1", Roles.USER, Roles.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(scan))
                .andExpect(jsonPath("$.reason").value("TICKET_ALREADY_USED"));
        // the owner is asked once and remembered; admins never need it
        verify(eventClient, times(1)).getEvent(eventId);
    }

    @Test
    void eventsWithoutOwnerOrUnknownAreCheckedOnlyByAdmins() throws Exception {
        long adminOwned = randomId();
        long unknown = randomId();
        when(eventClient.getEvent(adminOwned)).thenReturn(new EventSummary(adminOwned, null));
        when(eventClient.getEvent(unknown)).thenThrow(new NotFoundException("EVENT_NOT_FOUND", "no"));

        for (long eventId : new long[] {adminOwned, unknown}) {
            mockMvc.perform(post("/api/tickets/validate").with(user("staff-1", Roles.USER, Roles.ORGANIZER))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"qrToken\":\"x\",\"eventId\":%d}".formatted(eventId)))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/tickets/validate").with(user("admin-1", Roles.USER, Roles.ADMIN))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"qrToken\":\"x\",\"eventId\":%d}".formatted(eventId)))
                    .andExpect(jsonPath("$.reason").value("UNKNOWN_TOKEN"));
        }
    }

    @Test
    void sameBookingWithDifferentDataIsRejected() throws Exception {
        long bookingId = randomId();
        issue(bookingId, "user-1", 1, 10).andExpect(status().isCreated());
        issue(bookingId, "user-2", 1, 10)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TICKET_BOOKING_MISMATCH"));
    }

    @Test
    void unknownQrTokenIsNotValid() throws Exception {
        validate("no-such-token", 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.reason").value("UNKNOWN_TOKEN"));
    }

    @Test
    void unknownTicketReturns404() throws Exception {
        mockMvc.perform(get("/api/tickets/{id}", "00000000-0000-0000-0000-000000000000").with(user("user-1")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TICKET_NOT_FOUND"));
        mockMvc.perform(get("/api/tickets/{id}", "not-a-uuid").with(user("user-1")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void concurrentIssueCreatesOnlyOneTicket() throws Exception {
        long bookingId = randomId();
        IssueTicketRequest request = new IssueTicketRequest(bookingId, "user-1", 1L, 10L);
        CountDownLatch start = new CountDownLatch(1);
        Set<Object> ids = new HashSet<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<TicketService.IssueResult>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return ticketService.issue(request);
                }));
            }
            start.countDown();
            for (Future<TicketService.IssueResult> future : futures) {
                ids.add(future.get().ticket().id());
            }
        }
        assertThat(ids).hasSize(1);
        assertThat(ticketRepository.findByBookingId(bookingId)).isPresent();
    }

    private ResultActions issue(long bookingId, String userId, long eventId, long seatId) throws Exception {
        String body = """
                {"bookingId":%d,"userId":"%s","eventId":%d,"seatId":%d}
                """.formatted(bookingId, userId, eventId, seatId);
        return mockMvc.perform(post("/internal/tickets").with(service("booking-service")).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions cancel(String ticketId, long bookingId) throws Exception {
        return mockMvc.perform(post("/internal/tickets/{id}/cancel", ticketId).with(service("booking-service"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"bookingId\":" + bookingId + "}"));
    }

    private ResultActions validate(String token, long eventId) throws Exception {
        return mockMvc.perform(post("/api/tickets/validate").with(user("staff-1", Roles.USER, Roles.ORGANIZER))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"qrToken\":\"%s\",\"eventId\":%d}".formatted(token, eventId)));
    }

    private static long randomId() {
        return ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
    }
}
