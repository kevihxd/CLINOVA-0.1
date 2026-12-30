package com.clinova.controller;

import com.clinova.dto.*;
import com.clinova.service.InformesService;
import com.clinova.service.TalentoHumanoPthService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/informes")
@RequiredArgsConstructor
public class InformesController {

    private final InformesService informesService;
    private final TalentoHumanoPthService talentoHumanoPthService;

    @GetMapping("/talento-humano")
    public ResponseEntity<List<ReporteTalentoHumanoDTO>> obtenerReporteTalentoHumano() {
        return ResponseEntity.ok(informesService.generarReporteTalentoHumano());
    }

    @GetMapping("/talento-humano/estado-integracion")
    public ResponseEntity<Map<String, Object>> estadoIntegracionPth() {
        return ResponseEntity.ok(talentoHumanoPthService.obtenerEstadoIntegracion());
    }

    @GetMapping("/talento-humano/export-pth-fo-08")
    public ResponseEntity<byte[]> exportarPthFo08(
            @RequestParam(name = "alcance", defaultValue = "ACTIVOS") String alcance) {
        try {
            byte[] xlsx = talentoHumanoPthService.exportarPthFo08(alcance);
            String suffix = "SOLO_EXCEL".equalsIgnoreCase(alcance) ? "_PTH" : "";
            String filename = "Listado_Talento_Humano_PTH-FO-08" + suffix + "_" + LocalDate.now() + ".xlsx";
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(xlsx);
        } catch (Exception e) {
            log.error("Error exportando PTH-FO-08: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError().build();
        }
    }

    @PostMapping(value = "/talento-humano/importar-pth-fo-08", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> importarPthFo08(
            @RequestParam("file") MultipartFile file,
            @RequestParam(name = "dryRun", defaultValue = "true") boolean dryRun) {
        try {
            return ResponseEntity.ok(talentoHumanoPthService.importarDesdeExcel(file, dryRun));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            log.error("Error importando PTH-FO-08 (dryRun={}): {}", dryRun, e.getMessage(), e);
            return ResponseEntity.internalServerError().body(Map.of("message", "Error procesando el archivo Excel: " + e.getMessage()));
        }
    }

    @GetMapping("/vacunacion")
    public ResponseEntity<List<ReporteVacunacionDTO>> obtenerReporteVacunacion() {
        return ResponseEntity.ok(informesService.generarReporteVacunacion());
    }

    @GetMapping("/incapacidades")
    public ResponseEntity<List<ReporteIncapacidadDTO>> obtenerReporteIncapacidades() {
        return ResponseEntity.ok(informesService.generarReporteIncapacidades());
    }

    @GetMapping("/cursos")
    public ResponseEntity<List<ReporteCursoDTO>> obtenerReporteCursos() {
        return ResponseEntity.ok(informesService.generarReporteCursos());
    }

    @GetMapping("/documentos")
    public ResponseEntity<List<ReporteDocumentoDTO>> obtenerReporteDocumentos() {
        return ResponseEntity.ok(informesService.generarReporteDocumentos());
    }
}