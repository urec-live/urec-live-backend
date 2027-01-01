package com.ureclive.urec_live_backend.config;

import com.ureclive.urec_live_backend.security.CustomUserDetailsService;
import com.ureclive.urec_live_backend.security.JwtAuthenticationFilter;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;

@Configuration
@EnableWebSecurity
@org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
public class SecurityConfig {

    @Autowired private CustomUserDetailsService customUserDetailsService;

    @Autowired private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
        authProvider.setUserDetailsService(customUserDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(HttpSecurity http) throws Exception {
        return http.getSharedObject(AuthenticationManagerBuilder.class)
                .authenticationProvider(authenticationProvider())
                .build();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .exceptionHandling(
                        exception ->
                                exception
                                        .authenticationEntryPoint(
                                                (request, response, authException) -> {
                                                    response.sendError(401, "Unauthorized");
                                                })
                                        .accessDeniedHandler(
                                                (request, response, accessDeniedException) -> {
                                                    response.sendError(403, "Forbidden");
                                                }))
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        auth ->
                                auth.requestMatchers(
                                                AntPathRequestMatcher.antMatcher(
                                                        HttpMethod.OPTIONS, "/**"))
                                        .permitAll()
                                        .requestMatchers(
                                                AntPathRequestMatcher.antMatcher(
                                                        "/api/auth/register"),
                                                AntPathRequestMatcher.antMatcher("/api/auth/login"),
                                                AntPathRequestMatcher.antMatcher(
                                                        "/api/auth/google"),
                                                AntPathRequestMatcher.antMatcher("/api/auth/apple"),
                                                AntPathRequestMatcher.antMatcher("/api/auth/apple/challenge"),
                                                AntPathRequestMatcher.antMatcher(
                                                        "/api/auth/refresh"),
                                                AntPathRequestMatcher.antMatcher("/api/auth/test"))
                                        .permitAll()
                                        .requestMatchers(
                                                AntPathRequestMatcher.antMatcher(HttpMethod.POST, "/api/guest/ai/session"),
                                                AntPathRequestMatcher.antMatcher(HttpMethod.GET, "/api/guest/ai/usage"),
                                                AntPathRequestMatcher.antMatcher(HttpMethod.POST, "/api/guest/ai/chat"),
                                                AntPathRequestMatcher.antMatcher(HttpMethod.POST, "/api/guest/ai/matt"),
                                                AntPathRequestMatcher.antMatcher(HttpMethod.GET, "/api/exercises"),
                                                AntPathRequestMatcher.antMatcher(HttpMethod.GET, "/api/exercises/{id:[0-9]+}"))
                                        .permitAll()
                                        // Pictures of machines: image loaders don't send the
                                        // sign-in header, and they show nothing about members
                                        .requestMatchers(
                                                AntPathRequestMatcher.antMatcher(
                                                        HttpMethod.GET,
                                                        "/api/machines/{id:[0-9]+}/photo"))
                                        .permitAll()
                                        // Exercise demos, for the same reason
                                        .requestMatchers(
                                                AntPathRequestMatcher.antMatcher(
                                                        HttpMethod.GET, "/api/exercise-demos/*/*"))
                                        .permitAll()
                                        .requestMatchers(
                                                AntPathRequestMatcher.antMatcher(
                                                        "/api/machines/**"))
                                        .authenticated()
                                        .requestMatchers(AntPathRequestMatcher.antMatcher("/ws/**"))
                                        .permitAll()
                                        .requestMatchers(AntPathRequestMatcher.antMatcher("/error"))
                                        .permitAll()
                                        .requestMatchers(
                                                AntPathRequestMatcher.antMatcher(
                                                        HttpMethod.GET, "/api/social/users/*"))
                                        .permitAll()
                                        // Chat photos (media.storage=local): the URL's signature
                                        // is the permission, like a presigned R2 URL, since image
                                        // loaders don't send the sign-in header
                                        .requestMatchers(
                                                AntPathRequestMatcher.antMatcher(
                                                        HttpMethod.GET,
                                                        "/api/messaging/media/*/raw"))
                                        .permitAll()
                                        .anyRequest()
                                        .authenticated());

        http.authenticationProvider(authenticationProvider());
        http.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
