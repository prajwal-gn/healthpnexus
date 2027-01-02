package in.healthpnexus.emr;

import java.io.IOException;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new KeycloakRoleConverter());

        http.authorizeHttpRequests(auth -> auth
                    .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                    .requestMatchers("/api/patients/*/encounters").hasAnyRole("clinician", "nurse")
                    .requestMatchers("/api/patients/*/login-link").hasRole("admin")
                    .requestMatchers("/api/patients/*/record").hasAnyRole("clinician", "nurse")
                    // Assessments and addenda are for clinicians only.
                    .requestMatchers("/api/patients/*/encounters/*/assessments", "/api/patients/*/assessments/**")
                        .hasRole("clinician")
                    // Only a clinician closes a visit.
                    .requestMatchers("/api/patients/*/encounters/*/finish").hasRole("clinician")
                    .requestMatchers("/api/patients/*/encounters/**").hasAnyRole("clinician", "nurse")
                    .requestMatchers("/api/patients/**").hasAnyRole("clinician", "nurse", "admin")
                    .anyRequest().denyAll())
            // Callers send a bearer token, never a cookie, so CSRF protection is not needed.
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e
                    .authenticationEntryPoint(SecurityConfig::unauthenticated)
                    .accessDeniedHandler((request, response, denied) -> ApiErrors.write(request, response, 403)))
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
