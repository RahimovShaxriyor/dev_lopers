package uz.devlopers.booking.exception;

import org.springframework.http.HttpStatus;

/** A downstream service did not answer or answered with an unexpected error. */
public class ServiceUnavailableException extends ApiException {

    public ServiceUnavailableException(String code, String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, code, message);
    }
}
