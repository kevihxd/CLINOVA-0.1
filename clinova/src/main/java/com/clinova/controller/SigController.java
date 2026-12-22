package com.clinova.controller;

import com.clinova.entity.*;
import com.clinova.service.SigExportService;
import com.clinova.service.SigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/sig")
@RequiredArgsConstructor
public class SigController {

    private final SigService sigService;
    private final SigExportService exportService;

    private static final MediaType XLSX_MEDIA_TYPE =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final MediaType DOCX_MEDIA_TYPE =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    private boolean canAccess(Usuario u, String modulePrefix, String action) {
        if (u == null) return false;
        if (u.getRol() == Role.ADMIN || u.getRol() == Role.HR_MANAGER) return true;
        String exact = modulePrefix + "_" + action;
        String legacy = "MEJORA_CONTINUA_" + action;
        return u.getAuthorities().stream().anyMatch(a -> {
            String auth = a.getAuthority();
            return "ROLE_ADMIN".equals(auth) || "ROLE_HR_MANAGER".equals(auth)
                    || exact.equals(auth) || legacy.equals(auth);
        });
    }

    private String userLabel(Usuario u) {
        return u != null ? u.getUsername() : "Sistema";
    }

    // =========================================================================
    // 1. TRATAMIENTO DE ACCIONES (PGC-FO-04)
    // =========================================================================

