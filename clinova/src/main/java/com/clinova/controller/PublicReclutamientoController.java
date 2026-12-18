package com.clinova.controller;

import com.clinova.service.ReclutamientoService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/public")
@RequiredArgsConstructor
public class PublicReclutamientoController {

    private final ReclutamientoService reclutamientoService;

    @GetMapping("/vacantes")
    public ResponseEntity<?> listarVacantesAbiertas() {
        return ResponseEntity.ok(reclutamientoService.listarVacantesPublicas());
    }

    @PostMapping(value = "/postulaciones", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> registrarPostulacion(
            @RequestParam("vacanteId") Long vacanteId,
            @RequestParam(value = "tipoDocumento", defaultValue = "CC") String tipoDocumento,
            @RequestParam("numeroDocumento") String numeroDocumento,
            @RequestParam("nombres") String nombres,
            @RequestParam("apellidos") String apellidos,
            @RequestParam("correo") String correo,
            @RequestParam("telefono") String telefono,
            @RequestParam(value = "ciudad", required = false) String ciudad,
            @RequestParam(value = "profesionPerfil", required = false) String profesionPerfil,
            @RequestParam(value = "urlLinkedin", required = false) String urlLinkedin,
            @RequestParam("autorizacionDatos") Boolean autorizacionDatos,
            @RequestParam(value = "website", required = false) String honeypot,
            @RequestPart("archivo") MultipartFile archivo,
            HttpServletRequest request
    ) {
        try {
            String ip = extraerIpCliente(request);
            Map<String, Object> result = reclutamientoService.registrarPostulacionPublica(
                    vacanteId, tipoDocumento, numeroDocumento, nombres, apellidos,
                    correo, telefono, ciudad, profesionPerfil, urlLinkedin,
                    autorizacionDatos, honeypot, archivo, ip
            );
            return ResponseEntity.status(201).body(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(429).body(Map.of("status", "ERROR", "message", e.getMessage()));
        } catch (Exception e) {
            log.error("Error procesando postulación pública: {}", e.getMessage(), e);
            return ResponseEntity.status(500).body(Map.of("status", "ERROR", "message", "No fue posible procesar tu postulación. Intenta nuevamente."));
        }
    }

    private String extraerIpCliente(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }
}
