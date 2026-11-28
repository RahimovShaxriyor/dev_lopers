package uz.devlopers.identity.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import uz.devlopers.identity.entity.User;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    /**
     * Serializes changes that can take away the last active administrator (block, removing ADMIN) until the end of
     * the transaction (a PostgreSQL advisory lock), so two admins cannot block each other at the same moment.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended('identity:admins', 0))) locked",
            nativeQuery = true)
    long lockAdminChanges();

    /** Active administrators other than {@code userId}. */
    @Query(value = """
            select count(*) from users u join user_roles r on r.user_id = u.id
            where r.role = 'ADMIN' and u.status = 'ACTIVE' and u.id <> :userId
            """, nativeQuery = true)
    long countOtherActiveAdmins(UUID userId);
}
