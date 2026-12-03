// Generated using Claude Code.

package com.mangomango.ledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * Class test for {@link GlobalExceptionHandler}. Each handler method is called directly, and all
 * of them are checked against the shared contract in SPEC section 1.1: the right status, an
 * {@code error} code, a message and a non-null {@code details} list.
 */
class GlobalExceptionHandlerClassTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

  private static void assertError(ResponseEntity<ErrorResponse> response, HttpStatus status,
      String code) {
    assertThat(response.getStatusCode()).isEqualTo(status);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().error()).isEqualTo(code);
    assertThat(response.getBody().message()).isNotBlank();
    assertThat(response.getBody().details()).isNotNull();
  }

  @Test
  void serviceExceptionsMapToTheirStatusAndKeepTheirMessage() {
    ResponseEntity<ErrorResponse> validation =
        handler.handleValidation(new ValidationException("bad tokens"));
    ResponseEntity<ErrorResponse> notFound =
        handler.handleNotFound(new NotFoundException("no rule"));
    ResponseEntity<ErrorResponse> forbidden =
        handler.handleForbidden(new ForbiddenException("admins only"));
    final ResponseEntity<ErrorResponse> conflict =
        handler.handleStateConflict(new ConflictException("key reused"));

    assertError(validation, HttpStatus.BAD_REQUEST, "validation_error");
    assertError(notFound, HttpStatus.NOT_FOUND, "not_found");
    assertError(forbidden, HttpStatus.FORBIDDEN, "forbidden");
    assertError(conflict, HttpStatus.CONFLICT, "conflict");
    assertThat(validation.getBody().message()).isEqualTo("bad tokens");
    assertThat(conflict.getBody().message()).isEqualTo("key reused");
  }

  @Test
  void invalidBodyListsEveryFieldErrorSorted() {
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(new Object(), "request");
    errors.addError(new FieldError("request", "outputTokens", "must not be null"));
    errors.addError(
        new FieldError("request", "inputTokens", "must be greater than or equal to 0"));

    ResponseEntity<ErrorResponse> response =
        handler.handleInvalidBody(new MethodArgumentNotValidException(null, errors));

    assertError(response, HttpStatus.BAD_REQUEST, "validation_error");
    assertThat(response.getBody().details()).containsExactly(
        "inputTokens: must be greater than or equal to 0", "outputTokens: must not be null");
  }

  @Test
  void databaseConstraintViolationIsConflictTheClientCanRetry() {
    ResponseEntity<ErrorResponse> response =
        handler.handleConflict(new DataIntegrityViolationException("duplicate key"));

    assertError(response, HttpStatus.CONFLICT, "conflict");
    assertThat(response.getBody().message()).contains("retry");
  }

  @Test
  void invalidParametersAndMalformedRequestsAreBadRequests() {
    ResponseEntity<ErrorResponse> params =
        handler.handleInvalidParams(mock(HandlerMethodValidationException.class));
    ResponseEntity<ErrorResponse> malformed = handler.handleMalformed(
        new HttpMessageNotReadableException("JSON parse error", mock(HttpInputMessage.class)));

    assertError(params, HttpStatus.BAD_REQUEST, "validation_error");
    assertError(malformed, HttpStatus.BAD_REQUEST, "malformed_request");
    assertThat(malformed.getBody().message()).isEqualTo("JSON parse error");
  }
}
