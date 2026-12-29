package com.example.cacher.exception;
import org.springframework.http.HttpStatus;
public class ProxyException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    public ProxyException(HttpStatus status, String code, String message) { this(status, code, message, null); }
    public ProxyException(HttpStatus status, String code, String message, Throwable cause) {
        super(message, cause); this.status = status; this.code = code;
    }
    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}
