package uz.devlopers.payment.entity;

public enum PaymentStatus {
    /** Created; the provider has not answered yet (or its answer was lost - the recovery job asks it). */
    PENDING,
    /** Money was charged. */
    SUCCESS,
    /** Provider declined the payment, or the booking could not be paid. No money was taken. Final. */
    FAILED,
    /** The booking could not be confirmed after the charge; the refund is not done yet (retried in the background). */
    REFUND_PENDING,
    /** Money was returned (e.g. the booking expired while paying). Final. */
    REFUNDED
}
