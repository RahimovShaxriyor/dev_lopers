package uz.devlopers.event.repository;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.event.dto.EventFilter;
import uz.devlopers.event.entity.Event;
import uz.devlopers.event.entity.EventStatus;

/** Conditions of the event list: who may see what, and the poster filters. */
public final class EventSpecifications {

    private static final char LIKE_ESCAPE = '\\';
    private static final String ARTIST_SEPARATOR = "\u0001";

    private EventSpecifications() {
    }

    /** The visibility rules and every filter of {@code filter}, in one query. */
    public static Specification<Event> matching(EventFilter filter, CurrentUser viewer, Instant now) {
        List<Specification<Event>> parts = new ArrayList<>();
        parts.add(visibleTo(viewer, filter.status()));
        if (filter.categories() != null && !filter.categories().isEmpty()) {
            parts.add((root, query, cb) -> root.get("category").in(filter.categories()));
        }
        if (filter.from() != null) {
            parts.add((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("startsAt"), filter.from()));
        }
        if (filter.to() != null) {
            parts.add((root, query, cb) -> cb.lessThan(root.get("startsAt"), filter.to()));
        }
        if (filter.city() != null && !filter.city().isBlank()) {
            String city = filter.city().trim();
            // both sides lowercased by PostgreSQL, so the same rules apply to the column and the value
            parts.add((root, query, cb) -> cb.equal(cb.lower(root.get("city")), cb.lower(cb.literal(city))));
        }
        if (filter.q() != null && !filter.q().isBlank()) {
            parts.add(textContains(filter.q()));
        }
        if (filter.upcoming()) {
            parts.add((root, query, cb) -> cb.and(
                    cb.equal(root.get("status"), EventStatus.PUBLISHED),
                    cb.greaterThan(root.get("startsAt"), now)));
        }
        return Specification.allOf(parts);
    }

    /**
     * A DRAFT is seen only by its owner and ADMINs ({@code viewer} = null for an anonymous visitor); the other statuses
     * by everybody. {@code status} = null means every status the viewer may see.
     */
    static Specification<Event> visibleTo(CurrentUser viewer, EventStatus status) {
        return (root, query, cb) -> {
            if (viewer != null && viewer.isAdmin()) {
                return status == null ? cb.conjunction() : cb.equal(root.get("status"), status);
            }
            if (status == EventStatus.DRAFT) {
                return viewer == null
                        ? cb.disjunction()
                        : cb.and(cb.equal(root.get("status"), EventStatus.DRAFT),
                                cb.equal(root.get("organizerId"), viewer.id()));
            }
            if (status != null) {
                return cb.equal(root.get("status"), status);
            }
            return viewer == null
                    ? cb.notEqual(root.get("status"), EventStatus.DRAFT)
                    : cb.or(cb.notEqual(root.get("status"), EventStatus.DRAFT),
                            cb.equal(root.get("organizerId"), viewer.id()));
        };
    }

    /**
     * Case-insensitive "contains" over the title, the venue and the artist names. % and _ are matched literally. The
     * names are joined with a control character nobody types, so a query never matches across two artists.
     */
    private static Specification<Event> textContains(String text) {
        String pattern = "%" + escapeLike(text.trim()) + "%";
        return (root, query, cb) -> {
            Expression<String> lineup = cb.function("array_to_string", String.class, root.get("lineup"),
                    cb.literal(ARTIST_SEPARATOR));
            return cb.or(
                    like(cb, root.get("title"), pattern),
                    like(cb, root.get("venue"), pattern),
                    like(cb, lineup, pattern));
        };
    }

    private static Predicate like(CriteriaBuilder cb, Expression<String> field, String pattern) {
        return cb.like(cb.lower(field), cb.lower(cb.literal(pattern)), LIKE_ESCAPE);
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
