package com.stockflow.identity.internal;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JwtProperties.class)
class SecurityConfig {

    private static final String[] MANAGEMENT_ROLES = {"ADMIN", "MANAGER"};
    private static final Set<String> TOKENLESS_PATHS = Set.of("/api/v1/auth/login", "/api/v1/auth/refresh");

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ProblemSecurityHandlers problems, JwtDecoder decoder,
            UserRepository users) throws Exception {
        var userConverter = new BearerUserConverter(users);
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .oauth2ResourceServer(oauth -> oauth
                        .bearerTokenResolver(bearerTokenResolver())
                        .jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(userConverter))
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/refresh").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/products/**").hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers(HttpMethod.PUT, "/api/v1/products/*").hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/products/*/status").hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers(HttpMethod.POST, "/api/v1/categories").hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers(HttpMethod.PUT, "/api/v1/categories/*").hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/categories/*/status").hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers(HttpMethod.POST, "/api/v1/suppliers").hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers(HttpMethod.PUT, "/api/v1/suppliers/*").hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/suppliers/*/status").hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers(HttpMethod.POST, "/api/v1/stock-movements/adjustments")
                        .hasAnyRole(MANAGEMENT_ROLES)
                        .requestMatchers("/api/v1/users/me/**").authenticated()
                        .requestMatchers("/api/v1/users/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/audit-logs/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/dashboard").hasAnyRole(MANAGEMENT_ROLES)
                        .anyRequest().authenticated())
                .build();
    }

    // o filtro valida qualquer Authorization, até em rota pública, e um acesso expirado derrubaria a própria renovação
    private static BearerTokenResolver bearerTokenResolver() {
        var defaultResolver = new DefaultBearerTokenResolver();
        return request -> TOKENLESS_PATHS.contains(request.getRequestURI()) ? null : defaultResolver.resolve(request);
    }

    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties) {
        var key = new SecretKeySpec(properties.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        // o padrão do spring tolera 60 segundos de relógio, com um único servidor não há o que compensar
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        return decoder;
    }

    @Bean
    PasswordEncoder passwordEncoder(@Value("${stockflow.security.bcrypt-strength}") int strength) {
        return new DelegatingPasswordEncoder("bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder(strength)));
    }
}
