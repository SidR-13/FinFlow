package com.finflow.config;

import com.finflow.security.ApiKeyAuthFilter;
import com.finflow.security.JwtAuthFilter;
import jakarta.servlet.DispatcherType;
import java.util.List;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Spring Security setup: stateless requests, the API-key filter first and the JWT filter second,
 * and {@code /api/auth/**} open. Missing or expired credentials answer 401 so that clients know to
 * sign in again (Spring's default is 403).
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

  private final AppProperties appProperties;

  public SecurityConfig(AppProperties appProperties) {
    this.appProperties = appProperties;
  }

  @Bean
  public SecurityFilterChain filterChain(
      HttpSecurity http, JwtAuthFilter jwtFilter, ApiKeyAuthFilter apiKeyFilter) throws Exception {
    return http.cors(cors -> cors.configurationSource(corsConfigurationSource()))
        .csrf(csrf -> csrf.disable())
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth
                    // The second dispatch of an async request (the live-metrics stream finishing).
                    // The first dispatch was authorized, and the token filters do not run again,
                    // so checking it here only ever failed.
                    .dispatcherTypeMatchers(DispatcherType.ASYNC)
                    .permitAll()
                    // The server's own dispatch to render an error. Blocking it turned a crash
                    // during the credential check into 401. A direct request for /error is not
                    // an error dispatch and still needs credentials.
                    .dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(HttpMethod.OPTIONS, "/**")
                    .permitAll()
                    .requestMatchers("/api/auth/**")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        // No or expired credentials is 401, so that clients know to sign in again. Without this
        // Spring Security answers 403, and the frontend stayed signed in on a page of errors.
        .exceptionHandling(
            e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
        // API key filter runs first; JWT filter skips if auth already set
        .addFilterBefore(apiKeyFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(jwtFilter, ApiKeyAuthFilter.class)
        .build();
  }

  // Prevent Spring Boot from auto-registering these filters as plain servlet filters
  // (which would cause them to run twice — once outside and once inside the Security chain)
  @Bean
  public FilterRegistrationBean<JwtAuthFilter> jwtFilterRegistration(JwtAuthFilter filter) {
    FilterRegistrationBean<JwtAuthFilter> reg = new FilterRegistrationBean<>(filter);
    reg.setEnabled(false);
    return reg;
  }

  @Bean
  public FilterRegistrationBean<ApiKeyAuthFilter> apiKeyFilterRegistration(
      ApiKeyAuthFilter filter) {
    FilterRegistrationBean<ApiKeyAuthFilter> reg = new FilterRegistrationBean<>(filter);
    reg.setEnabled(false);
    return reg;
  }

  @Bean
  public CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(appProperties.getCors().getAllowedOrigins());
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("*"));
    config.setAllowCredentials(true);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", config);
    return source;
  }

  @Bean
  public AuthenticationManager authenticationManager(AuthenticationConfiguration config)
      throws Exception {
    return config.getAuthenticationManager();
  }
}
