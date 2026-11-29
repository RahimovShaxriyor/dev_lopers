package uz.devlopers.gateway.filter;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The proxies whose X-Forwarded-For the gateway believes: the nginx of the web site (compose service {@code web}) and,
 * with the {@code tls} profile, Caddy. A request from any other address (for example straight to the gateway's
 * published port) is limited by its TCP address, whatever X-Forwarded-For it sends.
 * <p>Container addresses change when a container is recreated, so the host names are looked up again every
 * {@link #REFRESH} in a background thread (never on a request thread). A name that does not resolve (Caddy is not
 * started without the tls profile) is simply skipped. Until the first lookup succeeds nobody is trusted:
 * visitors then share the proxy's address for a few seconds (stricter, never looser).
 */
final class TrustedProxies implements AutoCloseable {

    static final Duration REFRESH = Duration.ofSeconds(10);
    private static final Logger log = LoggerFactory.getLogger(TrustedProxies.class);

    private final List<String> hosts;
    private final ScheduledExecutorService refresher;
    private volatile Set<InetAddress> addresses = Set.of();

    /** An empty list trusts nobody; the caller then decides what that means. */
    TrustedProxies(List<String> hosts) {
        this.hosts = List.copyOf(hosts);
        resolve();
        if (this.hosts.isEmpty()) {
            this.refresher = null;
        } else {
            this.refresher = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "trusted-proxies");
                thread.setDaemon(true);
                return thread;
            });
            refresher.scheduleWithFixedDelay(this::resolve, REFRESH.toMillis(), REFRESH.toMillis(),
                    TimeUnit.MILLISECONDS);
        }
    }

    boolean isEmpty() {
        return hosts.isEmpty();
    }

    boolean isTrusted(InetSocketAddress peer) {
        return peer != null && peer.getAddress() != null && addresses.contains(peer.getAddress());
    }

    private void resolve() {
        Set<InetAddress> resolved = new HashSet<>();
        for (String host : hosts) {
            try {
                resolved.addAll(List.of(InetAddress.getAllByName(host)));
            } catch (UnknownHostException e) {
                log.debug("Trusted proxy {} is not resolvable now", host);
            } catch (RuntimeException e) {
                log.warn("Cannot resolve trusted proxy {}: {}", host, e.toString());
            }
        }
        addresses = Set.copyOf(resolved);
    }

    @Override
    public void close() {
        if (refresher != null) {
            refresher.shutdownNow();
        }
    }
}
