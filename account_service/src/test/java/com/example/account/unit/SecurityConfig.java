package com.example.account.unit;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Minimal security filter chain for @WebMvcTest controller unit tests.
 *
 * Does NOT configure OAuth2 resource server — that would require a JwtDecoder
 * and pull in OAuth2ResourceServerAutoConfiguration, both of which add noise.
 * SecurityMockMvcRequestPostProcessors.jwt() injects a JwtAuthenticationToken
 * directly into the SecurityContext, so no token-validation filter is needed.
 *
 * Unauthenticated requests are rejected with HTTP 401 via an explicit entry point.
 */
@TestConfiguration
class SecurityConfig {

    @Bean
    SecurityFilterChain testSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .exceptionHandling(ex -> ex.authenticationEntryPoint(
                        (request, response, authException) ->
                                response.sendError(HttpServletResponse.SC_UNAUTHORIZED)));
        return http.build();
    }
}
