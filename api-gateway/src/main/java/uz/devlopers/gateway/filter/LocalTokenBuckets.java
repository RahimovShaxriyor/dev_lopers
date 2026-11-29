package uz.devlopers.gateway.filter;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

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
    /** `now` is read before the bucket lock, so another thread may see a slightly older time; only more is a step. */
    static final long CLOCK_STEP_BACK_MILLIS = 1_000;

    private final double replenishPerSecond;
    private final double capacity;
    private final Clock clock;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final AtomicLong lastSweep = new AtomicLong(0);

    LocalTokenBuckets(RateLimitProperties.Limit limit, Clock clock) {
        this.replenishPerSecond = limit.replenishRate();
        this.capacity = limit.burstCapacity();
        this.clock = clock;
    }

    /** Takes one token for the key; false = over the limit. */
    boolean tryAcquire(String key) {
        long now = clock.millis();
        String bucketKey = key;
        if (buckets.size() >= MAX_KEYS && !buckets.containsKey(key)) {
            long last = lastSweep.get();
            // the wall clock may step back (more than a stale read of another thread, which is a few ms)
            boolean due = now - last >= SWEEP_INTERVAL_MILLIS || last - now > CLOCK_STEP_BACK_MILLIS;
            if (due && lastSweep.compareAndSet(last, now)) {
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
            } else if (updatedAt - now > CLOCK_STEP_BACK_MILLIS) {
                updatedAt = now; // the wall clock stepped back: count from here instead of waiting for it to catch up
            }
        }
    }
}
