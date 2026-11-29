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
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import uz.devlopers.event.TestcontainersConfiguration;
import uz.devlopers.event.entity.Event;
import uz.devlopers.event.entity.EventCategory;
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
        assertThat(JsonPath.<List<Number>>read(ids, "$").stream().map(Number::longValue).toList())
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

    @Test
    void posterFieldsAreStoredAndReturned() throws Exception {
        String body = """
                {"title":"Techno Night","venue":"Club","startsAt":"%s","status":"PUBLISHED",
                 "imageUrl":"/images/events/techno.webp","category":"CLUB","lineup":["DJ One","DJ Two"],
                 "ageLimit":18,"city":"Samarkand","tags":["techno","rooftop"]}
                """.formatted(FUTURE);
        String created = mockMvc.perform(post("/api/events").with(ORGANIZER).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.imageUrl").value("/images/events/techno.webp"))
                .andExpect(jsonPath("$.category").value("CLUB"))
                .andExpect(jsonPath("$.lineup[1]").value("DJ Two"))
                .andExpect(jsonPath("$.ageLimit").value(18))
                .andExpect(jsonPath("$.city").value("Samarkand"))
                .andExpect(jsonPath("$.tags.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();

        // the search finds one artist, never words taken from two neighbouring names
        assertThat(ids(get("/api/events").param("q", "dj two"))).contains(id);
        assertThat(ids(get("/api/events").param("q", "one dj"))).doesNotContain(id);

        // an update without the poster fields keeps them; an https image is accepted
        update(ORGANIZER, id, FUTURE, "PUBLISHED").andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("CLUB"))
                .andExpect(jsonPath("$.lineup.length()").value(2));
        mockMvc.perform(put("/api/events/{id}", id).with(ORGANIZER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Event","venue":"Tashkent","startsAt":"%s","status":"PUBLISHED",
                                 "imageUrl":"https://cdn.example.com/e/1.webp","category":"JAZZ"}
                                """.formatted(FUTURE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imageUrl").value("https://cdn.example.com/e/1.webp"))
                .andExpect(jsonPath("$.category").value("JAZZ"));

        // an event created without them gets the defaults
        long plain = createEvent(ORGANIZER, "PUBLISHED");
        mockMvc.perform(get("/api/events/{id}", plain))
                .andExpect(jsonPath("$.category").value("OTHER"))
                .andExpect(jsonPath("$.city").value("Tashkent"))
                .andExpect(jsonPath("$.lineup.length()").value(0))
                .andExpect(jsonPath("$.tags.length()").value(0))
                .andExpect(jsonPath("$.imageUrl").doesNotExist())
                .andExpect(jsonPath("$.ageLimit").doesNotExist());
    }

    @Test
    void posterFieldsAreValidated() throws Exception {
        for (String imageUrl : new String[] {"javascript:alert(1)", "//evil.example.com/x.png",
                "http://cdn.example.com/x.png", "data:image/png;base64,AAAA", "images/x.png", "/a b.png",
                "/" + "a".repeat(500)}) {
            createWith("\"imageUrl\":\"" + imageUrl + "\"")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors.imageUrl").exists());
        }
        String tooManyArtists = IntStream.rangeClosed(1, 21).mapToObj(i -> "\"Artist " + i + "\"")
                .collect(Collectors.joining(","));
        createWith("\"lineup\":[" + tooManyArtists + "]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.lineup").exists());
        createWith("\"lineup\":[\" \"]").andExpect(status().isBadRequest());
        String tooManyTags = IntStream.rangeClosed(1, 11).mapToObj(i -> "\"t" + i + "\"")
                .collect(Collectors.joining(","));
        createWith("\"tags\":[" + tooManyTags + "]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.tags").exists());
        createWith("\"ageLimit\":22").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.ageLimit").exists());
        createWith("\"ageLimit\":-1").andExpect(status().isBadRequest());
        // an empty image means "no image"
        createWith("\"imageUrl\":\"\"").andExpect(status().isCreated()).andExpect(jsonPath("$.imageUrl").doesNotExist());
        createWith("\"city\":\"  \"").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.city").exists());
        // an unknown category is not a valid JSON value of the enum
        createWith("\"category\":\"OPERA\"").andExpect(status().isBadRequest());
        // twenty artists and ten tags are fine
        createWith("\"lineup\":[" + tooManyArtists.substring(tooManyArtists.indexOf(',') + 1) + "],\"tags\":["
                + tooManyTags.substring(tooManyTags.indexOf(',') + 1) + "]").andExpect(status().isCreated());
    }

    @Test
    void listIsFilteredByCategoryCityDatesTextAndUpcoming() throws Exception {
        String city = "City-" + UUID.randomUUID();
        String artist = "Artist_" + UUID.randomUUID().toString().substring(0, 8);
        long club = createPoster("PUBLISHED", "CLUB", city, FUTURE.plusDays(1), "[]");
        long jazz = createPoster("PUBLISHED", "JAZZ", city, FUTURE.plusDays(4), "[\"" + artist + "\"]");
        long concert = createPoster("PUBLISHED", "CONCERT", city, FUTURE.plusDays(8), "[]");
        long draftJazz = createPoster("DRAFT", "JAZZ", city, FUTURE.plusDays(4), "[]");
        long cancelledClub = createPoster("PUBLISHED", "CLUB", city, FUTURE.plusDays(2), "[]");
        update(ORGANIZER, cancelledClub, FUTURE.plusDays(2), "CANCELLED").andExpect(status().isOk());
        Event past = storeEvent(EventStatus.PUBLISHED, Instant.now().minus(1, ChronoUnit.HOURS), "organizer-1");
        past.setCity(city);
        past.setCategory(EventCategory.JAZZ);
        eventRepository.save(past);

        // the city is matched case-insensitively; a draft stays hidden from anonymous visitors
        assertThat(ids(get("/api/events").param("city", city.toUpperCase())))
                .containsExactly(past.getId(), club, cancelledClub, jazz, concert);
        assertThat(ids(get("/api/events").param("city", city).with(ORGANIZER)))
                .containsExactly(past.getId(), club, cancelledClub, jazz, draftJazz, concert);
        // several categories: repeated or comma-separated
        assertThat(ids(get("/api/events").param("city", city).param("category", "CLUB", "CONCERT")))
                .containsExactly(club, cancelledClub, concert);
        assertThat(ids(get("/api/events").param("city", city).param("category", "JAZZ,CONCERT")))
                .containsExactly(past.getId(), jazz, concert);
        // from inclusive, to exclusive
        assertThat(ids(get("/api/events").param("city", city)
                .param("from", FUTURE.plusDays(1).toInstant().toString())
                .param("to", FUTURE.plusDays(8).toInstant().toString())))
                .containsExactly(club, cancelledClub, jazz);
        // upcoming: published and not started yet
        assertThat(ids(get("/api/events").param("city", city).param("upcoming", "true").with(ORGANIZER)))
                .containsExactly(club, jazz, concert);
        // text search over the artist names (and title / venue); % and _ are not wildcards
        assertThat(ids(get("/api/events").param("q", artist.toLowerCase()))).containsExactly(jazz);
        assertThat(ids(get("/api/events").param("city", city).param("q", "%"))).isEmpty();
        // by title (the cancelled one was renamed to "Event" by its update)
        assertThat(ids(get("/api/events").param("city", city).param("q", "poster")))
                .containsExactly(club, jazz, concert);

        mockMvc.perform(get("/api/events").param("from", FUTURE.toInstant().toString())
                        .param("to", FUTURE.toInstant().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        mockMvc.perform(get("/api/events").param("category", "OPERA"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
        mockMvc.perform(get("/api/events").param("q", "x".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void otherServicesReadSeveralEventsAtOnce() throws Exception {
        long draft = createEvent(ORGANIZER, "DRAFT");
        long published = createEvent(ORGANIZER, "PUBLISHED");

        mockMvc.perform(get("/internal/events").param("ids", draft + "," + published + ",999999999")
                        .with(service("seat-service")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.id == %d)].status".formatted(draft)).value("DRAFT"))
                .andExpect(jsonPath("$[?(@.id == %d)].organizerId".formatted(published)).value("organizer-1"));
        mockMvc.perform(get("/internal/events").param("ids", String.valueOf(draft)).with(service("payment-service")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/internal/events").param("ids", String.valueOf(draft)).with(ORGANIZER))
                .andExpect(status().isForbidden());
        String tooMany = LongStream.rangeClosed(1, 101).mapToObj(String::valueOf)
                .collect(Collectors.joining(","));
        mockMvc.perform(get("/internal/events").param("ids", tooMany).with(service("seat-service")))
                .andExpect(status().isBadRequest());
    }

    private ResultActions createWith(String extraFields) throws Exception {
        return mockMvc.perform(post("/api/events").with(ORGANIZER).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title":"Event","venue":"Tashkent","startsAt":"%s",%s}
                        """.formatted(FUTURE, extraFields)));
    }

    private long createPoster(String status, String category, String city, OffsetDateTime startsAt, String lineup)
            throws Exception {
        String created = mockMvc.perform(post("/api/events").with(ORGANIZER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Poster %s","venue":"Hall","startsAt":"%s","status":"%s","category":"%s",
                                 "city":"%s","lineup":%s}
                                """.formatted(category, startsAt, status, category, city, lineup)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.id")).longValue();
    }

    /** Ids of the first page (size 100) of a list request, in the order returned. */
    private List<Long> ids(MockHttpServletRequestBuilder request)
            throws Exception {
        String page = mockMvc.perform(request.param("size", "100"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.<List<Number>>read(page, "$.items[*].id").stream().map(Number::longValue).toList();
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
