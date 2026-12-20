package com.pointproof.core.security;

import com.pointproof.core.account.AccessTokens;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Bearer tokens (F2 D5): /admin/** needs the admin token, /internal/** the service token, /api/v1/auth/** the web
 * app's server token (F3), /api/v1/me/** a signed-in user's access token (F3). Health and the public card API are
 * open; everything else is denied.
 */
@Configuration
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, SecurityProperties properties, AccessTokens userTokens) throws Exception {
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .addFilterBefore(new TokenAuthFilter(properties, userTokens), UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(auth -> auth
                        // F6: a streamed chat answer finishes on an async dispatch of a request already authorised.
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/api/v1/cards/**").permitAll()
                        .requestMatchers("/api/v1/auth/**").hasRole("WEB")
                        .requestMatchers("/api/v1/feedback").hasRole("WEB")
                        .requestMatchers("/api/v1/me", "/api/v1/me/**").hasRole("USER")
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .requestMatchers("/internal/**").hasRole("SERVICE")
                        .anyRequest().denyAll());
        return http.build();
    }
}
