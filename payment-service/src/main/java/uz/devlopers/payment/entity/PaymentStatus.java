package uz.devlopers.payment.entity;

public enum PaymentStatus {
    /** Created, provider not answered yet. */
    PENDING,
    /** Money was charged. */
    SUCCESS,
    /** Provider declined the payment. Final. */
    FAILED,
    /** Money was returned (e.g. the booking expired while paying). Final. */
    REFUNDED
}
