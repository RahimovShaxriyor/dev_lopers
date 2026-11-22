package uz.devlopers.booking.exception;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** The fields we read from another service's Problem Details error response. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RemoteProblem(Integer status, String code, String detail) {
}
