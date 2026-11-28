package uz.devlopers.booking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "bookings")
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, length = 64)
    private String userId;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "seat_id", nullable = false)
    private Long seatId;

    /** Price copied from the seat at booking time, in minor units (tiyin). */
    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BookingStatus status;

    /** Secret shared with seat-service: proves that this booking owns the seat hold. Never exposed in the API. */
    @Column(name = "hold_token", nullable = false, unique = true)
    private UUID holdToken;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Set when payment-service starts confirming the booking. */
    @Column(name = "payment_id")
    private Long paymentId;

    @Column(name = "ticket_id")
    private UUID ticketId;

    /** Set when a paid booking is refunded (REFUNDING / REFUNDED). */
    @Enumerated(EnumType.STRING)
    @Column(name = "refund_reason", length = 30)
    private RefundReason refundReason;

    /** Failed attempts of the refund steps (ticket, payment, seat). */
    @Column(name = "refund_retry_count", nullable = false)
    private int refundRetryCount;

    /** When the refund job should try the refund steps again; null = nothing left to do. */
    @Column(name = "refund_next_retry_at")
    private Instant refundNextRetryAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    public boolean isOwnedBy(String user) {
        return userId.equals(user);
    }

    public Long getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public Long getEventId() {
        return eventId;
    }

    public void setEventId(Long eventId) {
        this.eventId = eventId;
    }

    public Long getSeatId() {
        return seatId;
    }

    public void setSeatId(Long seatId) {
        this.seatId = seatId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public void setAmountMinor(long amountMinor) {
        this.amountMinor = amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public BookingStatus getStatus() {
        return status;
    }

    public void setStatus(BookingStatus status) {
        this.status = status;
    }

    public UUID getHoldToken() {
        return holdToken;
    }

    public void setHoldToken(UUID holdToken) {
        this.holdToken = holdToken;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public UUID getTicketId() {
        return ticketId;
    }

    public RefundReason getRefundReason() {
        return refundReason;
    }

    public int getRefundRetryCount() {
        return refundRetryCount;
    }

    public Instant getRefundNextRetryAt() {
        return refundNextRetryAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
