package uz.devlopers.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class LocalTokenBucketsTest {

    private final AtomicLong millis = new AtomicLong(Instant.parse("2026-11-28T10:00:00Z").toEpochMilli());
    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }
    };

    @Test
    void burstThenRefillPerKey() {
        LocalTokenBuckets buckets = new LocalTokenBuckets(new RateLimitProperties.Limit(2, 3), clock);
        assertThat(buckets.tryAcquire("1.1.1.1")).isTrue();
        assertThat(buckets.tryAcquire("1.1.1.1")).isTrue();
        assertThat(buckets.tryAcquire("1.1.1.1")).isTrue();
        assertThat(buckets.tryAcquire("1.1.1.1")).isFalse();
        assertThat(buckets.tryAcquire("2.2.2.2")).isTrue(); // another client has its own bucket

        millis.addAndGet(500); // 2 per second -> one token back
        assertThat(buckets.tryAcquire("1.1.1.1")).isTrue();
        assertThat(buckets.tryAcquire("1.1.1.1")).isFalse();
    }

    @Test
    void floodingTheMapNeitherGrowsItNorResetsAnExistingBucket() {
        LocalTokenBuckets buckets = new LocalTokenBuckets(new RateLimitProperties.Limit(1, 1), clock);
        assertThat(buckets.tryAcquire("attacker")).isTrue();
        assertThat(buckets.tryAcquire("attacker")).isFalse();
        for (int i = 0; i < LocalTokenBuckets.MAX_KEYS + 10; i++) {
            buckets.tryAcquire("key-" + i);
        }
        assertThat(buckets.size()).isLessThanOrEqualTo(LocalTokenBuckets.MAX_KEYS + 1); // + the overflow bucket
        assertThat(buckets.tryAcquire("attacker")).isFalse(); // still empty: the flood did not reset it
        assertThat(buckets.tryAcquire("newcomer")).isFalse(); // new clients share the (used up) overflow bucket
    }
}
