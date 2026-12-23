
package com.example.paymentservice.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-Correlation-ID";

    private static final Pattern SAFE_ID =
            Pattern.compile("[A-Za-z0-9._-]{1,128}");

    private static final Logger log =
            LoggerFactory.getLogger(CorrelationIdFilter.class);

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String suppliedId = request.getHeader(HEADER_NAME);

        String correlationId = suppliedId != null && SAFE_ID.matcher(suppliedId).matches()
                ? suppliedId
                : UUID.randomUUID().toString();

        MDC.put("correlationId", correlationId);
        MDC.put("service", "payment-service");

        response.setHeader(HEADER_NAME, correlationId);

        long startedAt = System.nanoTime();

        try {
            filterChain.doFilter(request, response);

            log.info(
                    "HTTP request completed method={} path={} status={} durationMs={}",
                    request.getMethod(),
                    request.getRequestURI(),
                    response.getStatus(),
                    (System.nanoTime() - startedAt) / 1_000_000
            );

        } catch (IOException | ServletException | RuntimeException exception) {

            log.error(
                    "HTTP request failed method={} path={} durationMs={}",
                    request.getMethod(),
                    request.getRequestURI(),
                    (System.nanoTime() - startedAt) / 1_000_000,
                    exception
            );

            throw exception;

        } finally {
            MDC.remove("correlationId");
            MDC.remove("service");
        }
    }
}
