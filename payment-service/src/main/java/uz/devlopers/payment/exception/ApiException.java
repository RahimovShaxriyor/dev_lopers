package uz.devlopers.payment.exception;

import org.springframework.http.HttpStatus;

/**
 * Base business exception. {@code code} is a stable machine-readable error code
 * that clients can rely on; {@code message} is a human-readable English text.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
