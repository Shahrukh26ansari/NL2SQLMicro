package com.queriai.gateway.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Global exception handler for the reactive gateway.
 * Converts all unhandled exceptions to structured JSON so the client never
 * receives an HTML error page or raw stack trace.
 *
 * Order(-2) ensures this runs before the default Spring Boot error handler.
 */
@Slf4j
@Order(-2)
@Component
public class GlobalGatewayExceptionHandler implements ErrorWebExceptionHandler {

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        String code    = "GATEWAY_ERROR";
        String message = "An unexpected gateway error occurred";

        if (ex instanceof ResponseStatusException rse) {
            status  = HttpStatus.valueOf(rse.getStatusCode().value());
            message = rse.getReason() != null ? rse.getReason() : status.getReasonPhrase();
            code    = "HTTP_" + status.value();
        }

        log.error("Gateway exception | status={} | path={} | {}",
            status.value(),
            exchange.getRequest().getURI().getPath(),
            ex.getMessage());

        String body = """
            {"errorCode":"%s","message":"%s","path":"%s","timestamp":"%s"}
            """.formatted(
                code,
                message,
                exchange.getRequest().getURI().getPath(),
                Instant.now()
            ).stripIndent();

        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);

        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return exchange.getResponse().writeWith(
            Mono.just(exchange.getResponse().bufferFactory().wrap(bytes))
        );
    }
}
