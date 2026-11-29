package uz.devlopers.event.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.common.security.Roles;
import uz.devlopers.event.dto.CreateEventRequest;
import uz.devlopers.event.dto.EventResponse;
import uz.devlopers.event.dto.UpdateEventRequest;
import uz.devlopers.event.entity.Event;
import uz.devlopers.event.entity.EventCategory;
import uz.devlopers.event.entity.EventStatus;
import uz.devlopers.event.mapper.EventMapper;
import uz.devlopers.event.repository.EventRepository;

@ExtendWith(MockitoExtension.class)
class EventServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");
    private static final CurrentUser ORGANIZER = new CurrentUser("organizer-1", Set.of(Roles.USER, Roles.ORGANIZER));

    @Mock
    private EventRepository eventRepository;

    private EventService eventService;

    @BeforeEach
    void setUp() {
        eventService = new EventService(eventRepository, new EventMapper(), Clock.fixed(NOW, ZoneOffset.UTC),
                Duration.ofHours(12));
    }

    @Test
    void createDefaultsToDraftConvertsTimeToUtcAndRemembersTheOwner() {
        when(eventRepository.save(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));
        OffsetDateTime startsAt = OffsetDateTime.parse("2026-12-20T19:00:00+05:00");

        EventResponse response = eventService.create(
                new CreateEventRequest("  Jazz  ", null, "Tashkent", startsAt, null,
                        null, null, null, null, null, null), ORGANIZER);

        assertThat(response.status()).isEqualTo(EventStatus.DRAFT);
        assertThat(response.title()).isEqualTo("Jazz");
        assertThat(response.startsAt()).isEqualTo(Instant.parse("2026-12-20T14:00:00Z"));
        assertThat(response.createdAt()).isEqualTo(NOW);
        // poster fields left out get their defaults
        assertThat(response.category()).isEqualTo(EventCategory.OTHER);
        assertThat(response.city()).isEqualTo("Tashkent");
        assertThat(response.lineup()).isEmpty();
        assertThat(response.tags()).isEmpty();
        assertThat(response.imageUrl()).isNull();
        assertThat(response.ageLimit()).isNull();
        verify(eventRepository).save(org.mockito.ArgumentMatchers.argThat(
                event -> "organizer-1".equals(event.getOrganizerId())));
    }

    @Test
    void posterFieldsAreTrimmedAndAnUpdateWithoutThemKeepsThem() {
        when(eventRepository.save(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));
        OffsetDateTime startsAt = OffsetDateTime.parse("2026-12-20T19:00:00+05:00");
        EventResponse created = eventService.create(new CreateEventRequest("Night", null, "Club", startsAt,
                EventStatus.PUBLISHED, "/images/events/night.webp", EventCategory.CLUB,
                List.of(" DJ One ", "DJ Two", "DJ One"), 18, " Samarkand ", List.of(" Techno", "techno", "Rooftop")),
                ORGANIZER);

        assertThat(created.lineup()).containsExactly("DJ One", "DJ Two");
        assertThat(created.tags()).containsExactly("Techno", "Rooftop");
        assertThat(created.city()).isEqualTo("Samarkand");
        assertThat(created.ageLimit()).isEqualTo(18);

        Event stored = new Event();
        stored.setStatus(EventStatus.PUBLISHED);
        stored.setOrganizerId("organizer-1");
        stored.setStartsAt(startsAt.toInstant());
        stored.setImageUrl("/images/events/night.webp");
        stored.setCategory(EventCategory.CLUB);
        stored.setLineup(List.of("DJ One"));
        stored.setTags(List.of("techno"));
        when(eventRepository.findById(1L)).thenReturn(Optional.of(stored));
        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));

        // an old client cancels with the core fields only: the poster fields stay
        EventResponse cancelled = eventService.update(1L, new UpdateEventRequest("Night", null, "Club", startsAt,
                EventStatus.CANCELLED, null, null, null, null, null, null), ORGANIZER);
        assertThat(cancelled.imageUrl()).isEqualTo("/images/events/night.webp");
        assertThat(cancelled.category()).isEqualTo(EventCategory.CLUB);
        assertThat(cancelled.lineup()).containsExactly("DJ One");
        assertThat(cancelled.tags()).containsExactly("techno");
    }

    @Test
    void emptyImageUrlRemovesTheImage() {
        Event stored = new Event();
        stored.setStatus(EventStatus.PUBLISHED);
        stored.setOrganizerId("organizer-1");
        OffsetDateTime startsAt = OffsetDateTime.parse("2026-12-20T19:00:00+05:00");
        stored.setStartsAt(startsAt.toInstant());
        stored.setImageUrl("https://cdn.example.com/a.webp");
        when(eventRepository.findById(1L)).thenReturn(Optional.of(stored));
        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));

        EventResponse updated = eventService.update(1L, new UpdateEventRequest("Night", null, "Club", startsAt,
                EventStatus.PUBLISHED, "", null, List.of(), null, null, List.of()), ORGANIZER);

        assertThat(updated.imageUrl()).isNull();
        assertThat(updated.lineup()).isEmpty();
    }

    @Test
    void getMissingEventThrowsNotFound() {
        when(eventRepository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> eventService.get(42L, null))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("42");
    }

    @Test
    void finalStatusCannotBeChanged() {
        Event event = new Event();
        event.setStatus(EventStatus.COMPLETED);
        event.setOrganizerId("organizer-1");
        when(eventRepository.findById(1L)).thenReturn(Optional.of(event));

        UpdateEventRequest request = new UpdateEventRequest("T", null, "V",
                OffsetDateTime.parse("2026-12-20T19:00:00+05:00"), EventStatus.PUBLISHED,
                null, null, null, null, null, null);

        assertThatThrownBy(() -> eventService.update(1L, request, ORGANIZER))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("code", "EVENT_STATUS_FINAL");
        verify(eventRepository, never()).saveAndFlush(any());
    }

    @Test
    void completionJobUsesTheDelayAfterStart() {
        eventService.completeStartedEvents();

        verify(eventRepository).completeStartedBefore(NOW.minus(Duration.ofHours(12)), NOW);
    }
}
