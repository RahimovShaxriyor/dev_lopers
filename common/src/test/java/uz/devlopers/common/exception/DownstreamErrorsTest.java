package uz.devlopers.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;

class DownstreamErrorsTest {

    @Test
    void unreachableServiceGivesAFixedTextWithoutInternalAddresses() {
        ApiException error = DownstreamErrors.translate("seat-service", new ResourceAccessException(
                "I/O error on POST request for \"http://seat-service:8082/internal/seats/7/hold\": Connection refused"));
        assertThat(error.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(error.getCode()).isEqualTo("SEAT_SERVICE_UNAVAILABLE");
        assertThat(error.getMessage()).isEqualTo("seat-service is temporarily unavailable")
                .doesNotContain("8082", "/internal", "http://", "Connection refused");
    }
}
