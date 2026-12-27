package com.web2.config;

import com.web2.security.RateLimitFilter;
import dao.UsuarioRepositorio;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import com.web2.security.JwtAuthenticationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SecurityConfig {

        @Bean
        RateLimitFilter rateLimitFilter(
                        @Value("${app.rate-limit.auth.max-requests:20}") int maxRequests,
                        @Value("${app.rate-limit.auth.window-seconds:60}") long windowSeconds) {
                return new RateLimitFilter(maxRequests, windowSeconds);
        }

        @Bean
        SecurityFilterChain securityFilterChain(
                        HttpSecurity http,
                        JwtAuthenticationFilter jwtAuthenticationFilter,
                        RateLimitFilter rateLimitFilter)
                        throws Exception {
                http
                                .csrf(csrf -> csrf.disable())

                                // Bloqueia scripts injetados (XSS). 'unsafe-inline' só em estilos:
                                // o Mermaid gera <style> dentro do SVG.
                                .headers(headers -> headers
                                                .contentSecurityPolicy(csp -> csp.policyDirectives(
                                                                "default-src 'self'; script-src 'self'; "
                                                                                + "style-src 'self' 'unsafe-inline'; img-src 'self' data:; "
                                                                                + "object-src 'none'; base-uri 'self'; frame-ancestors 'none'")))

                                .sessionManagement(session -> session
                                                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                                .authorizeHttpRequests(authorize -> authorize

                                                // Rotas públicas
                                                .requestMatchers(HttpMethod.GET,
                                                                "/",
                                                                "/index.html",
                                                                "/assets/**",
                                                                "/favicon.svg")
                                                .permitAll()
                                                // Página de erro do Spring: sem isso, qualquer erro 500
                                                // vira um 403 vazio ("Sem permissão") para o usuário.
                                                .requestMatchers("/error")
                                                .permitAll()
                                                .requestMatchers(
                                                                "/api/auth/**",
                                                                "/docs",
                                                                "/docs/**",
                                                                "/swagger-ui/**",
                                                                "/actuator/health")
                                                .permitAll()
                                                .requestMatchers(HttpMethod.GET,
                                                                "/actuator/prometheus")
                                                .permitAll()
                                                // Webhook público do GitHub: autenticado pela
                                                // assinatura HMAC (X-Hub-Signature-256)
                                                .requestMatchers(HttpMethod.POST, "/api/webhooks/github")
                                                .permitAll()

                                                // Rotas protegidas
                                                .requestMatchers("/api/admin/**")
                                                .hasRole("ADMIN")
                                                .requestMatchers("/api/projetos/**")
                                                .hasAnyRole("USER", "ADMIN")

                                                // Qualquer outra rota exige autenticação
                                                .anyRequest()
                                                .authenticated())
                                .addFilterBefore(
                                                rateLimitFilter,
                                                UsernamePasswordAuthenticationFilter.class)
                                .addFilterBefore(
                                                jwtAuthenticationFilter,
                                                UsernamePasswordAuthenticationFilter.class);

                return http.build();
        }

        @Bean
        public AuthenticationManager authenticationManager(
                        AuthenticationConfiguration authenticationConfiguration)
                        throws Exception {

                return authenticationConfiguration.getAuthenticationManager();
        }

        @Bean
        public UserDetailsService userDetailsService(
                        UsuarioRepositorio usuarioRepositorio) {

                return username -> usuarioRepositorio
                                .findByEmail(username)
                                .orElseThrow(() -> new UsernameNotFoundException("Usuário não encontrado"));
        }
}
