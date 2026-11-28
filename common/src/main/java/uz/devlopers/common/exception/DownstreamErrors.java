package uz.devlopers.common.exception;

import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;

/**
 * Translates errors from another service (called with RestClient) into our own exceptions.
 * 404 and 409 keep the downstream error code (e.g. SEAT_NOT_AVAILABLE) so the client sees
 * the real reason; anything else means the downstream service is broken or unreachable.
 * The client then gets a fixed text: the exception message contains internal host names, ports and paths
 * ("I/O error on POST request for http://seat-service:8082/internal/..."), so it goes only to the log.
 */
public final class DownstreamErrors {

    private static final Logger log = LoggerFactory.getLogger(DownstreamErrors.class);

    private DownstreamErrors() {
    }

    public static ApiException translate(String serviceName, RestClientException exception) {
        if (exception instanceof HttpStatusCodeException httpError) {
            RemoteProblem problem = readProblem(httpError);
            String code = problem != null && problem.code() != null ? problem.code() : null;
            String detail = problem != null && problem.detail() != null ? problem.detail() : httpError.getStatusText();
            if (httpError.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                return new NotFoundException(code != null ? code : "NOT_FOUND", detail);
            }
            if (httpError.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                return new ConflictException(code != null ? code : "CONFLICT", detail);
            }
        }
        return unavailable(serviceName, exception);
    }

    /** 503 {SERVICE}_UNAVAILABLE with a fixed text for the client; the real error is logged. */
    public static ServiceUnavailableException unavailable(String serviceName, Exception exception) {
        log.warn("{} call failed: {}", serviceName, exception.toString());
        String code = serviceName.toUpperCase(Locale.ROOT).replace('-', '_') + "_UNAVAILABLE";
        return new ServiceUnavailableException(code, serviceName + " is temporarily unavailable");
    }

    private static RemoteProblem readProblem(HttpStatusCodeException httpError) {
        try {
            return httpError.getResponseBodyAs(RemoteProblem.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
