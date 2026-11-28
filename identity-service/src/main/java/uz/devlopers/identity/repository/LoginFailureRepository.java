package uz.devlopers.identity.repository;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.identity.entity.LoginFailure;

public interface LoginFailureRepository extends JpaRepository<LoginFailure, String> {

    /**
     * Counts one attempt atomically, before the password is checked (parallel attempts are all counted). An attempt
     * when the previous one is older than {@code windowStart} starts the count again. Returns the count including
     * this attempt, as seen by this very statement (parallel callers get distinct numbers).
     */
    @Transactional
    @Query(value = """
            insert into login_failures (email_hash, failures, last_failure_at, locked_until)
            values (:emailHash, 1, :now, null)
            on conflict (email_hash) do update set
                failures = case when login_failures.last_failure_at <= :windowStart then 1
                                else login_failures.failures + 1 end,
                last_failure_at = :now
            returning failures
            """, nativeQuery = true)
    int countAttempt(String emailHash, Instant now, Instant windowStart);

    /** Locks the e-mail once it reached {@code maxFailures} attempts (if no lock is running). 1 = locked now. */
    @Transactional
    @Modifying
    @Query(value = """
            update login_failures set locked_until = :lockedUntil
            where email_hash = :emailHash and failures >= :maxFailures
              and (locked_until is null or locked_until <= :now)
            """, nativeQuery = true)
    int lockIfReached(String emailHash, int maxFailures, Instant now, Instant lockedUntil);

    @Query("select count(f) > 0 from LoginFailure f where f.emailHash = :emailHash and f.lockedUntil > :now")
    boolean isLocked(String emailHash, Instant now);

    @Transactional
    @Modifying
    @Query("delete from LoginFailure f where f.emailHash = :emailHash")
    int clear(String emailHash);

    /** Rows with no running lock and no recent failure are useless. */
    @Transactional
    @Modifying
    @Query("""
            delete from LoginFailure f
            where f.lastFailureAt < :before and (f.lockedUntil is null or f.lockedUntil < :before)
            """)
    int deleteStale(Instant before);
}
