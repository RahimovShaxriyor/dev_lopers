package uz.devlopers.ticket.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.common.security.Roles;

/**
 * Who may check tickets in at the entrance of an event.
 *
 * <p>Today: any ADMIN or ORGANIZER (the role is also enforced in SecurityConfig). Events have no owner
 * yet; once event-service stores {@code organizer_id} (audit fix stage 2, fix/event-owner) this method
 * must allow an ORGANIZER only for events they own and keep ADMIN for all events.
 *
 * <p>Known gap until then: a scan uses the ticket up, so any ORGANIZER who has someone's QR could mark it
 * USED for its real event. The QR is a bearer secret (whoever has it can enter anyway), so this adds no
 * new way in, but it can turn the owner away; stage 2 closes it.
 */
@Component
public class EventAccess {

    public void checkCanScan(CurrentUser user, Long eventId) {
        if (user.isAdmin() || user.hasRole(Roles.ORGANIZER)) {
            return;
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                "Not allowed to check tickets for event " + eventId);
    }
}
