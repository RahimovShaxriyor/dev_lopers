package uz.devlopers.payment.service;

import java.util.Optional;

/**
 * Abstraction over a real payment provider (Payme, Click, Uzum ...).
 * Stage 1 uses {@link MockPaymentProvider}; a real one is added later behind the same interface.
 * <p>
 * Every call carries our own idempotency key ({@link #chargeKey}, {@link #refundKey}): repeating a call with the same
 * key never moves money twice, and the result of a charge can be asked later by its key.
 */
public interface PaymentProvider {

    /**
     * Charges the card. A declined card is a normal {@link ChargeResult#failure}. An exception means the outcome is
     * unknown (timeout, connection lost): the money may have been taken - ask {@link #status} later.
     */
    ChargeResult charge(long amountMinor, String currency, String cardToken, String idempotencyKey);

    /** Result of an earlier charge with this key; empty if the provider never received it. */
    Optional<ChargeResult> status(String idempotencyKey);

    /** Returns the money. Throws if the provider did not confirm the refund; a retry with the same key is safe. */
    void refund(String providerReference, long amountMinor, String currency, String idempotencyKey);

    static String chargeKey(Long paymentId) {
        return "payment-" + paymentId;
    }

    static String refundKey(Long paymentId) {
        return "refund-" + paymentId;
    }

    /** @param providerReference set on success; @param failureReason set on failure */
    record ChargeResult(boolean success, String providerReference, String failureReason) {

        public static ChargeResult success(String reference) {
            return new ChargeResult(true, reference, null);
        }

        public static ChargeResult failure(String reason) {
            return new ChargeResult(false, null, reason);
        }
    }
}
