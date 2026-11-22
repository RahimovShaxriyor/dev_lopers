package uz.devlopers.gateway.exception;

import java.net.ConnectException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Errors produced by the gateway itself (unknown route, service down, timeout) are returned
 * in the same Problem Details shape as the services use: {type,title,status,detail,instance,code,timestamp}.
 * Error responses coming FROM a service are passed through unchanged (they already have this shape).
 * Order -2 runs before Spring Boot's default handler (-1).
 */
@Component
@Order(-2)
public class GatewayErrorHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayErrorHandler.class);

    private final JsonMapper jsonMapper;

    public GatewayErrorHandler(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.error(ex);
        }
        ErrorInfo error = classify(ex);
        if (error.status().is5xxServerError()) {
            log.warn("Gateway error {} on {} {}: {}", error.code(), exchange.getRequest().getMethod(),
                    exchange.getRequest().getPath(), ex.toString());
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", error.status().getReasonPhrase());
        body.put("status", error.status().value());
        body.put("detail", error.detail());
        body.put("instance", exchange.getRequest().getPath().value());
        body.put("code", error.code());
        body.put("timestamp", Instant.now().toString());

        byte[] bytes = jsonMapper.writeValueAsBytes(body);
        response.setStatusCode(error.status());
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }

    private ErrorInfo classify(Throwable ex) {
        if (hasCause(ex, ConnectException.class)) {
            return new ErrorInfo(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    "The target service is not available, please try again later");
        }
        if (hasCause(ex, TimeoutException.class)) {
            return new ErrorInfo(HttpStatus.GATEWAY_TIMEOUT, "GATEWAY_TIMEOUT", "The target service did not answer in time");
        }
        if (ex instanceof ResponseStatusException statusException) {
            HttpStatus status = toHttpStatus(statusException.getStatusCode());
            return switch (status) {
                case NOT_FOUND -> new ErrorInfo(status, "NOT_FOUND", "No route for this path");
                case SERVICE_UNAVAILABLE -> new ErrorInfo(status, "SERVICE_UNAVAILABLE",
                        "The target service is not available, please try again later");
                case GATEWAY_TIMEOUT -> new ErrorInfo(status, "GATEWAY_TIMEOUT", "The target service did not answer in time");
                default -> new ErrorInfo(status, status.name(),
                        statusException.getReason() != null ? statusException.getReason() : status.getReasonPhrase());
            };
        }
        log.error("Unexpected gateway error", ex);
        return new ErrorInfo(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected gateway error");
    }

    private static HttpStatus toHttpStatus(HttpStatusCode code) {
        HttpStatus status = HttpStatus.resolve(code.value());
        return status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private static boolean hasCause(Throwable ex, Class<? extends Throwable> type) {
        for (Throwable current = ex; current != null; current = current.getCause()) {
            if (type.isInstance(current)) {
                return true;
            }
            if (current.getCause() == current) {
                break;
            }
        }
        return false;
    }

    private record ErrorInfo(HttpStatus status, String code, String detail) {
    }
}
