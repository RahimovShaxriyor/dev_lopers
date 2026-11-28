package uz.devlopers.event.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Moves PUBLISHED events to COMPLETED some time after they started ({@code event.completion.after-start}).
 * Events have no end time, so the delay keeps them PUBLISHED while they are likely still going on.
 * One UPDATE statement, so running it on several instances at once is safe.
 */
@Component
public class EventCompletionJob {

    private static final Logger log = LoggerFactory.getLogger(EventCompletionJob.class);

    private final EventService eventService;

    public EventCompletionJob(EventService eventService) {
        this.eventService = eventService;
    }

    @Scheduled(fixedDelayString = "${event.completion.interval:PT5M}")
    public void completeStartedEvents() {
        int completed = eventService.completeStartedEvents();
        if (completed > 0) {
            log.info("Marked {} started events as COMPLETED", completed);
        }
    }
}
