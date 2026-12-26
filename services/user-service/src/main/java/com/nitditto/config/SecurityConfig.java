package com.nitditto.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

  private final JwtProvider jwtProvider;

  @Bean
  public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    http.csrf(csrf -> csrf.disable())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .exceptionHandling(
            handling -> handling.authenticationEntryPoint(
                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
        .authorizeHttpRequests(
            auth -> auth
                .requestMatchers("/", "/auth/**", "/internal/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/admin/audit").hasRole("SYSTEM_ADMIN")
                .requestMatchers("/api/users/airline-staff/**").hasRole("AIRLINE_OWNER")
                .requestMatchers(HttpMethod.GET, "/api/users").hasRole("SYSTEM_ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/users").hasRole("SYSTEM_ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/users/*/password-reset").hasRole("SYSTEM_ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/users/batch-by-ids").hasRole("SYSTEM_ADMIN")
                .requestMatchers(HttpMethod.PATCH, "/api/users/*/status", "/api/users/*/role").hasRole("SYSTEM_ADMIN")
                .anyRequest().authenticated()
        )
        .addFilterBefore(new JwtAuthenticationFilter(this.jwtProvider),
            UsernamePasswordAuthenticationFilter.class);
    return http.build();
  }

  @Bean
  public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }
}
