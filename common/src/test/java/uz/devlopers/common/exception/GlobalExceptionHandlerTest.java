package uz.devlopers.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.CannotCreateTransactionException;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void ownDatabaseDownGives503WithAFixedText() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/payments/1");
        ResponseEntity<ProblemDetail> response = handler.handleDatabaseUnavailable(new CannotCreateTransactionException(
                "Could not open JPA EntityManager: Connection to postgres-payment:5432 refused"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getProperties()).containsEntry("code", "DATABASE_UNAVAILABLE");
        assertThat(body.getDetail()).doesNotContain("postgres", "5432");
    }
}
