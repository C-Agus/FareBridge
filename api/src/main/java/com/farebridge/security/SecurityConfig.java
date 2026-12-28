package com.farebridge.security;

import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

import com.farebridge.accounts.Role;
import com.farebridge.accounts.SignedInSession;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;

/** Who may call which endpoint. Every request passes through here first. */
@Configuration
@ConditionalOnWebApplication
class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, SignedInSession session, SecurityErrors errors) {
        return http.authorizeHttpRequests(requests -> requests
                        // Everything that isn't listed needs a session (NFR-02). EndpointSecurityTest has its own copy
                        // of the public list, so that opening an endpoint is always a deliberate change in two places.
                        .requestMatchers(GET, "/api/health", "/api/stops", "/api/itineraries").permitAll()
                        .requestMatchers(POST, "/api/accounts", "/api/session").permitAll()
                        // Each role has its own area (ACC-03). An admin is not also operator staff.
                        .requestMatchers("/api/operator/**").hasRole(Role.OPERATOR_STAFF.name())
                        .requestMatchers("/api/admin/**").hasRole(Role.PLATFORM_ADMIN.name())
                        // Only riders buy trips. An account has one role, so staff need another one for that (BKG-01).
                        .requestMatchers("/api/checkout", "/api/checkout/**", "/api/bookings", "/api/bookings/**").hasRole(Role.RIDER.name())
                        // Lets the error page describe a request that already failed. It can't be requested directly.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .anyRequest().authenticated())
                // Every request except a read must repeat the value of the XSRF-TOKEN cookie in the X-XSRF-TOKEN
                // header. Another website can make the browser send the cookie, but it can't read it (NFR-12).
                .csrf(csrf -> csrf.spa())
                .securityContext(context -> context.securityContextRepository(session))
                .exceptionHandling(e -> e.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                // Over HTTPS, browsers are told to use nothing else for this host for a year. The web client's nginx
                // says the same. Other hosts under the same domain are not our decision.
                .headers(headers -> headers.httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(false)))
                // SessionController signs out. Spring's own address would be one that no test lists.
                .logout(AbstractHttpConfigurer::disable)
                // Would keep a refused request in a session, to repeat it after signing in on a page of Spring's own.
                .requestCache(AbstractHttpConfigurer::disable)
                .build();
    }
}
