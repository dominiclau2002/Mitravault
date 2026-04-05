package com.scrooge.clientservice.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs whether inbound requests contain an Authorization header.
 * This helps distinguish "missing header" from "invalid token" when 401s occur.
 */
public class AuthHeaderLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AuthHeaderLoggingFilter.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String authorization = request.getHeader("Authorization");
        boolean authHeaderPresent = authorization != null && !authorization.isBlank();
        boolean bearerScheme = authHeaderPresent && authorization.startsWith("Bearer ");

        log.info(
                "Inbound request auth: method={} path={} authHeaderPresent={} bearerScheme={}",
                request.getMethod(),
                request.getRequestURI(),
                authHeaderPresent,
                bearerScheme);

        filterChain.doFilter(request, response);
    }
}
