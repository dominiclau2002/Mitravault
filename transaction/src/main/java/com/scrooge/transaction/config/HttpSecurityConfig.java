package com.scrooge.transaction.config;

import java.util.List;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
public class HttpSecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/api/v1/transactions/**", "/api/v1/fraud/**")
                        .access((authentication, context) -> {
                            Authentication authn = authentication.get();
                            boolean authenticated = authn != null
                                    && authn.isAuthenticated()
                                    && !(authn instanceof AnonymousAuthenticationToken);
                            boolean adminLikeRole = hasAdminLikeRole(authn);
                            return new AuthorizationDecision(authenticated && !adminLikeRole);
                        })
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(Customizer.withDefaults()));
        return http.build();
    }

    private static boolean hasAdminLikeRole(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth)) {
            return false;
        }

        Jwt jwt = jwtAuth.getToken();
        if (jwt == null) {
            return false;
        }

        Object groups = jwt.getClaims().get("cognito:groups");
        if (groups instanceof String text) {
            for (String token : text.split(",")) {
                if (isAdminRole(token)) {
                    return true;
                }
            }
            return false;
        }
        if (groups instanceof Iterable<?> iterable) {
            for (Object group : iterable) {
                if (isAdminRole(group)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isAdminRole(Object value) {
        if (value == null) {
            return false;
        }
        String role = String.valueOf(value).trim().toUpperCase();
        return "ADMIN".equals(role) || "ROOT_ADMIN".equals(role);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of("http://localhost:5173"));
        configuration.setAllowedMethods(List.of("GET", "POST", "PATCH", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setExposedHeaders(List.of("Authorization"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
