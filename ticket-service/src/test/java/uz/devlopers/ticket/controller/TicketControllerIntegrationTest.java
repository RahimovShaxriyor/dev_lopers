package uz.devlopers.ticket.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uz.devlopers.common.security.TestJwts.service;
import static uz.devlopers.common.security.TestJwts.user;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import uz.devlopers.ticket.TestcontainersConfiguration;
import uz.devlopers.common.security.Roles;
import uz.devlopers.ticket.dto.IssueTicketRequest;
import uz.devlopers.ticket.repository.TicketRepository;
import uz.devlopers.ticket.service.TicketService;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TicketControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TicketService ticketService;

    @Autowired
    private TicketRepository ticketRepository;

    @Test
    void issueIsIdempotentAndTicketCanBeReadAndValidated() throws Exception {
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

        validate(qrToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.ticketId").value(ticketId));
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
                        .content("{\"qrToken\":\"" + qrToken + "\"}"))
                .andExpect(status().isForbidden());
        // a user cannot issue tickets through the internal API
        mockMvc.perform(post("/internal/tickets").with(user("user-1")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":1,\"userId\":\"user-1\",\"eventId\":1,\"seatId\":1}"))
                .andExpect(status().isForbidden());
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
        validate("no-such-token")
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

    private ResultActions validate(String token) throws Exception {
        return mockMvc.perform(post("/api/tickets/validate").with(user("staff-1", Roles.USER, Roles.ORGANIZER))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"qrToken\":\"" + token + "\"}"));
    }

    private static long randomId() {
        return ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
    }
}
