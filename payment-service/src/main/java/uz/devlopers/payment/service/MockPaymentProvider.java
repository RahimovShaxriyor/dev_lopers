package uz.devlopers.payment.service;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Fake provider for development: no real money is moved.
 * Card token {@code tok_fail} is declined, any other token is approved.
 */
@Component
public class MockPaymentProvider implements PaymentProvider {

    public static final String DECLINED_TOKEN = "tok_fail";

    private static final Logger log = LoggerFactory.getLogger(MockPaymentProvider.class);

    @Override
    public ChargeResult charge(long amountMinor, String currency, String cardToken, String idempotencyKey) {
        if (DECLINED_TOKEN.equals(cardToken)) {
            log.info("[MOCK] declined {} {} (key {})", amountMinor, currency, idempotencyKey);
            return ChargeResult.failure("CARD_DECLINED");
        }
        String reference = "mock_" + UUID.randomUUID();
        log.info("[MOCK] charged {} {} -> {} (key {})", amountMinor, currency, reference, idempotencyKey);
        return ChargeResult.success(reference);
    }

    @Override
    public void refund(String providerReference, long amountMinor, String currency) {
        log.info("[MOCK] refunded {} {} for {}", amountMinor, currency, providerReference);
    }
}