    @GetMapping("/tratamiento-acciones")
    public ResponseEntity<?> listarAcciones(
            @RequestParam(required = false) Integer anio,
            @RequestParam(required = false) String proceso,
            @RequestParam(required = false) String tipoAccion,
            @RequestParam(required = false) String eficaz,
            @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_TRATAMIENTO_ACCIONES", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para ver Tratamiento de Acciones"));
        }
        return ResponseEntity.ok(sigService.listarAcciones(anio, proceso, tipoAccion, eficaz));
    }

    @PostMapping("/tratamiento-acciones")
    public ResponseEntity<?> crearAccion(@RequestBody SigTratamientoAccion payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_TRATAMIENTO_ACCIONES", "CREAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para crear acciones"));
        }
        return ResponseEntity.ok(sigService.guardarAccion(null, payload, userLabel(usuario)));
    }

    @PutMapping("/tratamiento-acciones/{id}")
    public ResponseEntity<?> actualizarAccion(@PathVariable Long id, @RequestBody SigTratamientoAccion payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_TRATAMIENTO_ACCIONES", "MODIFICAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para modificar acciones"));
        }
        return ResponseEntity.ok(sigService.guardarAccion(id, payload, userLabel(usuario)));
    }

    @DeleteMapping("/tratamiento-acciones/{id}")
    public ResponseEntity<?> eliminarAccion(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_TRATAMIENTO_ACCIONES", "ELIMINAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para eliminar acciones"));
        }
        sigService.eliminarAccion(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/tratamiento-acciones/export")
    public ResponseEntity<?> exportarAcciones(
            @RequestParam(required = false) Integer anio,
            @RequestParam(required = false) String proceso,
            @RequestParam(required = false) String tipoAccion,
            @RequestParam(required = false) String eficaz,
            @AuthenticationPrincipal Usuario usuario) throws Exception {
        if (!canAccess(usuario, "SIG_TRATAMIENTO_ACCIONES", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        List<SigTratamientoAccion> rows = sigService.listarAcciones(anio, proceso, tipoAccion, eficaz);
        byte[] bytes = exportService.exportarTratamientoAcciones(rows);
        String fname = "PGC-FO-04_Tratamiento_Acciones_" + (anio != null ? anio : LocalDate.now().getYear()) + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX_MEDIA_TYPE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fname + "\"")
                .body(bytes);
    }

    // =========================================================================
    // 2. RIESGO ADMINISTRATIVO (PGC-FO-11)
    // =========================================================================

    @GetMapping("/riesgo-administrativo")
    public ResponseEntity<?> listarRiesgosAdmin(
            @RequestParam(required = false) Integer anio,
            @RequestParam(required = false) String proceso,
            @RequestParam(required = false) String nivelResidual,
            @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_RIESGO_ADMINISTRATIVO", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para ver Riesgo Administrativo"));
        }
        return ResponseEntity.ok(sigService.listarRiesgosAdmin(anio, proceso, nivelResidual));
    }

    @PostMapping("/riesgo-administrativo")
    public ResponseEntity<?> crearRiesgoAdmin(@RequestBody SigRiesgoAdministrativo payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_RIESGO_ADMINISTRATIVO", "CREAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para crear riesgos administrativos"));
        }
        return ResponseEntity.ok(sigService.guardarRiesgoAdmin(null, payload, userLabel(usuario)));
    }

    @PutMapping("/riesgo-administrativo/{id}")
    public ResponseEntity<?> actualizarRiesgoAdmin(@PathVariable Long id, @RequestBody SigRiesgoAdministrativo payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_RIESGO_ADMINISTRATIVO", "MODIFICAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para modificar riesgos administrativos"));
        }
        return ResponseEntity.ok(sigService.guardarRiesgoAdmin(id, payload, userLabel(usuario)));
    }

    @DeleteMapping("/riesgo-administrativo/{id}")
    public ResponseEntity<?> eliminarRiesgoAdmin(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_RIESGO_ADMINISTRATIVO", "ELIMINAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para eliminar riesgos administrativos"));
        }
        sigService.eliminarRiesgoAdmin(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/riesgo-administrativo/export")
    public ResponseEntity<?> exportarRiesgosAdmin(
            @RequestParam(required = false) Integer anio,
            @RequestParam(required = false) String proceso,
            @RequestParam(required = false) String nivelResidual,
            @AuthenticationPrincipal Usuario usuario) throws Exception {
        if (!canAccess(usuario, "SIG_RIESGO_ADMINISTRATIVO", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        List<SigRiesgoAdministrativo> rows = sigService.listarRiesgosAdmin(anio, proceso, nivelResidual);
        byte[] bytes = exportService.exportarRiesgoAdministrativo(rows);
        String fname = "PGC-FO-11_Matriz_Riesgo_Administrativo_" + (anio != null ? anio : LocalDate.now().getYear()) + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX_MEDIA_TYPE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fname + "\"")
                .body(bytes);
    }

    // =========================================================================
    // 3. RIESGO ASISTENCIAL AMFE (PGSP-FO-55)
    // =========================================================================

    @GetMapping("/riesgo-amfe")
    public ResponseEntity<?> listarAmfe(
            @RequestParam(required = false) Integer anio,
            @RequestParam(required = false) String proceso,
            @RequestParam(required = false) String prioridad,
            @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_RIESGO_AMFE", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para ver Riesgo AMFE"));
        }
        return ResponseEntity.ok(sigService.listarAmfe(anio, proceso, prioridad));
    }

    @PostMapping("/riesgo-amfe")
    public ResponseEntity<?> crearAmfe(@RequestBody SigRiesgoAmfe payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_RIESGO_AMFE", "CREAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para crear registros AMFE"));
        }
        return ResponseEntity.ok(sigService.guardarAmfe(null, payload, userLabel(usuario)));
    }

    @PutMapping("/riesgo-amfe/{id}")
    public ResponseEntity<?> actualizarAmfe(@PathVariable Long id, @RequestBody SigRiesgoAmfe payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_RIESGO_AMFE", "MODIFICAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para modificar registros AMFE"));
        }
        return ResponseEntity.ok(sigService.guardarAmfe(id, payload, userLabel(usuario)));
    }

    @DeleteMapping("/riesgo-amfe/{id}")
    public ResponseEntity<?> eliminarAmfe(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_RIESGO_AMFE", "ELIMINAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para eliminar registros AMFE"));
        }
        sigService.eliminarAmfe(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/riesgo-amfe/export")
    public ResponseEntity<?> exportarAmfe(
            @RequestParam(required = false) Integer anio,
            @RequestParam(required = false) String proceso,
            @RequestParam(required = false) String prioridad,
            @AuthenticationPrincipal Usuario usuario) throws Exception {
        if (!canAccess(usuario, "SIG_RIESGO_AMFE", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        List<SigRiesgoAmfe> rows = sigService.listarAmfe(anio, proceso, prioridad);
        byte[] bytes = exportService.exportarRiesgoAmfe(rows);
        String fname = "PGSP-FO-55_Matriz_Riesgo_AMFE_" + (anio != null ? anio : LocalDate.now().getYear()) + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX_MEDIA_TYPE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fname + "\"")
                .body(bytes);
    }

    // =========================================================================
    // 4. INDICADORES (PXXX-IND-01)
    // =========================================================================

    @GetMapping("/indicadores")
    public ResponseEntity<?> listarIndicadores(
            @RequestParam(required = false) Integer anio,
            @RequestParam(required = false) String proceso,
            @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_INDICADORES", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para ver Indicadores"));
        }
        return ResponseEntity.ok(sigService.listarIndicadores(anio, proceso));
    }

    @GetMapping("/indicadores/{id}")
    public ResponseEntity<?> obtenerIndicador(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_INDICADORES", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(sigService.obtenerIndicador(id));
    }

    @PostMapping("/indicadores")
    public ResponseEntity<?> crearIndicador(@RequestBody SigIndicador payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_INDICADORES", "CREAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para crear indicadores"));
        }
        return ResponseEntity.ok(sigService.guardarIndicador(null, payload, userLabel(usuario)));
    }

    @PutMapping("/indicadores/{id}")
    public ResponseEntity<?> actualizarIndicador(@PathVariable Long id, @RequestBody SigIndicador payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_INDICADORES", "MODIFICAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para modificar indicadores"));
        }
        return ResponseEntity.ok(sigService.guardarIndicador(id, payload, userLabel(usuario)));
    }

    @DeleteMapping("/indicadores/{id}")
    public ResponseEntity<?> eliminarIndicador(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_INDICADORES", "ELIMINAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para eliminar indicadores"));
        }
        sigService.eliminarIndicador(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/indicadores/{id}/export")
    public ResponseEntity<?> exportarIndicador(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) throws Exception {
        if (!canAccess(usuario, "SIG_INDICADORES", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        SigIndicador ind = sigService.obtenerIndicador(id);
        byte[] bytes = exportService.exportarFichaIndicador(ind);
        String safeCode = (ind.getCodigo() != null ? ind.getCodigo() : "PXXX-IND-01").replaceAll("[^a-zA-Z0-9._-]", "_");
        String fname = safeCode + "_Ficha_Indicador_" + (ind.getAnio() != null ? ind.getAnio() : LocalDate.now().getYear()) + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX_MEDIA_TYPE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fname + "\"")
                .body(bytes);
    }

    // =========================================================================
    // 5. GESTIÓN DEL CAMBIO (PGC-FO-14)
    // =========================================================================

    @GetMapping("/gestion-cambio")
    public ResponseEntity<?> listarCambios(
            @RequestParam(required = false) String proceso,
            @RequestParam(required = false) String estado,
            @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_GESTION_CAMBIO", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para ver Gestión del Cambio"));
        }
        return ResponseEntity.ok(sigService.listarCambios(proceso, estado));
    }

    @GetMapping("/gestion-cambio/{id}")
    public ResponseEntity<?> obtenerCambio(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_GESTION_CAMBIO", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(sigService.obtenerCambio(id));
    }

    @PostMapping("/gestion-cambio")
    public ResponseEntity<?> crearCambio(@RequestBody SigGestionCambio payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_GESTION_CAMBIO", "CREAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para crear gestiones del cambio"));
        }
        return ResponseEntity.ok(sigService.guardarCambio(null, payload, userLabel(usuario)));
    }

    @PutMapping("/gestion-cambio/{id}")
    public ResponseEntity<?> actualizarCambio(@PathVariable Long id, @RequestBody SigGestionCambio payload, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_GESTION_CAMBIO", "MODIFICAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para modificar gestiones del cambio"));
        }
        return ResponseEntity.ok(sigService.guardarCambio(id, payload, userLabel(usuario)));
    }

    @DeleteMapping("/gestion-cambio/{id}")
    public ResponseEntity<?> eliminarCambio(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        if (!canAccess(usuario, "SIG_GESTION_CAMBIO", "ELIMINAR")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Sin permiso para eliminar gestiones del cambio"));
        }
        sigService.eliminarCambio(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/gestion-cambio/{id}/export")
    public ResponseEntity<?> exportarCambio(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) throws Exception {
        if (!canAccess(usuario, "SIG_GESTION_CAMBIO", "VER")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        SigGestionCambio cambio = sigService.obtenerCambio(id);
        byte[] bytes = exportService.exportarGestionCambio(cambio);
        String fname = "PGC-FO-14_Gestion_Cambio_" + cambio.getId() + ".docx";
        return ResponseEntity.ok()
                .contentType(DOCX_MEDIA_TYPE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fname + "\"")
                .body(bytes);
    }
}
