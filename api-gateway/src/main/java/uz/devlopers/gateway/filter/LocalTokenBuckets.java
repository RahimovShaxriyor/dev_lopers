package uz.devlopers.gateway.filter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * In-memory token buckets, used for /api/auth/** only while Redis is down (see {@link RateLimits}). The limit is
 * per gateway instance, not shared, which is weaker than the Redis bucket but far better than no limit on the
 * password endpoints. The map is bounded: when it is full, buckets that are full again (idle clients) are dropped;
 * if that is not enough, new clients share one overflow bucket. Existing buckets are never reset, so flooding the
 * map with addresses does not give anybody a fresh burst. The sweep visits every bucket, so it runs at most once per
 * {@link #SWEEP_INTERVAL_MILLIS} and on one thread: a flood of new addresses must not scan the map on every request
 * (that would stall the event loop); between sweeps new clients use the overflow bucket.
 */
class LocalTokenBuckets {

    static final int MAX_KEYS = 100_000;
    static final String OVERFLOW = "overflow";
    static final long SWEEP_INTERVAL_MILLIS = 1_000;

    private final double replenishPerSecond;
    private final double capacity;
    /** Monotonic milliseconds (not the wall clock: it can step back, and the buckets would stop refilling). */
    private final LongSupplier millis;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final AtomicLong lastSweep;

    LocalTokenBuckets(RateLimitProperties.Limit limit, LongSupplier monotonicMillis) {
        this.replenishPerSecond = limit.replenishRate();
        this.capacity = limit.burstCapacity();
        this.millis = monotonicMillis;
        this.lastSweep = new AtomicLong(monotonicMillis.getAsLong() - SWEEP_INTERVAL_MILLIS);
    }

    /** Takes one token for the key; false = over the limit. */
    boolean tryAcquire(String key) {
        long now = millis.getAsLong();
        String bucketKey = key;
        if (buckets.size() >= MAX_KEYS && !buckets.containsKey(key)) {
            long last = lastSweep.get();
            if (now - last >= SWEEP_INTERVAL_MILLIS && lastSweep.compareAndSet(last, now)) {
                buckets.values().removeIf(bucket -> bucket.isFull(now));
            }
            if (buckets.size() >= MAX_KEYS) {
                bucketKey = OVERFLOW;
            }
        }
        return buckets.computeIfAbsent(bucketKey, k -> new Bucket(capacity, now)).tryAcquire(now);
    }

    int size() {
        return buckets.size();
    }

    private final class Bucket {

        private double tokens;
        private long updatedAt;

        Bucket(double tokens, long now) {
            this.tokens = tokens;
            this.updatedAt = now;
        }

        synchronized boolean tryAcquire(long now) {
            refill(now);
            if (tokens >= 1) {
                tokens -= 1;
                return true;
            }
            return false;
        }

        synchronized boolean isFull(long now) {
            refill(now);
            return tokens >= capacity;
        }

        private void refill(long now) {
            if (now > updatedAt) {
                tokens = Math.min(capacity, tokens + (now - updatedAt) / 1000.0 * replenishPerSecond);
                updatedAt = now;
            }
        }
    }
}
