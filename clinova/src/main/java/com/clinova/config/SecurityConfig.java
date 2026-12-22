package com.clinova.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final FiltroAutenticacionJwt jwtAuthFilter;
    private final AuthenticationProvider authenticationProvider;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .headers(headers -> headers.frameOptions(frame -> frame.disable()))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        // Solo login público; registro restringido estrictamente a ADMIN
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers("/api/v1/auth/registro").hasRole("ADMIN")
                        // Bloqueo absoluto de hojas de vida privadas de reclutamiento por ruta estática
                        .requestMatchers(
                                "/uploads/.reclutamiento_privado/**",
                                "/api/uploads/.reclutamiento_privado/**",
                                "/api/v1/uploads/.reclutamiento_privado/**"
                        ).denyAll()
                        // Portal público de vacantes y postulación
                        .requestMatchers(HttpMethod.GET, "/api/v1/public/vacantes").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/public/postulaciones").permitAll()
                        // Recursos multimedia embebidos (validación de traversal y bloqueo privado en UploadMediaController)
                        .requestMatchers("/uploads/**", "/api/uploads/**", "/api/v1/uploads/**").permitAll()
                        // Endpoints administrativos, de depuración, auditoría y borrado masivo: SOLO ADMIN
                        .requestMatchers(
                                "/api/v1/documentos/bulk-delete",
                                "/api/v1/documentos/debug-files",
                                "/api/v1/documentos/debug-doc/**",
                                "/api/v1/documentos/auditoria-integral",
                                "/api/v1/auditoria/**",
                                "/api/v1/migracion/**",
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html"
                        ).hasRole("ADMIN")
                        // Descarga de documentos e historial: requiere JWT (header Bearer o ?token=...)
                        .requestMatchers("/api/v1/documentos/descargar/**", "/api/v1/documentos/*/historial").authenticated()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated()
                )
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                )
                .authenticationProvider(authenticationProvider)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        
        String envOrigins = System.getenv("CORS_ALLOWED_ORIGINS");
        if (envOrigins != null && !envOrigins.trim().isEmpty()) {
            configuration.setAllowedOriginPatterns(Arrays.asList(envOrigins.split(",")));
        } else {
            configuration.setAllowedOriginPatterns(Arrays.asList(
                "https://clinovahouse.clinicalhouse.co",
                "http://clinovahouse.clinicalhouse.co",
                "https://clinova.clinicalhouse.co",
                "http://clinova.clinicalhouse.co",
                "https://*.clinicalhouse.co",
                "https://apiclinovavps.clinicalhouse.co",
                "http://localhost:*",
                "http://127.0.0.1:*"
            ));
        }

        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("*"));
        configuration.setExposedHeaders(Arrays.asList("Content-Disposition", "Content-Type"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}