package in.healthpnexus.access;

import java.io.IOException;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, AuditLog audit) throws Exception {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new KeycloakRoleConverter());

        http.authorizeHttpRequests(auth -> auth
                    .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                    .requestMatchers("/api/admin/**").hasRole("admin")
                    .requestMatchers("/api/consents/**").hasRole("patient")
                    .requestMatchers("/api/clinicians").hasAnyRole("patient", "admin")
                    .requestMatchers("/api/clinics").hasRole("patient")
                    .requestMatchers("/api/clinics/**").hasAnyRole("clinician", "nurse")
                    .requestMatchers("/api/tasks/**").hasAnyRole("clinician", "nurse")
                    .requestMatchers("/api/access/**").hasAnyRole("clinician", "nurse")
                    .requestMatchers("/api/**").authenticated()
                    .anyRequest().denyAll())
            // Callers send a bearer token, never a cookie, so CSRF protection is not needed.
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e
                    .authenticationEntryPoint(SecurityConfig::unauthenticated)
                    .accessDeniedHandler((request, response, denied) -> {
                        audit.add(request.getUserPrincipal().getName(), "request.denied",
                                request.getMethod() + " " + request.getRequestURI(), null, null, false);
                        ApiErrors.write(request, response, 403);
                    }))
            .oauth2ResourceServer(o -> o
                    .authenticationEntryPoint(SecurityConfig::unauthenticated)
                    .jwt(j -> j.jwtAuthenticationConverter(converter)));
        return http.build();
    }

    private static void unauthenticated(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException cause) throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        ApiErrors.write(request, response, 401);
    }
}
