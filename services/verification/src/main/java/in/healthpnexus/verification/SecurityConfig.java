package in.healthpnexus.verification;


import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http)
            throws Exception {

        JwtAuthenticationConverter jwtConverter =
                new JwtAuthenticationConverter();

        jwtConverter.setJwtGrantedAuthoritiesConverter(
                jwt -> new KeycloakRoleConverter()
                        .convert(jwt)
                        .getAuthorities()
        );

        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session
                    .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                    .dispatcherTypeMatchers(
                            jakarta.servlet.DispatcherType.ERROR).permitAll()
                    .requestMatchers("/api/**").hasRole("clinician")
                    .anyRequest().denyAll()
            )
            .exceptionHandling(e -> e
                    .authenticationEntryPoint(SecurityConfig::unauthenticated)
                    .accessDeniedHandler((request, response, denied) -> ApiErrors.write(request, response, 403)))
            .oauth2ResourceServer(oauth2 -> oauth2
                    .authenticationEntryPoint(SecurityConfig::unauthenticated)
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtConverter))
            );

        return http.build();
    }

    private static void unauthenticated(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException cause) throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        ApiErrors.write(request, response, 401);
    }
}
