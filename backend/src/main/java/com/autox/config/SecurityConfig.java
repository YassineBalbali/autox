package com.autox.config;

import com.autox.api.error.SecurityProblemHandlers;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Stateless, header-based security. No sessions, no cookies, no CSRF tokens — the
 * API must behave identically for the Angular app and for a native mobile client,
 * neither of which can rely on a browser session.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /** Nothing may be loaded by, or frame, a response from the API. */
    static final String API_CONTENT_SECURITY_POLICY = "default-src 'none'; frame-ancestors 'none'";

    /**
     * BCrypt at cost 12: roughly 250 ms per hash on current hardware, which makes
     * offline cracking expensive while keeping login responsive. The cost is stored
     * in the hash, so raising it later leaves existing hashes verifiable. Only the test
     * profile sets it lower ({@link AuthProperties#passwordHashCost()}).
     */
    @Bean
    PasswordEncoder passwordEncoder(AuthProperties auth) {
        return new BCryptPasswordEncoder(auth.passwordHashCost());
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http,
                                    SecurityProblemHandlers problemHandlers,
                                    CorsConfigurationSource corsConfigurationSource,
                                    CurrentAdminAuthenticationConverter authentication) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                // Spring Security already sends nosniff, X-Frame-Options: DENY, no-store and —
                // on a secure request — HSTS. Three more, because every response under /api
                // is data and never a document:
                .headers(headers -> headers
                        // An API response has no business loading anything or being framed.
                        // Scoped to /api: the Swagger UI is a page, and needs its scripts.
                        .addHeaderWriter(new org.springframework.security.web.header.writers
                                .DelegatingRequestMatcherHeaderWriter(
                                request -> request.getRequestURI().startsWith("/api/"),
                                new org.springframework.security.web.header.writers.StaticHeadersWriter(
                                        "Content-Security-Policy", API_CONTENT_SECURITY_POLICY)))
                        // Listing ids and reset tokens appear in URLs; none should travel on.
                        .referrerPolicy(referrer -> referrer.policy(
                                org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter
                                        .ReferrerPolicy.NO_REFERRER))
                        .permissionsPolicyHeader(permissions -> permissions.policy(
                                "camera=(), microphone=(), geolocation=(), payment=()")))
                .authorizeHttpRequests(auth -> auth
                        // Obtaining or renewing credentials cannot itself require credentials.
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/auth/register",
                                "/api/v1/auth/login",
                                "/api/v1/auth/refresh",
                                "/api/v1/auth/logout",
                                // Recovering an account is for the people who cannot sign in.
                                "/api/v1/auth/password/forgot",
                                "/api/v1/auth/password/reset",
                                // The link can be opened on a device that is not signed in.
                                "/api/v1/auth/email/verify",
                                // From a link in an e-mail: the signed token is the authority.
                                "/api/v1/saved-searches/unsubscribe",
                                "/api/v1/favourites/unsubscribe",
                                // « Pour vous » is for everyone: the device sends ids, nothing is kept.
                                "/api/v1/listings/recommendations",
                                "/api/v1/listings/recommendations/clicks",
                                // Notices and appeals are for everyone (DSA Art. 16, 20); the links
                                // in the e-mails are the authority.
                                "/api/v1/listings/*/notice",
                                "/api/v1/notices/confirm",
                                "/api/v1/report-appeals",
                                "/api/v1/report-appeals/lookup").permitAll()
                        // Liveness and readiness for a load balancer, which has no account.
                        // Only `health` is exposed, and it is configured to return a status
                        // and nothing else — see `management.*` in application.yml.
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        // The seller's own views stay private. Declared before the public
                        // rule below, which would otherwise match /listings/mine as an id.
                        .requestMatchers(HttpMethod.GET, "/api/v1/listings/mine", "/api/v1/listings/mine/**")
                            .authenticated()
                        // The shop window: searchable and linkable without an account, with
                        // the listings like each one.
                        .requestMatchers(HttpMethod.GET, "/api/v1/listings", "/api/v1/listings/*",
                                "/api/v1/listings/*/similar").permitAll()
                        // The directory of professionals and their pages, public like their listings.
                        // Writing to a dealer from the page is not: /dealers/*/conversation is a POST.
                        .requestMatchers(HttpMethod.GET, "/api/v1/dealers", "/api/v1/dealers/*").permitAll()
                        // La Cote: a valuation is public, like the listings it is made from.
                        .requestMatchers(HttpMethod.GET, "/api/v1/valuation", "/api/v1/valuation/engines").permitAll()
                        // Tendances du marché: aggregates of public listings.
                        .requestMatchers(HttpMethod.GET, "/api/v1/market/**").permitAll()
                        // Vocabularies a client needs before it can render a login form, let
                        // alone a search form. Public for the same reason the search is.
                        .requestMatchers(HttpMethod.GET, "/api/v1/reference/**").permitAll()
                        // The yearly transparency figures (DSA Art. 15 and 24): counts only, for anyone.
                        .requestMatchers(HttpMethod.GET, "/api/v1/transparency").permitAll()
                        // Whether the app may offer notifications; the rest of push needs an account.
                        .requestMatchers(HttpMethod.GET, "/api/v1/push/capabilities").permitAll()
                        // Whether favourites follow the account; the favourites themselves need one.
                        .requestMatchers(HttpMethod.GET, "/api/v1/favourites/capabilities").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/listings/recommendations/capabilities").permitAll()
                        // The search bar's suggestions, typed by anyone who can search.
                        .requestMatchers(HttpMethod.GET, "/api/v1/catalogue/suggestions").permitAll()
                        // Natural-language search: describing a car is searching for one. A POST
                        // only because the description is a body, not because it changes anything.
                        .requestMatchers(HttpMethod.GET, "/api/v1/search/capabilities").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/search/interpret").permitAll()
                        // Assistant AutoX: anonymous use is allowed, with a lower limit; a bearer
                        // token, when sent, is still read, for the signed-in limit. 404 while it is off.
                        .requestMatchers(HttpMethod.GET, "/api/v1/assistant/capabilities").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/assistant/turns").permitAll()
                        // The API's own description. Public because a closed spec on a public
                        // API protects nothing: the endpoints are discoverable by using them.
                        // "/v3/api-docs/**" does not cover "/v3/api-docs.yaml" — the YAML form is
                        // a sibling path, not a child, and was a 401 until a live check caught it.
                        .requestMatchers(HttpMethod.GET,
                                "/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/**",
                                "/swagger-ui.html", "/swagger-ui/**").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authentication))
                        .authenticationEntryPoint(problemHandlers)
                        .accessDeniedHandler(problemHandlers))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(problemHandlers)
                        .accessDeniedHandler(problemHandlers));

        return http.build();
    }

    /**
     * Browser clients only. A native app is not subject to CORS, so this list is
     * about the Angular dev server and the deployed web origin, nothing else.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${AUTOX_CORS_ALLOWED_ORIGINS:http://localhost:4200}") List<String> allowedOrigins) {

        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept-Language"));
        configuration.setExposedHeaders(List.of("Location"));
        // No cookies are used, so credentialed requests are not needed.
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }
}
