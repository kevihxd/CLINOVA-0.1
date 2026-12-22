package com.clinova.service;

import com.clinova.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Caché liviano en memoria para UserDetails (TTL 45s) con invalidación explícita.
 * Evita ejecutar un JOIN de 5 tablas en MySQL en cada petición HTTP autenticada con JWT.
 */
@Service
@RequiredArgsConstructor
public class CachedUserDetailsService implements UserDetailsService {

    private static final long TTL_MS = 45_000L;
    private static final int MAX_ENTRIES = 1000;

    private record CachedEntry(UserDetails userDetails, long expiresAt) {}

    private final UsuarioRepository usuarioRepository;
    private final Map<String, CachedEntry> cache = new ConcurrentHashMap<>();

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        if (username == null || username.isBlank()) {
            throw new UsernameNotFoundException("Usuario vacío");
        }

        String key = username.trim().toLowerCase();
        long now = System.currentTimeMillis();
        CachedEntry cached = cache.get(key);
        if (cached != null && cached.expiresAt() > now) {
            return cached.userDetails();
        }

        UserDetails loaded = usuarioRepository.findByUsernameWithPermisos(username)
                .orElseThrow(() -> new UsernameNotFoundException("Usuario no encontrado en la base de datos"));

        if (cache.size() >= MAX_ENTRIES) {
            cache.clear();
        }
        cache.put(key, new CachedEntry(loaded, now + TTL_MS));
        return loaded;
    }

    public void evictUser(String username) {
        if (username != null && !username.isBlank()) {
            cache.remove(username.trim().toLowerCase());
        }
    }

    public void evictAll() {
        cache.clear();
    }
}
