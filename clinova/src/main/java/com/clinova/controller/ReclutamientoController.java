package com.clinova.controller;

import com.clinova.entity.PlantillaCorreo;
import com.clinova.entity.Postulacion;
import com.clinova.entity.Role;
import com.clinova.entity.Usuario;
import com.clinova.service.ReclutamientoService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.file.Path;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/reclutamiento")
@RequiredArgsConstructor
public class ReclutamientoController {

    // De momento restringido estrictamente a Super Admin (ADMIN) por solicitud del cliente.
    private static final boolean ONLY_SUPER_ADMIN = true;

    private final ReclutamientoService reclutamientoService;

    private boolean tieneAcceso(Usuario u) {
        if (u == null) return false;
        if (ONLY_SUPER_ADMIN) {
            return u.getRol() == Role.ADMIN;
        }
        return u.getRol() == Role.ADMIN || u.getRol() == Role.HR_MANAGER;
    }

    private ResponseEntity<?> forbidden() {
        return ResponseEntity.status(403).body(Map.of("status", "ERROR", "message", "Acceso restringido a Super Administrador."));
    }

    @GetMapping("/vacantes")
    public ResponseEntity<?> listarVacantes(@AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        return ResponseEntity.ok(reclutamientoService.listarTodasLasVacantes());
    }

    @PostMapping("/vacantes")
    public ResponseEntity<?> crearVacante(@RequestBody Map<String, Object> payload, @AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        try {
            return ResponseEntity.ok(reclutamientoService.crearVacante(payload, usuario));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (Exception e) {
            log.error("Error creando vacante: {}", e.getMessage(), e);
            return ResponseEntity.status(500).body(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    @PutMapping("/vacantes/{id}")
    public ResponseEntity<?> actualizarVacante(@PathVariable Long id, @RequestBody Map<String, Object> payload, @AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        try {
            return ResponseEntity.ok(reclutamientoService.actualizarVacante(id, payload, usuario));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (Exception e) {
            log.error("Error actualizando vacante {}: {}", id, e.getMessage(), e);
            return ResponseEntity.status(500).body(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    @PostMapping("/vacantes/{id}/cerrar")
    public ResponseEntity<?> cerrarVacante(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        try {
            return ResponseEntity.ok(reclutamientoService.cerrarVacanteYEnviarAlBanco(id, usuario));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    @GetMapping("/vacantes/{id}/postulantes")
    public ResponseEntity<?> listarPostulantes(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        return ResponseEntity.ok(reclutamientoService.listarPostulantesPorVacante(id));
    }

    @PatchMapping("/postulantes/{id}/estado")
    public ResponseEntity<?> actualizarEstadoPostulante(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        try {
            return ResponseEntity.ok(reclutamientoService.actualizarEstadoPostulante(id, body, usuario));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (Exception e) {
            log.error("Error actualizando estado postulante {}: {}", id, e.getMessage(), e);
            return ResponseEntity.status(500).body(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    @PostMapping("/postulantes/{id}/reenviar-citacion")
    public ResponseEntity<?> reenviarCitacion(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        try {
            return ResponseEntity.ok(reclutamientoService.reenviarCitacionEntrevista(id, body, usuario));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    @GetMapping("/plantilla-entrevista")
    public ResponseEntity<?> obtenerPlantillaEntrevista(@AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        PlantillaCorreo plantilla = reclutamientoService.obtenerPlantillaEntrevista();
        if (plantilla == null) {
            return ResponseEntity.ok(Map.of("nombre", ReclutamientoService.NOMBRE_PLANTILLA_ENTREVISTA, "asunto", "", "cuerpo", ""));
        }
        return ResponseEntity.ok(plantilla);
    }

    @GetMapping("/postulantes/{id}/hoja-vida")
    public ResponseEntity<?> descargarHojaVida(
            @PathVariable Long id,
            @RequestParam(value = "download", defaultValue = "false") boolean download,
            @AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        try {
            Postulacion p = reclutamientoService.obtenerPostulacionParaArchivo(id);
            Path archivo = reclutamientoService.obtenerRutaPdfAutenticada(id, usuario);
            Resource resource = new UrlResource(archivo.toUri());
            String disposition = (download ? "attachment" : "inline") + "; filename=\"" + p.getNombreArchivoHv().replace("\"", "") + "\"";
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                    .header("X-Content-Type-Options", "nosniff")
                    .body(resource);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(404).body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (Exception e) {
            log.error("Error sirviendo HV de postulante {}: {}", id, e.getMessage());
            return ResponseEntity.status(500).body(Map.of("status", "ERROR", "message", "No se pudo leer el archivo PDF."));
        }
    }

    // ==================== BANCO DE HOJAS DE VIDA ====================

    @GetMapping("/banco")
    public ResponseEntity<?> obtenerBanco(@AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        return ResponseEntity.ok(reclutamientoService.obtenerBancoPorCarpetas());
    }

    @GetMapping("/banco/vacante/{vacanteId}/zip")
    public void descargarZipVacante(
            @PathVariable Long vacanteId,
            @AuthenticationPrincipal Usuario usuario,
            HttpServletResponse response) {
        if (!tieneAcceso(usuario)) {
            response.setStatus(403);
            return;
        }
        try {
            response.setContentType("application/zip");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"banco_hv_vacante_" + vacanteId + ".zip\"");
            response.setHeader("X-Content-Type-Options", "nosniff");
            reclutamientoService.generarZipCarpetaBanco(vacanteId, response.getOutputStream(), usuario);
            response.flushBuffer();
        } catch (IllegalArgumentException e) {
            response.setStatus(404);
        } catch (Exception e) {
            log.error("Error generando ZIP para vacante {}: {}", vacanteId, e.getMessage());
            response.setStatus(500);
        }
    }

    @PostMapping("/banco/postulantes/{id}/reasignar")
    public ResponseEntity<?> reasignarDesdeBanco(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        try {
            Long nuevaVacanteId = Long.valueOf(String.valueOf(body.get("vacanteId")));
            return ResponseEntity.ok(reclutamientoService.reasignarDesdeBancoAVacante(id, nuevaVacanteId, usuario));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    @DeleteMapping("/banco/postulantes/{id}")
    public ResponseEntity<?> eliminarDelBanco(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!tieneAcceso(usuario)) return forbidden();
        try {
            reclutamientoService.eliminarDelBanco(id, usuario);
            return ResponseEntity.ok(Map.of("status", "OK", "message", "Hoja de vida eliminada definitivamente del banco."));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(404).body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }
}
