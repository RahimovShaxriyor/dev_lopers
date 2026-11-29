package uz.devlopers.seat.dto;

/**
 * Prices and free seats of one event, for the event card ({@code GET /api/seats/summary}). Money in minor units.
 *
 * @param minPriceMinor          cheapest seat; {@code null} when the event has no seats yet or mixes currencies
 * @param maxPriceMinor          most expensive seat; {@code null} as above
 * @param minAvailablePriceMinor cheapest seat that is free now; {@code null} when nothing is free (sold out) or the
 *                               event is CANCELLED / COMPLETED
 * @param currency               ISO-4217 code of the seats; {@code null} when there are no seats or several currencies
 * @param totalSeats             all seats of the event
 * @param availableSeats         seats free now (an expired hold counts as free, same as in the seat list); always 0
 *                               for a CANCELLED or COMPLETED event
 */
public record EventSeatSummary(
        Long eventId,
        Long minPriceMinor,
        Long maxPriceMinor,
        Long minAvailablePriceMinor,
        String currency,
        long totalSeats,
        long availableSeats
) {
}
