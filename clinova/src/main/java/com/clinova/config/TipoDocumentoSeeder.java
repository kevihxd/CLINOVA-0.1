package com.clinova.config;

import com.clinova.entity.TipoDocumento;
import com.clinova.repository.TipoDocumentoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Normaliza e inserta los 20 tipos de documento oficiales de Kawak en la tabla tipos_documento.
 * - Corrige únicamente prefijos legacy/heredados sin sobrescribir personalizaciones futuras hechas por administradores.
 * - Respeta la fila "Documento" (ID 28) si existe.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TipoDocumentoSeeder implements CommandLineRunner {

    private final TipoDocumentoRepository tipoDocumentoRepository;

    private record TipoOficial(
            String nombreCanonico,
            String prefijoOficial,
            int ordenOficial,
            String esFormatoDefault,
            String esCaracterizacionDefault,
            Set<String> prefijosLegacy
    ) {}

    private static final List<TipoOficial> CATALOGO_KAWAK = List.of(
            new TipoOficial("FORMATO", "FO", 1, "Sí", "No", Set.of("FMTO", "FORMATO")),
            new TipoOficial("REGISTRO", "RE", 2, "No", "No", Set.of("REGISTRO", "REG", "RG")),
            new TipoOficial("AFICHE", "AF", 3, "No", "No", Set.of("AFICHE")),
            new TipoOficial("ANEXO", "ANEXO", 4, "No", "No", Set.of("ANEXO", "ANX")),
            new TipoOficial("CARACTERIZACIÓN", "CAR", 5, "No", "Sí", Set.of("CARACTERIZ", "CARACTERIZACION", "CARACTERIZACIÓN")),
            new TipoOficial("FOLLETO", "FLL", 6, "No", "No", Set.of("FOLLETO", "FL", "FOL")),
            new TipoOficial("GUÍA", "GU", 7, "No", "No", Set.of("GUIA", "GUÍA")),
            new TipoOficial("INDICADOR", "IND", 8, "No", "No", Set.of("INDICADOR")),
            new TipoOficial("INSTRUCTIVO", "INS", 9, "No", "No", Set.of("INSTRUCTIV", "INSTRUCTIVO", "IN")),
            new TipoOficial("MANUAL", "MA", 10, "No", "No", Set.of("MNL", "MANUAL")),
            new TipoOficial("PLAN", "PL", 11, "No", "No", Set.of("PLAN")),
            new TipoOficial("POLÍTICA", "PO", 12, "No", "No", Set.of("POL", "POLITICA", "POLÍTICA")),
            new TipoOficial("PROCEDIMIENTO", "PR", 13, "No", "No", Set.of("PROCEDIMIE", "PROCEDIMIENTO")),
            new TipoOficial("PROGRAMA", "PG", 14, "No", "No", Set.of("PROGRAMA")),
            new TipoOficial("PROTOCOLO", "PT", 15, "No", "No", Set.of("PROTOCOLO", "PROT")),
            new TipoOficial("REGLAMENTO", "RG", 16, "No", "No", Set.of("REGLAMENTO")),
            new TipoOficial("TEST", "TS", 17, "No", "No", Set.of("TEST")),
            new TipoOficial("ESCALA", "ES", 18, "No", "No", Set.of("ESCALA")),
            new TipoOficial("TABLA MEDICA", "TA", 19, "No", "No", Set.of("TABLA MEDI", "TABLA MEDICA", "TABLA MÉDICA")),
            new TipoOficial("CARTILLA", "CART", 20, "No", "No", Set.of("CARTILLA"))
    );

    @Override
    public void run(String... args) {
        try {
            List<TipoDocumento> existentes = tipoDocumentoRepository.findAll();
            int actualizados = 0;
            int creados = 0;

            for (TipoOficial oficial : CATALOGO_KAWAK) {
                String keyOficial = normalizar(oficial.nombreCanonico());
                TipoDocumento encontrado = existentes.stream()
                        .filter(td -> normalizar(td.getNombre()).equals(keyOficial))
                        .findFirst()
                        .orElse(null);

                if (encontrado != null) {
                    boolean changed = false;
                    String prefijoActual = encontrado.getPrefijo() == null ? "" : encontrado.getPrefijo().trim().toUpperCase(Locale.ROOT);
                    boolean esLegacy = prefijoActual.isEmpty() || oficial.prefijosLegacy().contains(prefijoActual);

                    if ("ANEXO".equals(keyOficial)) {
                        if (encontrado.getOrden() == null || encontrado.getOrden() == 99) {
                            encontrado.setOrden(oficial.ordenOficial());
                            changed = true;
                        }
                    } else if (esLegacy && !prefijoActual.equalsIgnoreCase(oficial.prefijoOficial())) {
                        boolean prefijoTomadoPorOtro = existentes.stream()
                                .anyMatch(otro -> !otro.getId().equals(encontrado.getId())
                                        && otro.getPrefijo() != null
                                        && otro.getPrefijo().trim().equalsIgnoreCase(oficial.prefijoOficial()));

                        if (!prefijoTomadoPorOtro) {
                            log.info("TipoDocumentoSeeder: actualizando '{}' prefijo '{}' -> '{}' (orden {} -> {})",
                                    encontrado.getNombre(), encontrado.getPrefijo(), oficial.prefijoOficial(),
                                    encontrado.getOrden(), oficial.ordenOficial());
                            encontrado.setPrefijo(oficial.prefijoOficial());
                            encontrado.setOrden(oficial.ordenOficial());
                            changed = true;
                        } else {
                            log.warn("TipoDocumentoSeeder: no se pudo actualizar '{}' a prefijo '{}' porque otra fila ya lo usa",
                                    encontrado.getNombre(), oficial.prefijoOficial());
                        }
                    }

                    if (changed) {
                        tipoDocumentoRepository.save(encontrado);
                        actualizados++;
                    }
                } else {
                    boolean prefijoTomado = existentes.stream()
                            .anyMatch(otro -> otro.getPrefijo() != null
                                    && otro.getPrefijo().trim().equalsIgnoreCase(oficial.prefijoOficial()));
                    if (!prefijoTomado) {
                        TipoDocumento nuevo = TipoDocumento.builder()
                                .nombre(oficial.nombreCanonico())
                                .prefijo(oficial.prefijoOficial())
                                .orden(oficial.ordenOficial())
                                .esFormato(oficial.esFormatoDefault())
                                .esCaracterizacion(oficial.esCaracterizacionDefault())
                                .build();
                        TipoDocumento guardado = tipoDocumentoRepository.save(nuevo);
                        existentes.add(guardado);
                        creados++;
                        log.info("TipoDocumentoSeeder: creado '{}' con prefijo '{}' (orden {})",
                                guardado.getNombre(), guardado.getPrefijo(), guardado.getOrden());
                    } else {
                        log.warn("TipoDocumentoSeeder: no se creó '{}' porque el prefijo '{}' ya existe",
                                oficial.nombreCanonico(), oficial.prefijoOficial());
                    }
                }
            }

            if (actualizados > 0 || creados > 0) {
                log.info("TipoDocumentoSeeder completado: {} actualizados, {} creados.", actualizados, creados);
            } else {
                log.info("TipoDocumentoSeeder: catálogo de tipos de documento ya está alineado con Kawak.");
            }
        } catch (Exception e) {
            log.error("Error ejecutando TipoDocumentoSeeder (no bloquea el arranque): {}", e.getMessage(), e);
        }
    }

    static String normalizar(String raw) {
        if (raw == null) return "";
        String nfd = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replaceAll("\\s+", " ")
                .toUpperCase(Locale.ROOT);
    }
}
