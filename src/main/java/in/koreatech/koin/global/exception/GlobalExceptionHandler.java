package in.koreatech.koin.global.exception;

import java.time.DateTimeException;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.apache.catalina.connector.ClientAbortException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.accept.HeaderContentNegotiationStrategy;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.WebUtils;

import in.koreatech.koin.domain.payment.gateway.toss.exception.TossPaymentErrorCode;
import in.koreatech.koin.domain.payment.gateway.toss.exception.TossPaymentException;
import in.koreatech.koin.global.auth.exception.AuthenticationException;
import in.koreatech.koin.global.auth.exception.AuthorizationException;
import in.koreatech.koin.global.code.ApiResponseCode;
import in.koreatech.koin.global.exception.custom.DataNotFoundException;
import in.koreatech.koin.global.exception.custom.DuplicationException;
import in.koreatech.koin.global.exception.custom.ExternalServiceException;
import in.koreatech.koin.global.exception.custom.KoinException;
import in.koreatech.koin.global.exception.custom.KoinIllegalArgumentException;
import in.koreatech.koin.global.exception.custom.KoinIllegalStateException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Set<String> SENSITIVE_HEADERS = Set.of("authorization", "cookie", "x-csrf-token", "x-koin-service-token");
    private static final HeaderContentNegotiationStrategy ACCEPT_HEADER = new HeaderContentNegotiationStrategy();
    private static final MediaType JSON_SUFFIX = new MediaType("application", "*+json");

    // 커스텀 예외

    @ExceptionHandler(CustomException.class)
    public ResponseEntity<Object> handleCustomException(
        HttpServletRequest request,
        CustomException e
    ) {
        return buildErrorResponse(request, e.getErrorCode(), e.getFullMessage());
    }

    @ExceptionHandler(TossPaymentException.class)
    public ResponseEntity<Object> handleTossPaymentException(
        HttpServletRequest request,
        TossPaymentException e
    ) {
        return buildErrorResponse(request, e.getTossPaymentErrorCode(), e.getFullMessage());
    }

    // 표준 예외 및 정의되어 있는 예외

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Object> handleIllegalArgumentException(
        HttpServletRequest request,
        IllegalArgumentException e
    ) {
        return buildErrorResponse(request, ApiResponseCode.ILLEGAL_ARGUMENT, e.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Object> handleIllegalStateException(
        HttpServletRequest request,
        IllegalStateException e
    ) {
        return buildErrorResponse(request, ApiResponseCode.ILLEGAL_STATE, e.getMessage());
    }

    @ExceptionHandler(DateTimeException.class)
    public ResponseEntity<Object> handleDateTimeParseException(
        HttpServletRequest request,
        DateTimeException e
    ) {
        return buildErrorResponse(request, ApiResponseCode.INVALID_DATE_TIME, e.getMessage());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
        MethodArgumentNotValidException ex,
        HttpHeaders headers,
        HttpStatusCode statusCode,
        WebRequest webRequest
    ) {
        HttpServletRequest request = ((ServletWebRequest)webRequest).getRequest();
        ApiResponseCode errorCode = ApiResponseCode.INVALID_REQUEST_BODY;
        String errorTraceId = UUID.randomUUID().toString();

        List<ErrorResponse.FieldError> fieldErrors = getFieldErrors(ex, request);
        String firstErrorMessage = getFirstFieldErrorMessage(fieldErrors, ErrorMessageCatalog.message(request, errorCode));

        requestLogging(request, errorCode.getHttpStatus().value(), firstErrorMessage, errorTraceId);

        ErrorResponse body = new ErrorResponse(
            errorCode.getHttpStatus().value(),
            errorCode.getCode(),
            firstErrorMessage,
            errorTraceId,
            fieldErrors
        );
        return ResponseEntity.status(errorCode.getHttpStatus()).body(body);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
        HttpMessageNotReadableException e,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest webRequest
    ) {
        HttpServletRequest request = ((ServletWebRequest)webRequest).getRequest();
        if (e.getMostSpecificCause() instanceof CustomException ce) {
            return handleCustomException(request, ce);
        }
        return buildErrorResponse(request, ApiResponseCode.NOT_READABLE_HTTP_MESSAGE, e.getMessage());
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
        TypeMismatchException e,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest webRequest
    ) {
        HttpServletRequest request = ((ServletWebRequest)webRequest).getRequest();
        return buildErrorResponse(request, ApiResponseCode.ILLEGAL_ARGUMENT, e.getMessage());
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    public ResponseEntity<Object> handleUnsupportedOperationException(
        HttpServletRequest request,
        UnsupportedOperationException e
    ) {
        return buildErrorResponse(request, ApiResponseCode.UNSUPPORTED_OPERATION, e.getMessage());
    }

    @ExceptionHandler(ClientAbortException.class)
    public ResponseEntity<Object> handleClientAbortException(
        HttpServletRequest request,
        ClientAbortException e
    ) {
        return buildErrorResponse(request, ApiResponseCode.CLIENT_ABORTED, e.getMessage());
    }

    @Override
    public ResponseEntity<Object> handleNoHandlerFoundException(
        NoHandlerFoundException e,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest webRequest
    ) {
        HttpServletRequest request = ((ServletWebRequest)webRequest).getRequest();
        return buildErrorResponse(request, ApiResponseCode.NO_HANDLER_FOUND, e.getMessage());
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Object> handleOptimisticLockException(
        HttpServletRequest request,
        ObjectOptimisticLockingFailureException e
    ) {
        return buildErrorResponse(request, ApiResponseCode.OPTIMISTIC_LOCKING_FAILURE, e.getMessage());
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<Object> handlePessimisticLockException(
        HttpServletRequest request,
        PessimisticLockingFailureException e
    ) {
        return buildErrorResponse(request, ApiResponseCode.OPTIMISTIC_LOCKING_FAILURE, e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleException(
        HttpServletRequest request,
        Exception e
    ) {
        String errorMessage = isWebAuthRequest(request) ? "[REDACTED]" : e.getMessage();
        String errorFile = e.getStackTrace()[0].getFileName();
        int errorLine = e.getStackTrace()[0].getLineNumber();
        String errorName = e.getClass().getSimpleName();
        String detail = String.format("""
                Exception: *%s*
                Location: *%s Line %d*
                                
                ```%s```
                """,
            errorName, errorFile, errorLine, errorMessage);
        log.error("""
            서버에서 에러가 발생했습니다. uri: {} {}
            {}
            """, request.getMethod(), request.getRequestURI(), detail);
        return buildErrorResponse(request, ApiResponseCode.INTERNAL_SERVER_ERROR, e.getMessage());
    }

    // 예외 메시지 구성 로직
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
        Exception e,
        @Nullable Object body,
        HttpHeaders headers,
        HttpStatusCode statusCode,
        WebRequest webRequest
    ) {
        HttpServletRequest request = ((ServletWebRequest)webRequest).getRequest();
        return buildErrorResponse(request, HttpStatus.valueOf(statusCode.value()), e.getMessage());
    }

    private void requestLogging(
        HttpServletRequest request,
        int httpStatus,
        String errorMessage,
        String errorTraceId
    ) {
        // 파싱/검증 예외의 메시지에도 로그인 본문 일부가 포함될 수 있다.
        String safeMessage = isWebAuthRequest(request) ? "[REDACTED]" : errorMessage;
        log.warn("[{}] {} | errorTraceId={}", httpStatus, safeMessage, errorTraceId);
        log.debug("Request: {} {}", request.getMethod(), request.getRequestURI());
        log.debug("Headers: {}", getHeaders(request));
        log.debug("Query String: {}", getQueryString(request));
        log.debug("Body: {}", getRequestBody(request));
    }

    private ResponseEntity<Object> buildErrorResponse(
        HttpServletRequest request,
        ApiResponseCode errorCode,
        String errorMessage
    ) {
        String errorTraceId = UUID.randomUUID().toString();
        requestLogging(request, errorCode.getHttpStatus().value(), errorMessage, errorTraceId);

        ErrorResponse response = new ErrorResponse(
            errorCode.getHttpStatus().value(),
            errorCode.getCode(),
            ErrorMessageCatalog.message(request, errorCode),
            errorTraceId
        );
        return ResponseEntity.status(response.status()).body(response);
    }

    private ResponseEntity<Object> buildErrorResponse(
        HttpServletRequest request,
        TossPaymentErrorCode errorCode,
        String errorMessage
    ) {
        String errorTraceId = UUID.randomUUID().toString();
        requestLogging(request, errorCode.getHttpStatus().value(), errorMessage, errorTraceId);

        ErrorResponse response = new ErrorResponse(
            errorCode.getHttpStatus().value(),
            errorCode.getCode(),
            ErrorMessageCatalog.fallback(request, errorCode.getHttpStatus().value(), errorCode.getMessage()),
            errorTraceId
        );
        return ResponseEntity.status(response.status()).body(response);
    }

    private Map<String, Object> getHeaders(HttpServletRequest request) {
        Map<String, Object> headerMap = new HashMap<>();
        Enumeration<String> headerArray = request.getHeaderNames();
        while (headerArray.hasMoreElements()) {
            String headerName = headerArray.nextElement();
            headerMap.put(headerName, SENSITIVE_HEADERS.contains(headerName.toLowerCase(Locale.ROOT))
                ? "[REDACTED]" : request.getHeader(headerName));
        }
        return headerMap;
    }

    private String getQueryString(HttpServletRequest httpRequest) {
        if (isWebAuthRequest(httpRequest)) {
            return "[REDACTED]";
        }
        String queryString = httpRequest.getQueryString();
        if (queryString == null) {
            return " - ";
        }
        return queryString;
    }

    private boolean isWebAuthRequest(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String path = pattern == null ? request.getRequestURI() : pattern.toString();
        return path.endsWith("/v2/web/auth") || path.contains("/v2/web/auth/");
    }

    private String getRequestBody(HttpServletRequest request) {
        if (isWebAuthRequest(request)) {
            return "[REDACTED]";
        }
        var wrapper = WebUtils.getNativeRequest(request, ContentCachingRequestWrapper.class);
        if (wrapper == null) {
            return " - ";
        }
        try {
            // body 가 읽히지 않고 예외처리 되는 경우에 캐시하기 위함
            wrapper.getInputStream().readAllBytes();
            byte[] buf = wrapper.getContentAsByteArray();
            if (buf.length == 0) {
                return " - ";
            }
            return new String(buf, wrapper.getCharacterEncoding());
        } catch (Exception e
        ) {
            return " - ";
        }
    }

    private List<ErrorResponse.FieldError> getFieldErrors(MethodArgumentNotValidException ex, HttpServletRequest request) {
        return ex.getBindingResult()
            .getFieldErrors()
            .stream()
            .map(error -> toFieldError(error, request))
            .toList();
    }

    private ErrorResponse.FieldError toFieldError(FieldError fe, HttpServletRequest request) {
        String field = fe.getField();
        String constraint = Objects.requireNonNull(fe.getCode());
        String message = Objects.requireNonNullElse(
            fe.getDefaultMessage(), ApiResponseCode.INVALID_REQUEST_BODY.getMessage()
        );

        return new ErrorResponse.FieldError(field, ErrorMessageCatalog.validation(request, constraint, message), constraint);
    }

    private String getFirstFieldErrorMessage(List<ErrorResponse.FieldError> fields, String defaultMessage) {
        if (fields.isEmpty()) {
            return defaultMessage;
        }
        return fields.get(0).message();
    }

    // Deprecated : 아래 코드부터는 에러코드 작업을 하며 없어질 예정입니다.
    @ExceptionHandler(KoinException.class)
    public ResponseEntity<Object> handleIllegalArgumentException(
        HttpServletRequest request,
        KoinException e
    ) {
        return buildErrorResponse(request, HttpStatus.BAD_REQUEST, e.getFullMessage());
    }

    @ExceptionHandler(KoinIllegalArgumentException.class)
    public ResponseEntity<Object> handleIllegalArgumentException(
        HttpServletRequest request,
        KoinIllegalArgumentException e
    ) {
        return buildErrorResponse(request, HttpStatus.BAD_REQUEST, e.getFullMessage());
    }

    @ExceptionHandler(KoinIllegalStateException.class)
    public ResponseEntity<Object> handleIllegalStateException(
        HttpServletRequest request,
        KoinIllegalStateException e
    ) {
        return buildErrorResponse(request, HttpStatus.INTERNAL_SERVER_ERROR, e.getFullMessage());
    }

    @ExceptionHandler(AuthorizationException.class)
    public ResponseEntity<Object> handleAuthorizationException(
        HttpServletRequest request,
        AuthorizationException e
    ) {
        return buildErrorResponse(request, HttpStatus.FORBIDDEN, e.getFullMessage());
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Object> handleAuthenticationException(
        HttpServletRequest request,
        AuthenticationException e
    ) {
        ApiResponseCode errorCode = ApiResponseCode.UNAUTHORIZED_USER;
        if (acceptsJson(request)) {
            return buildErrorResponse(request, errorCode, e.getFullMessage());
        }

        HttpStatus status = errorCode.getHttpStatus();
        requestLogging(request, status.value(), e.getFullMessage(), UUID.randomUUID().toString());
        return ResponseEntity.status(status).build();
    }

    private boolean acceptsJson(HttpServletRequest request) {
        try {
            return ACCEPT_HEADER.resolveMediaTypes(new ServletWebRequest(request)).stream()
                .anyMatch(type -> type.getQualityValue() > 0
                    && (type.isCompatibleWith(MediaType.APPLICATION_JSON) || type.isCompatibleWith(JSON_SUFFIX)));
        } catch (HttpMediaTypeNotAcceptableException e) {
            return false;
        }
    }

    @ExceptionHandler(DataNotFoundException.class)
    public ResponseEntity<Object> handleDataNotFoundException(
        HttpServletRequest request,
        DataNotFoundException e
    ) {
        return buildErrorResponse(request, HttpStatus.NOT_FOUND, e.getFullMessage());
    }

    @ExceptionHandler(DuplicationException.class)
    public ResponseEntity<Object> handleDataNotFoundException(
        HttpServletRequest request,
        DuplicationException e
    ) {
        return buildErrorResponse(request, HttpStatus.CONFLICT, e.getFullMessage());
    }

    @ExceptionHandler(ExternalServiceException.class)
    public ResponseEntity<Object> handleExternalServiceException(
        HttpServletRequest request,
        ExternalServiceException e
    ) {
        return buildErrorResponse(request, HttpStatus.INTERNAL_SERVER_ERROR, e.getFullMessage());
    }

    private ResponseEntity<Object> buildErrorResponse(
        HttpServletRequest request,
        HttpStatus httpStatus,
        String errorMessage
    ) {
        String errorTraceId = UUID.randomUUID().toString();
        requestLogging(request, httpStatus.value(), errorMessage, errorTraceId);
        var response = new ErrorResponse(httpStatus.value(), ErrorMessageCatalog.fallback(request, httpStatus.value(), errorMessage), errorTraceId);
        return ResponseEntity.status(httpStatus).body(response);
    }

    private ResponseEntity<Object> buildErrorResponseWithErrorCode(
        HttpServletRequest request,
        HttpStatus httpStatus,
        String errorMessage,
        String errorCode
    ) {
        String errorTraceId = UUID.randomUUID().toString();
        requestLogging(request, httpStatus.value(), errorMessage, errorTraceId);
        var response = new ErrorResponse(httpStatus.value(), errorCode, ErrorMessageCatalog.message(request, errorCode, httpStatus.value(), errorMessage), errorTraceId);
        return ResponseEntity.status(httpStatus).body(response);
    }
}
