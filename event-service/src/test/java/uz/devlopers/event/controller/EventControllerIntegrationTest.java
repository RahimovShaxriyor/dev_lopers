package uz.devlopers.event.controller;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uz.devlopers.common.security.TestJwts.user;

import com.jayway.jsonpath.JsonPath;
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
import uz.devlopers.event.TestcontainersConfiguration;
import uz.devlopers.common.security.Roles;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EventControllerIntegrationTest {

    private static final OffsetDateTime FUTURE =
            OffsetDateTime.now(ZoneOffset.ofHours(5)).plusDays(10).truncatedTo(ChronoUnit.SECONDS);

    private static final JwtRequestPostProcessor ORGANIZER = user("organizer-1", Roles.USER, Roles.ORGANIZER);

    @Autowired
    private MockMvc mockMvc;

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
        String body = """
                {"title":"Old","venue":"Tashkent","startsAt":"%s","status":"CANCELLED"}
                """.formatted(FUTURE);
        String created = mockMvc.perform(post("/api/events").with(ORGANIZER).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();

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
}
