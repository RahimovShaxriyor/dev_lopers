package uz.devlopers.payment.service;

/**
 * Abstraction over a real payment provider (Payme, Click, Uzum ...).
 * Stage 1 uses {@link MockPaymentProvider}; a real one is added later behind the same interface.
 */
public interface PaymentProvider {

    ChargeResult charge(long amountMinor, String currency, String cardToken, String idempotencyKey);

    void refund(String providerReference, long amountMinor, String currency);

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
