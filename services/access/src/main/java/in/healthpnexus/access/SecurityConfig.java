package in.healthpnexus.access;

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
                    .requestMatchers("/api/admin/**").hasRole("admin")
                    .requestMatchers("/api/consents/**").hasRole("patient")
                    .requestMatchers("/api/clinicians").hasAnyRole("patient", "admin")
                    .requestMatchers("/api/clinics/**").hasRole("clinician")
                    .requestMatchers("/api/tasks/**").hasRole("clinician")
                    .requestMatchers("/api/access/**").hasRole("clinician")
                    .requestMatchers("/api/**").authenticated()
                    .anyRequest().denyAll())
            // Callers send a bearer token, never a cookie, so CSRF protection is not needed.
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(converter)));
        return http.build();
    }
}
