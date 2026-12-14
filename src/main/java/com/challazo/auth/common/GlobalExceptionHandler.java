package com.challazo.auth.common;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.validation.ConstraintViolation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.ExpressionAuthorizationDecision;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.exc.MismatchedInputException;

import com.challazo.auth.security.Permissions;

/**
 * Turns every error into {"detail": {"code": "...", "message": "..."}}.
 *
 * <ul>
 *   <li>{@link AppException}: its own status, code and message.</li>
 *   <li>Request body validation, unreadable JSON and wrong value types (for example an unknown
 *       enum value): 422 VALIDATION_ERROR, the same as FastAPI.</li>
 *   <li>Access denied by a method check: 403 FORBIDDEN.</li>
 *   <li>Other Spring MVC errors (404, 405, ...): their status, code = status name.</li>
 *   <li>Anything else: 500 INTERNAL_ERROR, details only in the log.</li>
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiError> handleAppException(AppException ex) {
        return ResponseEntity.status(ex.getStatus()).body(ApiError.of(ex.getCode(), ex.getMessage()));
    }

    /**
     * {@code @PreAuthorize} refused a logged-in user. Same messages as challazo-backend:
     * Super Admin-only endpoints say "Super admin access required", the others "Admin
     * access required".
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException ex) {
        if (ex instanceof AuthorizationDeniedException denied
                && denied.getAuthorizationResult() instanceof ExpressionAuthorizationDecision decision) {
            String expression = decision.getExpression().getExpressionString();
            if (Permissions.SUPER_ADMIN.equals(expression)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(ApiError.of("SUPER_ADMIN_REQUIRED", "Super admin access required"));
            }
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiError.of("ADMIN_ACCESS_REQUIRED", "Admin access required"));
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiError.of("FORBIDDEN", "You do not have access to this action"));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiError> handleAuthentication(AuthenticationException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiError.of("NOT_AUTHENTICATED", "Not authenticated"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        log.error("Unhandled error", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiError.of("INTERNAL_ERROR", "Something went wrong"));
    }

    /** A query or path parameter failed its constraint, e.g. page=0. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String message = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream().map(error -> {
                    String name = parameterName(result.getMethodParameter());
                    return name + ": " + FieldMessages.of(name, violation(result, error), error.getDefaultMessage());
                }))
                .collect(Collectors.joining("; "));
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                .headers(headers)
                .body(ApiError.of("VALIDATION_ERROR", message.isEmpty() ? "Invalid request" : message));
    }

    private static ConstraintViolation<?> violation(ParameterValidationResult result, MessageSourceResolvable error) {
        try {
            return result.unwrap(error, ConstraintViolation.class);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String parameterName(MethodParameter parameter) {
        RequestParam requestParam = parameter.getParameterAnnotation(RequestParam.class);
        if (requestParam != null && !requestParam.name().isEmpty()) {
            return requestParam.name();
        }
        return toSnakeCase(String.valueOf(parameter.getParameterName()));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> {
                    String field = toSnakeCase(e.getField());
                    ConstraintViolation<?> violation = e.contains(ConstraintViolation.class)
                            ? e.unwrap(ConstraintViolation.class) : null;
                    return field + ": " + FieldMessages.of(field, violation, e.getDefaultMessage());
                })
                .collect(Collectors.joining("; "));
        if (message.isEmpty()) {
            message = "Invalid request";
        }
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                .headers(headers)
                .body(ApiError.of("VALIDATION_ERROR", message));
    }

    /**
     * The body could not be turned into the request object: missing, not JSON, or a field with a
     * value of the wrong type. Reported like other validation errors, naming the field when known:
     * {@code category: Category must be one of NIAT, NON_NIAT, GENERAL}.
     */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                .body(ApiError.of("VALIDATION_ERROR", unreadableMessage(ex)));
    }

    private static String unreadableMessage(HttpMessageNotReadableException ex) {
        JacksonException jackson = findCause(ex, JacksonException.class);
        if (jackson == null) {
            return "body: Request body is required";
        }
        if (jackson instanceof StreamReadException) {
            return "body: Request body must be valid JSON";
        }
        String field = fieldPath(jackson);
        String label = "body".equals(field) ? "Request body" : FieldMessages.label(field);
        if (jackson instanceof MismatchedInputException mismatch && mismatch.getTargetType() != null) {
            return field + ": " + label + " " + expected(mismatch.getTargetType());
        }
        return field + ": " + label + " has an invalid value";
    }

    /** "category", "items[0].name", or "body" when the error is at the top level. */
    private static String fieldPath(JacksonException ex) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference ref : ex.getPath()) {
            if (ref.getPropertyName() != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(ref.getPropertyName());
            } else if (ref.getIndex() >= 0) {
                path.append('[').append(ref.getIndex()).append(']');
            }
        }
        return path.isEmpty() ? "body" : path.toString();
    }

    private static String expected(Class<?> type) {
        if (type.isEnum()) {
            return "must be one of " + Arrays.stream(type.getEnumConstants())
                    .map(GlobalExceptionHandler::jsonValue)
                    .collect(Collectors.joining(", "));
        }
        if (type == Integer.class || type == int.class || type == Long.class || type == long.class) {
            return "must be a whole number";
        }
        if (type == Boolean.class || type == boolean.class) {
            return "must be true or false";
        }
        if (type == String.class) {
            return "must be text";
        }
        if (type == java.util.UUID.class) {
            return "must be a UUID";
        }
        return "has an invalid value";
    }

    /** The enum's JSON value: its @JsonValue method if it has one (for example "Non NIAT"), else its name. */
    private static String jsonValue(Object constant) {
        for (Method method : ((Enum<?>) constant).getDeclaringClass().getMethods()) {
            if (method.isAnnotationPresent(JsonValue.class) && method.getParameterCount() == 0) {
                try {
                    return String.valueOf(method.invoke(constant));
                } catch (ReflectiveOperationException e) {
                    break;
                }
            }
        }
        return ((Enum<?>) constant).name();
    }

    private static <T extends Throwable> T findCause(Throwable ex, Class<T> type) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return type.cast(t);
            }
        }
        return null;
    }

    /** Field names in messages match the JSON body: totalStudents -> total_students. */
    private static String toSnakeCase(String field) {
        return field.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase();
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        String code = status != null ? status.name() : "ERROR";
        String message = (ex instanceof ErrorResponse er && er.getBody().getDetail() != null)
                ? er.getBody().getDetail()
                : (status != null ? status.getReasonPhrase() : "Error");
        return ResponseEntity.status(statusCode).headers(headers).body(ApiError.of(code, message));
    }
}
