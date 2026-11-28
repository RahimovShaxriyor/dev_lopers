package uz.devlopers.payment.service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Fake provider for development: no real money is moved.
 * Card token {@code tok_fail} is declined, any other token is approved. Like a real provider it is idempotent:
 * the same key returns the first result, and {@link #status} finds it (kept in memory, lost on restart).
 */
@Component
public class MockPaymentProvider implements PaymentProvider {

    public static final String DECLINED_TOKEN = "tok_fail";

    private static final Logger log = LoggerFactory.getLogger(MockPaymentProvider.class);

    private final Map<String, ChargeResult> charges = new ConcurrentHashMap<>();
    private final Map<String, String> refunds = new ConcurrentHashMap<>();

    @Override
    public ChargeResult charge(long amountMinor, String currency, String cardToken, String idempotencyKey) {
        return charges.computeIfAbsent(idempotencyKey, key -> {
            if (DECLINED_TOKEN.equals(cardToken)) {
                log.info("[MOCK] declined {} {} (key {})", amountMinor, currency, key);
                return ChargeResult.failure("CARD_DECLINED");
            }
            String reference = "mock_" + UUID.randomUUID();
            log.info("[MOCK] charged {} {} -> {} (key {})", amountMinor, currency, reference, key);
            return ChargeResult.success(reference);
        });
    }

    @Override
    public Optional<ChargeResult> status(String idempotencyKey) {
        return Optional.ofNullable(charges.get(idempotencyKey));
    }

    @Override
    public void refund(String providerReference, long amountMinor, String currency, String idempotencyKey) {
        if (refunds.putIfAbsent(idempotencyKey, providerReference) == null) {
            log.info("[MOCK] refunded {} {} for {} (key {})", amountMinor, currency, providerReference, idempotencyKey);
        }
    }
}
