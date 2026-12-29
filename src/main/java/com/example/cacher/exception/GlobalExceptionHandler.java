package com.example.cacher.exception;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.bind.annotation.*;
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(ProxyException.class)
    public ProblemDetail proxy(ProxyException ex) { return problem(ex.getStatus(), ex.getCode(), ex.getMessage()); }
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class, HandlerMethodValidationException.class, org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    public ProblemDetail validation(Exception ex) { return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "İstek alanlarını, sorgu parametrelerini ve JSON gövdesini kontrol edin."); }
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public ProblemDetail database(Exception ex) { return problem(HttpStatus.SERVICE_UNAVAILABLE, "DATABASE_UNAVAILABLE", "Veritabanı işlemi tamamlanamadı."); }
    private ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(code);
        problem.setProperty("code", code);
        return problem;
    }
}
