package uz.devlopers.event.controller;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;
import static uz.devlopers.common.security.TestJwts.service;
import static uz.devlopers.common.security.TestJwts.user;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import uz.devlopers.event.TestcontainersConfiguration;
import uz.devlopers.event.entity.Event;
import uz.devlopers.event.entity.EventStatus;
import uz.devlopers.event.repository.EventRepository;
import uz.devlopers.event.service.EventCompletionJob;
import uz.devlopers.common.security.Roles;

@SpringBootTest(properties = "event.scheduling.enabled=false")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EventControllerIntegrationTest {

    private static final OffsetDateTime FUTURE =
            OffsetDateTime.now(ZoneOffset.ofHours(5)).plusDays(10).truncatedTo(ChronoUnit.SECONDS);

    private static final JwtRequestPostProcessor ORGANIZER = user("organizer-1", Roles.USER, Roles.ORGANIZER);
    private static final JwtRequestPostProcessor OTHER_ORGANIZER = user("organizer-2", Roles.USER, Roles.ORGANIZER);
    private static final JwtRequestPostProcessor ADMIN = user("admin-1", Roles.USER, Roles.ADMIN);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private EventCompletionJob completionJob;

    @Test
    void onlyOrganizersAndAdminsCanChangeEvents() throws Exception {
        String body = """
                {"title":"Rock Fest","venue":"Tashkent","startsAt":"%s"}
                """.formatted(FUTURE);
        mockMvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(post("/api/events").with(user("user-1")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(put("/api/events/{id}", 1).with(user("user-1")).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/events").with(user("admin-1", Roles.USER, Roles.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        // reading is open to everybody
        mockMvc.perform(get("/api/events")).andExpect(status().isOk());
    }

    @Test
    void createGetUpdateAndList() throws Exception {
        String body = """
                {"title":"Rock Fest","description":"Open air","venue":"Tashkent","startsAt":"%s","status":"PUBLISHED"}
                """.formatted(FUTURE);

        String created = mockMvc.perform(post("/api/events").with(ORGANIZER).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/api/events/")))
                .andExpect(jsonPath("$.title").value("Rock Fest"))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                // stored and returned in UTC
                .andExpect(jsonPath("$.startsAt").value(FUTURE.toInstant().toString()))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();

        mockMvc.perform(get("/api/events/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.venue").value("Tashkent"));

        String update = """
                {"title":"Rock Fest 2","venue":"Samarkand","startsAt":"%s","status":"CANCELLED"}
                """.formatted(FUTURE);
        mockMvc.perform(put("/api/events/{id}", id).with(ORGANIZER).contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Rock Fest 2"))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(get("/api/events").param("status", "CANCELLED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == %d)]".formatted(id)).exists());
    }

    @Test
    void cancelledEventCannotBeReopened() throws Exception {
        long id = createEvent(ORGANIZER, "PUBLISHED");
        update(ORGANIZER, id, FUTURE, "CANCELLED").andExpect(status().isOk());

        String reopen = """
                {"title":"Old","venue":"Tashkent","startsAt":"%s","status":"PUBLISHED"}
                """.formatted(FUTURE);
        mockMvc.perform(put("/api/events/{id}", id).with(ORGANIZER).contentType(MediaType.APPLICATION_JSON).content(reopen))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_STATUS_FINAL"));
    }

    @Test
    void invalidRequestReturns400WithFieldErrors() throws Exception {
        String body = """
                {"title":"","venue":"Tashkent","startsAt":"2020-01-01T10:00:00+05:00"}
                """;
        mockMvc.perform(post("/api/events").with(ORGANIZER).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.title").exists())
                .andExpect(jsonPath("$.errors.startsAt").exists());
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        mockMvc.perform(post("/api/events").with(ORGANIZER).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void unknownEventReturns404() throws Exception {
        mockMvc.perform(get("/api/events/{id}", 999_999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void pageSizeIsLimited() throws Exception {
        mockMvc.perform(get("/api/events").param("size", "1000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // a huge page number must be a 400, not a 500 (page * size overflow)
        mockMvc.perform(get("/api/events").param("page", "99999999").param("size", "100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void onlyTheOwnerOrAnAdminChangesAnEvent() throws Exception {
        long id = createEvent(ORGANIZER, "PUBLISHED");

        // another organizer: as if the event did not exist
        update(OTHER_ORGANIZER, id, FUTURE, "CANCELLED")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"));
        mockMvc.perform(get("/api/events/{id}", id)).andExpect(jsonPath("$.status").value("PUBLISHED"));

        update(ADMIN, id, FUTURE.plusDays(1), "PUBLISHED").andExpect(status().isOk());
        update(ORGANIZER, id, FUTURE.plusDays(1), "CANCELLED")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void eventWithoutOwnerBelongsToAdmins() throws Exception {
        Event legacy = storeEvent(EventStatus.PUBLISHED, FUTURE.toInstant(), null);

        update(ORGANIZER, legacy.getId(), FUTURE, "CANCELLED").andExpect(status().isNotFound());
        update(ADMIN, legacy.getId(), FUTURE, "CANCELLED").andExpect(status().isOk());
    }

    @Test
    void draftIsSeenOnlyByItsOrganizerAndAdmins() throws Exception {
        long id = createEvent(ORGANIZER, "DRAFT");
        String draft = "$.items[?(@.id == %d)]".formatted(id);

        mockMvc.perform(get("/api/events/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"));
        mockMvc.perform(get("/api/events/{id}", id).with(user("user-1"))).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/events/{id}", id).with(OTHER_ORGANIZER)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/events/{id}", id).with(ORGANIZER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
        mockMvc.perform(get("/api/events/{id}", id).with(ADMIN)).andExpect(status().isOk());

        mockMvc.perform(get("/api/events").param("size", "100")).andExpect(jsonPath(draft).doesNotExist());
        mockMvc.perform(get("/api/events").param("status", "DRAFT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/events").param("status", "DRAFT").with(OTHER_ORGANIZER))
                .andExpect(jsonPath(draft).doesNotExist());
        mockMvc.perform(get("/api/events").param("status", "DRAFT").param("size", "100").with(ORGANIZER))
                .andExpect(jsonPath(draft).exists());
        mockMvc.perform(get("/api/events").param("size", "100").with(ORGANIZER))
                .andExpect(jsonPath(draft).exists());
        mockMvc.perform(get("/api/events").param("status", "DRAFT").param("size", "100").with(ADMIN))
                .andExpect(jsonPath(draft).exists());

        // publishing makes it public
        update(ORGANIZER, id, FUTURE, "PUBLISHED").andExpect(status().isOk());
        mockMvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk());
    }

    @Test
    void otherServicesSeeAnyEventWithItsOwner() throws Exception {
        long id = createEvent(ORGANIZER, "DRAFT");

        mockMvc.perform(get("/internal/events/{id}", id).with(service("seat-service")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.organizerId").value("organizer-1"))
                .andExpect(jsonPath("$.startsAt").value(FUTURE.toInstant().toString()));
        mockMvc.perform(get("/internal/events/{id}", id).with(service("ticket-service"))).andExpect(status().isOk());
        mockMvc.perform(get("/internal/events/{id}", id).with(ORGANIZER)).andExpect(status().isForbidden());
        // services that have no business with events are refused
        mockMvc.perform(get("/internal/events/{id}", id).with(service("payment-service")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(get("/internal/events/{id}", 999_999).with(service("seat-service")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"));
    }

    @Test
    void bookingServiceListsEventsCancelledSinceAMoment() throws Exception {
        Instant before = Instant.now().minusSeconds(1);
        long cancelled = createEvent(ORGANIZER, "PUBLISHED");
        long stillOpen = createEvent(ORGANIZER, "PUBLISHED");
        update(ORGANIZER, cancelled, FUTURE, "CANCELLED").andExpect(status().isOk());

        String ids = mockMvc.perform(get("/internal/events/cancelled").param("since", before.toString())
                        .with(service("booking-service")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<Number>>read(ids, "$").stream().map(Number::longValue).toList())
                .contains(cancelled)
                .doesNotContain(stillOpen);
        mockMvc.perform(get("/internal/events/cancelled").param("since", Instant.now().plusSeconds(60).toString())
                        .with(service("booking-service")))
                .andExpect(jsonPath("$.length()").value(0));
        // booking-service also reads one event (refund window)
        mockMvc.perform(get("/internal/events/{id}", cancelled).with(service("booking-service")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(get("/internal/events/cancelled").param("since", before.toString())
                        .with(service("payment-service")))
                .andExpect(status().isForbidden());
    }

    @Test
    void newEventStartsAsDraftOrPublished() throws Exception {
        for (String status : new String[] {"CANCELLED", "COMPLETED"}) {
            mockMvc.perform(post("/api/events").with(ORGANIZER).contentType(MediaType.APPLICATION_JSON)
                            .content(eventBody(FUTURE, status)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("EVENT_STATUS_TRANSITION_INVALID"));
        }
        mockMvc.perform(post("/api/events").with(ORGANIZER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"No status","venue":"Tashkent","startsAt":"%s"}
                                """.formatted(FUTURE)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void statusMovesOnlyAlongTheAllowedTransitions() throws Exception {
        long id = createEvent(ORGANIZER, "PUBLISHED");

        update(ORGANIZER, id, FUTURE, "DRAFT")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_STATUS_TRANSITION_INVALID"));
        update(ORGANIZER, id, FUTURE, "COMPLETED")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_STARTED"));
        update(ORGANIZER, id, OffsetDateTime.now(ZoneOffset.UTC).minusHours(1), "PUBLISHED")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EVENT_START_IN_PAST"));

        long draft = createEvent(ORGANIZER, "DRAFT");
        update(ORGANIZER, draft, FUTURE, "COMPLETED")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_STATUS_TRANSITION_INVALID"));
        update(ORGANIZER, draft, FUTURE, "CANCELLED").andExpect(status().isOk());
        update(ORGANIZER, draft, FUTURE, "CANCELLED")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_STATUS_FINAL"));
    }

    @Test
    void startedEventCanBeCompletedButNotPublishedOrMoved() throws Exception {
        OffsetDateTime started = OffsetDateTime.now(ZoneOffset.UTC).minusHours(2).truncatedTo(ChronoUnit.SECONDS);
        long published = storeEvent(EventStatus.PUBLISHED, started.toInstant(), "organizer-1").getId();
        long draft = storeEvent(EventStatus.DRAFT, started.toInstant(), "organizer-1").getId();

        update(ORGANIZER, draft, started, "PUBLISHED")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EVENT_START_IN_PAST"));
        update(ORGANIZER, published, started.minusDays(1), "COMPLETED")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EVENT_START_IN_PAST"));
        update(ORGANIZER, published, started, "COMPLETED")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void completionJobClosesEventsLongAfterTheirStart() {
        Instant now = Instant.now();
        Event longAgo = storeEvent(EventStatus.PUBLISHED, now.minus(13, ChronoUnit.HOURS), "organizer-1");
        Event justStarted = storeEvent(EventStatus.PUBLISHED, now.minus(1, ChronoUnit.HOURS), "organizer-1");
        Event oldDraft = storeEvent(EventStatus.DRAFT, now.minus(13, ChronoUnit.HOURS), "organizer-1");

        completionJob.completeStartedEvents();

        assertThat(eventRepository.findById(longAgo.getId()).orElseThrow().getStatus())
                .isEqualTo(EventStatus.COMPLETED);
        assertThat(eventRepository.findById(justStarted.getId()).orElseThrow().getStatus())
                .isEqualTo(EventStatus.PUBLISHED);
        assertThat(eventRepository.findById(oldDraft.getId()).orElseThrow().getStatus())
                .isEqualTo(EventStatus.DRAFT);
    }

    private long createEvent(JwtRequestPostProcessor organizer, String status) throws Exception {
        String created = mockMvc.perform(post("/api/events").with(organizer).contentType(MediaType.APPLICATION_JSON)
                        .content(eventBody(FUTURE, status)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.id")).longValue();
    }

    private ResultActions update(JwtRequestPostProcessor editor, long id, OffsetDateTime startsAt, String status)
            throws Exception {
        return mockMvc.perform(put("/api/events/{id}", id).with(editor).contentType(MediaType.APPLICATION_JSON)
                .content(eventBody(startsAt, status)));
    }

    private static String eventBody(OffsetDateTime startsAt, String status) {
        return """
                {"title":"Event","venue":"Tashkent","startsAt":"%s","status":"%s"}
                """.formatted(startsAt, status);
    }

    /** Stores an event directly (for states the API does not allow to create, e.g. a start in the past). */
    private Event storeEvent(EventStatus status, Instant startsAt, String organizerId) {
        Event event = new Event();
        event.setTitle("Stored");
        event.setVenue("Tashkent");
        event.setStartsAt(startsAt);
        event.setStatus(status);
        event.setOrganizerId(organizerId);
        event.setCreatedAt(Instant.now());
        event.setUpdatedAt(Instant.now());
        return eventRepository.save(event);
    }
}
