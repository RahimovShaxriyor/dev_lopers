package uz.devlopers.event.repository;

import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.event.entity.Event;
import uz.devlopers.event.entity.EventStatus;

public interface EventRepository extends JpaRepository<Event, Long> {

    Page<Event> findByStatus(EventStatus status, Pageable pageable);

    Page<Event> findByStatusAndOrganizerId(EventStatus status, String organizerId, Pageable pageable);

    /** Everything except drafts (what an anonymous visitor or a USER sees). */
    Page<Event> findByStatusNot(EventStatus status, Pageable pageable);

    /** Everything except other organizers' drafts. */
    @Query("""
            select e from Event e
            where e.status <> uz.devlopers.event.entity.EventStatus.DRAFT or e.organizerId = :organizerId
            """)
    Page<Event> findVisibleTo(@Param("organizerId") String organizerId, Pageable pageable);

    /** Marks PUBLISHED events that started before {@code startedBefore} as COMPLETED. Returns the count. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Event e
            set e.status = uz.devlopers.event.entity.EventStatus.COMPLETED,
                e.updatedAt = :now,
                e.version = e.version + 1
            where e.status = uz.devlopers.event.entity.EventStatus.PUBLISHED
              and e.startsAt < :startedBefore
            """)
    int completeStartedBefore(@Param("startedBefore") Instant startedBefore, @Param("now") Instant now);
}
