package dev.argos.core.console.web;

import dev.argos.core.connections.RequestException;
import dev.argos.core.console.ConsoleErrors;
import dev.argos.protocol.ProtocolException;
import dev.argos.protocol.rpc.ErrorCodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Errors of the Console API as {@code {"code": ..., "message": ...}} with a fitting HTTP status. */
@RestControllerAdvice(basePackages = "dev.argos.core.console")
class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    record ApiError(String code, String message) {
    }

    @ExceptionHandler(RequestException.class)
    ResponseEntity<ApiError> request(RequestException e) {
        return ResponseEntity.status(status(e.code())).body(new ApiError(e.code(), e.getMessage()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class, ProtocolException.class, IllegalArgumentException.class})
    ResponseEntity<ApiError> badRequest(Exception e) {
        return ResponseEntity.badRequest().body(new ApiError(ErrorCodes.INVALID_REQUEST, "The request is not valid"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiError> tooLarge(Exception e) {
        return ResponseEntity.badRequest().body(new ApiError(ErrorCodes.INVALID_REQUEST,
                "Pictures are limited to 10 MB"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiError> method(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(new ApiError(ErrorCodes.INVALID_REQUEST, "Method not allowed"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiError> notFound(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(ErrorCodes.NOT_FOUND, "Not found"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception e) {
        log.error("Console request failed", e);
        return ResponseEntity.internalServerError()
                .body(new ApiError(ErrorCodes.INTERNAL, "Something went wrong in the Argos Core"));
    }

    static HttpStatus status(String code) {
        return switch (code) {
            case ConsoleErrors.UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case ConsoleErrors.STEP_UP_REQUIRED, ConsoleErrors.FORBIDDEN_ORIGIN, ConsoleErrors.ACCOUNT_PENDING,
                    ConsoleErrors.ACCOUNT_LOCKED, ConsoleErrors.ONBOARDING_ENDED, ErrorCodes.NO_PERMISSION,
                    ErrorCodes.TARGET_PROTECTED, ErrorCodes.CONSOLE_ONLY -> HttpStatus.FORBIDDEN;
            case ErrorCodes.NOT_FOUND, ErrorCodes.UNKNOWN_PLAYER -> HttpStatus.NOT_FOUND;
            case ErrorCodes.ALREADY_REVOKED -> HttpStatus.CONFLICT;
            case ConsoleErrors.THROTTLED, ErrorCodes.COOLDOWN -> HttpStatus.TOO_MANY_REQUESTS;
            case ErrorCodes.INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
            default -> HttpStatus.BAD_REQUEST;
        };
    }
}
