package com.trusttrace.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.util.*;

@RestControllerAdvice
public class ApiErrorHandler {
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> api(ApiException ex, HttpServletRequest request) {
        ProblemDetail p = problem(ex.status, ex.code, ex.getMessage(), request);
        return ResponseEntity.status(ex.status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ProblemDetail> bad(IllegalArgumentException ex, HttpServletRequest request) {
        ProblemDetail p = problem(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", ex.getMessage(), request);
        return ResponseEntity.unprocessableEntity().contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> validation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        ProblemDetail p = problem(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", "Request validation failed", request);
        p.setProperty("violations", ex.getBindingResult().getFieldErrors().stream().map(e -> Map.of("field", e.getField(), "message", Objects.toString(e.getDefaultMessage(), "invalid"))).toList());
        return ResponseEntity.unprocessableEntity().contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<ProblemDetail> missingHeader(MissingRequestHeaderException ex,HttpServletRequest request){return response(HttpStatus.BAD_REQUEST,"REQUIRED_HEADER_MISSING",ex.getHeaderName()+" header is required",request);}
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException ex,HttpServletRequest request){return response(HttpStatus.BAD_REQUEST,"INVALID_JSON","Request body is not valid JSON",request);}
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> mismatch(MethodArgumentTypeMismatchException ex,HttpServletRequest request){return response(HttpStatus.BAD_REQUEST,"INVALID_PARAMETER","Path or query parameter has an invalid format",request);}
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> duplicate(DataIntegrityViolationException ex,HttpServletRequest request){return response(HttpStatus.CONFLICT,"DOMAIN_UNIQUE_CONFLICT","A tenant-scoped resource key already exists",request);}
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> stale(ObjectOptimisticLockingFailureException ex,HttpServletRequest request){return response(HttpStatus.CONFLICT,"CONCURRENT_STATE_CHANGE","The resource changed during this request",request);}
    @ExceptionHandler(PessimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> locked(PessimisticLockingFailureException ex,HttpServletRequest request){return response(HttpStatus.CONFLICT,"CONCURRENT_STATE_CHANGE","The resource is being changed by another request",request);}
    @ExceptionHandler({NoHandlerFoundException.class,NoResourceFoundException.class})
    ResponseEntity<ProblemDetail> routeNotFound(Exception ex,HttpServletRequest request){return response(HttpStatus.NOT_FOUND,"ROUTE_NOT_FOUND","No API route matches this request",request);}
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> internal(Exception ex, HttpServletRequest request) {
        ProblemDetail p = problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Request could not be completed", request);
        return ResponseEntity.internalServerError().contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
    private ProblemDetail problem(HttpStatus status, String code, String detail, HttpServletRequest request) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
        p.setType(URI.create("about:blank")); p.setTitle(status.getReasonPhrase());
        p.setProperty("code", code); p.setProperty("requestId", Objects.toString(request.getAttribute("requestId"), "unknown"));
        return p;
    }
    private ResponseEntity<ProblemDetail> response(HttpStatus status,String code,String detail,HttpServletRequest request){ProblemDetail p=problem(status,code,detail,request);return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);}
}
