package uz.devlopers.payment.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import uz.devlopers.payment.entity.Payment;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByIdempotencyKey(String idempotencyKey);
}
