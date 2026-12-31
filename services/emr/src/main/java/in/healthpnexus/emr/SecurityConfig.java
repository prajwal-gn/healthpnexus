package in.healthpnexus.emr;

import jakarta.servlet.DispatcherType;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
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
                    .requestMatchers("/api/patients/*/encounters/**").hasAnyRole("clinician", "nurse")
                    .requestMatchers("/api/patients/**").hasAnyRole("clinician", "nurse", "admin")
                    .anyRequest().denyAll())
            // Callers send a bearer token, never a cookie, so CSRF protection is not needed.
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(converter)));
        return http.build();
    }
}
