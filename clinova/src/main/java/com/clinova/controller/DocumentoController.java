package com.clinova.controller;

import com.clinova.dto.DocumentoHistorialDTO;
import com.clinova.dto.StructureResponses;
import com.clinova.entity.Documento;
import com.clinova.entity.TipoDocumento;
import com.clinova.entity.Usuario;
import com.clinova.repository.DocumentoRepository;
import com.clinova.repository.TipoDocumentoRepository;
import com.clinova.service.DocumentoHistorialService;
import com.clinova.service.FileLocatorService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping({"/api/v1/documentos", "/api/documentos"})
@RequiredArgsConstructor
public class DocumentoController {

    private final DocumentoRepository repository;
    private final TipoDocumentoRepository tipoDocumentoRepository;
    private final DocumentoHistorialService historialService;
    private final FileLocatorService fileLocator;
    private final com.clinova.service.DocumentoPermissionEvaluator permissionEvaluator;

    @PersistenceContext
    private EntityManager entityManager;

    @Value("${uploads.root-path:uploads}")
    private String uploadsRootPath;

    private Path root;

    @PostConstruct
    public void init() {
        root = Paths.get(uploadsRootPath).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (Exception e) {
            log.warn("No se pudo crear la carpeta de uploads en: {}", root);
        }
        log.info("DocumentoController usando uploads en: {}", root);
    }

    @GetMapping
    public ResponseEntity<StructureResponses<List<com.clinova.dto.DocumentoListDTO>>> obtenerTodos(
            @AuthenticationPrincipal Usuario usuario) {
        try {
            List<com.clinova.dto.DocumentoListDTO> lista = repository.findAllLightweight();
            if (usuario != null && !permissionEvaluator.isAdmin(usuario)) {
                java.util.Set<String> userDescriptors = permissionEvaluator.getUserDescriptors(usuario);
                lista = lista.stream()
                        .filter(d -> permissionEvaluator.hasPermissionWithDescriptors(d.visualizacion(), userDescriptors, false))
                        .toList();
            }
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "Listado obtenido", lista));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @GetMapping("/obsoletos")
    public ResponseEntity<StructureResponses<List<com.clinova.dto.DocumentoListDTO>>> obtenerObsoletos(
            @AuthenticationPrincipal Usuario usuario) {
        try {
            List<com.clinova.dto.DocumentoListDTO> lista = repository.findAllObsoletosLightweight();
            if (usuario != null && !permissionEvaluator.isAdmin(usuario)) {
                java.util.Set<String> userDescriptors = permissionEvaluator.getUserDescriptors(usuario);
                lista = lista.stream()
                        .filter(d -> permissionEvaluator.hasPermissionWithDescriptors(d.visualizacion(), userDescriptors, false))
                        .toList();
            }
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "Obsoletos obtenidos", lista));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @GetMapping("/codigo-preview")
    public ResponseEntity<Map<String, String>> previewCodigo(@RequestParam String proceso, @RequestParam String tipo) {
        return ResponseEntity.ok(Map.of("codigo", generarCodigo(proceso, tipo)));
    }

    public Documento findDocumentoByIdOrKawakId(Long id) {
        if (id == null) return null;
        return repository.findById(id)
                .or(() -> repository.findByKawakId(id))
                .orElse(null);
    }

    @GetMapping("/{id}")
    public ResponseEntity<StructureResponses<Documento>> obtenerPorId(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        try {
            Documento doc = findDocumentoByIdOrKawakId(id);
            if (doc == null) {
                return ResponseEntity.status(404).body(new StructureResponses<>("ERROR", "Documento no encontrado con ID o Kawak ID: " + id, null));
            }
            if (usuario != null && !permissionEvaluator.isAdmin(usuario) && !permissionEvaluator.canView(doc.getVisualizacion(), usuario)) {
                return ResponseEntity.status(403).body(new StructureResponses<>("FORBIDDEN", "No tiene permisos para visualizar este documento", null));
            }
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "OK", doc));
        } catch (Exception e) {
            log.error("Error al obtener documento ID {}: {}", id, e.getMessage(), e);
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<?> eliminarPorId(
            @PathVariable Long id,
            @RequestParam(value = "motivo", required = false, defaultValue = "Documento retirado por el usuario desde Listado Único") String motivo,
            @RequestParam(value = "forcePurge", defaultValue = "false") boolean forcePurge,
            @AuthenticationPrincipal Usuario usuario) {
        try {
            Documento doc = findDocumentoByIdOrKawakId(id);
            if (doc == null) {
                return ResponseEntity.status(404)
                        .body(Map.of("success", false, "message", "Documento no encontrado con ID: " + id));
            }

            if (forcePurge) {
                // 1. Limpiar historial asociado en documentos_historial
                try {
                    entityManager.createQuery("DELETE FROM DocumentoHistorial h WHERE h.documentoId = :id")
                            .setParameter("id", doc.getId())
                            .executeUpdate();
                } catch (Exception eHist) {
                    log.warn("No se pudo limpiar el historial del documento {}: {}", id, eHist.getMessage());
                }

                // 2. Eliminar físicamente el documento
                repository.delete(doc);

                log.info("Superadmin purgó permanentemente documento: ID={}, Código={}, Nombre={}, Usuario={}",
                        id, doc.getCodigo(), doc.getNombre(), usuario != null ? usuario.getUsername() : "ADMIN");

                return ResponseEntity.ok(Map.of(
                        "success", true,
                        "message", "Documento eliminado permanentemente",
                        "id", doc.getId(),
                        "codigo", doc.getCodigo() != null ? doc.getCodigo() : "",
                        "nombre", doc.getNombre() != null ? doc.getNombre() : ""
                ));
            }

            // Regla ISO 9001 / SGC / Kawak: El documento no se destruye, pasa a OBSOLETO con trazabilidad
            doc.setEstado("OBSOLETO");
            if (motivo != null && !motivo.isBlank()) {
                doc.setDescripcion(motivo);
            }
            Documento guardado = repository.save(doc);

            historialService.registrarHistorial(doc.getId(), "OBSOLETO", "Documento retirado / pasado a OBSOLETO: " + motivo, usuario, doc.getVersion());

            log.info("Documento retirado y marcado como OBSOLETO: ID={}, Código={}, Motivo={}, Usuario={}",
                    doc.getId(), doc.getCodigo(), motivo, usuario != null ? usuario.getUsername() : "ADMIN");

            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "Documento retirado correctamente y trasladado a Documentos Obsoletos",
                    "id", doc.getId(),
                    "codigo", doc.getCodigo() != null ? doc.getCodigo() : "",
                    "nombre", doc.getNombre() != null ? doc.getNombre() : "",
                    "documento", guardado
            ));
        } catch (Exception e) {
            log.error("Error al procesar retiro de documento ID {}: {}", id, e.getMessage(), e);
            return ResponseEntity.status(500)
                    .body(Map.of("success", false, "message", "Error al eliminar: " + e.getMessage()));
        }
    }

    @PostMapping("/bulk-delete")
    @Transactional
    public ResponseEntity<?> eliminarLotePorIds(
            @RequestBody List<Long> ids,
            @RequestParam(value = "motivo", required = false, defaultValue = "Retiro en lote desde Listado Único") String motivo,
            @RequestParam(value = "forcePurge", defaultValue = "false") boolean forcePurge,
            @AuthenticationPrincipal Usuario usuario) {
        if (ids == null || ids.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Debe proporcionar al menos un ID"));
        }
        List<Map<String, Object>> eliminados = new ArrayList<>();
        List<Long> noEncontrados = new ArrayList<>();
        for (Long id : ids) {
            try {
                Documento doc = findDocumentoByIdOrKawakId(id);
                if (doc != null) {
                    if (forcePurge) {
                        try {
                            entityManager.createQuery("DELETE FROM DocumentoHistorial h WHERE h.documentoId = :id")
                                    .setParameter("id", doc.getId())
                                    .executeUpdate();
                        } catch (Exception ignored) {}
                        repository.delete(doc);
                    } else {
                        doc.setEstado("OBSOLETO");
                        if (motivo != null && !motivo.isBlank()) {
                            doc.setDescripcion(motivo);
                        }
                        repository.save(doc);
                        historialService.registrarHistorial(doc.getId(), "OBSOLETO", "Documento retirado en lote / pasado a OBSOLETO: " + motivo, usuario, doc.getVersion());
                    }
                    eliminados.add(Map.of(
                            "id", doc.getId(),
                            "codigo", doc.getCodigo() != null ? doc.getCodigo() : "",
                            "nombre", doc.getNombre() != null ? doc.getNombre() : ""
                    ));
                } else {
                    noEncontrados.add(id);
                }
            } catch (Exception e) {
                log.error("Error procesando retiro de documento {}: {}", id, e.getMessage());
            }
        }
        return ResponseEntity.ok(Map.of(
                "success", true,
                "totalProcesados", eliminados.size(),
                "eliminados", eliminados,
                "noEncontrados", noEncontrados
        ));
    }

    @GetMapping("/{id}/historial")
    public ResponseEntity<List<DocumentoHistorialDTO>> obtenerHistorial(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(historialService.obtenerHistorialPorDocumento(id));
        } catch (Exception e) {
            log.error("Error al obtener historial para id {}: {}", id, e.getMessage());
            return ResponseEntity.ok(java.util.Collections.emptyList());
        }
    }

    @GetMapping("/proximo-id")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> obtenerProximoId() {
        long nextId = 0L;
        try {
            Object maxRow = entityManager.createNativeQuery(
                    "SELECT COALESCE(MAX(GREATEST(COALESCE(id, 0), COALESCE(kawak_id, 0))), 0) + 1 FROM documentos"
            ).getSingleResult();
            if (maxRow instanceof Number n) {
                nextId = Math.max(nextId, n.longValue());
            } else if (maxRow != null) {
                nextId = Math.max(nextId, Long.parseLong(maxRow.toString().trim()));
            }
        } catch (Exception e) {
            log.error("Error consultando MAX(id/kawak_id) en /proximo-id: {}", e.getMessage(), e);
        }
        try {
            @SuppressWarnings("unchecked")
            List<Object[]> statusRows = entityManager.createNativeQuery("SHOW TABLE STATUS LIKE 'documentos'").getResultList();
            if (statusRows != null && !statusRows.isEmpty()) {
                Object[] row = statusRows.get(0);
                if (row != null && row.length > 10 && row[10] != null) {
                    long autoVal = (row[10] instanceof Number n) ? n.longValue() : Long.parseLong(row[10].toString().trim());
                    nextId = Math.max(nextId, autoVal);
                }
            }
        } catch (Exception e) {
            log.warn("No se pudo leer Auto_increment via SHOW TABLE STATUS: {}", e.getMessage());
        }
        if (nextId <= 0L) {
            return ResponseEntity.internalServerError().body(Map.of("error", "No se pudo calcular el próximo ID desde la base de datos"));
        }
        return ResponseEntity.ok(Map.of("proximoId", nextId));
    }

    @GetMapping("/debug-files")
    public ResponseEntity<?> debugFiles(@RequestParam(value = "q", required = false) String query) {
        Map<String, Object> debugInfo = new LinkedHashMap<>();
        debugInfo.put("jarVersion", "v21-prefijosKawakTiposDoc-20261230");
        debugInfo.put("fileIndexSize", fileLocator.getIndexSize());
        debugInfo.put("rootUploads", fileLocator.getRootUploads());
        if (query != null && !query.isBlank()) {
            debugInfo.put("queryResult", fileLocator.buscarArchivo(query));
            debugInfo.put("matchingKeys", fileLocator.findMatchingKeys(query));
        }
        return ResponseEntity.ok(debugInfo);
    }

    @GetMapping("/debug-doc/{id}")
    public ResponseEntity<?> debugDoc(@PathVariable Long id) {
        try {
            Documento doc = repository.findById(id).orElse(null);
            if (doc == null) return ResponseEntity.status(404).body("Documento no encontrado");
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("id", doc.getId());
            info.put("kawakId", doc.getKawakId());
            info.put("nombre", doc.getNombre());
            info.put("ubicacion", doc.getUbicacion());
            info.put("ubicacionPdf", doc.getUbicacionPdf());
            info.put("rutaArchivoLocal", doc.getRutaArchivoLocal());
            Long kId = doc.getKawakId() != null ? doc.getKawakId() : doc.getId();
            Long docId = doc.getId();
            // Probar los candidatos clave
            List<String> testCandidatos = List.of(
                "files/Formatos/1/" + kId + ".pdf",
                "files/Formatos/1/" + docId + ".pdf",
                "files/formatos/1/" + kId + ".pdf",
                "files/formatos/1/" + docId + ".pdf",
                kId + ".pdf",
                docId + ".pdf"
            );
            Map<String, Object> resoluciones = new LinkedHashMap<>();
            for (String cand : testCandidatos) {
                Path p = fileLocator.buscarArchivo(cand);
                resoluciones.put(cand, p != null ? p.toString() + " [exists=" + Files.exists(p) + "]" : "null");
            }
            info.put("resoluciones", resoluciones);
            return ResponseEntity.ok(info);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error: " + e.getMessage());
        }
    }

    @PostMapping
    public ResponseEntity<StructureResponses<Documento>> crear(
            @ModelAttribute Documento documento,
            @RequestParam(value = "archivo", required = false) MultipartFile archivo,
            @RequestParam(value = "archivoPdf", required = false) MultipartFile archivoPdf,
            @AuthenticationPrincipal Usuario usuario) {
        try {
            if (documento.getVersion() == null || documento.getVersion().trim().isEmpty()) {
                documento.setVersion("1");
            }
            String fechaHoy = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            if (documento.getFechaElaboracion() == null || documento.getFechaElaboracion().trim().isEmpty()) {
                documento.setFechaElaboracion(fechaHoy);
            }
            if (documento.getFechaRevision() == null || documento.getFechaRevision().trim().isEmpty()) {
                documento.setFechaRevision(fechaHoy);
            }

            String tipoCodigo = documento.getCodigo();
            if (tipoCodigo == null || tipoCodigo.isBlank() || tipoCodigo.equalsIgnoreCase("Automático") || tipoCodigo.equalsIgnoreCase("Semiautomático")) {
                documento.setCodigo(generarCodigo(documento.getProceso(), documento.getTipo()));
            }

            if (documento.getControlCambios() != null && !documento.getControlCambios().isBlank()) {
                if (documento.getDescripcion() == null || documento.getDescripcion().isBlank()) {
                    documento.setDescripcion(documento.getControlCambios());
                }
            } else if (documento.getDescripcion() != null && !documento.getDescripcion().isBlank()) {
                documento.setControlCambios(documento.getDescripcion());
            }

            if (documento.getEstado() == null || documento.getEstado().isBlank()) {
                documento.setEstado("ELABORACIÓN");
            }
            Documento guardado = repository.save(documento);

            // Guardar archivos usando el ID como nombre físico (esquema Kawak)
            Long fileId = guardado.getKawakId() != null ? guardado.getKawakId() : guardado.getId();
            boolean updatedFiles = false;

            if (archivo != null && !archivo.isEmpty()) {
                Path folder = this.root.resolve("documentos");
                Files.createDirectories(folder);
                String origName = archivo.getOriginalFilename() != null ? archivo.getOriginalFilename() : "archivo";
                String ext = "";
                int lastDot = origName.lastIndexOf('.');
                if (lastDot >= 0) ext = origName.substring(lastDot);

                String nombreArchivo = fileId + ext;
                Path targetPath = folder.resolve(nombreArchivo);
                Files.copy(archivo.getInputStream(), targetPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                fileLocator.registrarNuevoArchivo(targetPath);
                guardado.setUbicacion(nombreArchivo);
                guardado.setRutaArchivoLocal(nombreArchivo);
                if (origName.toLowerCase().endsWith(".pdf")) {
                    guardado.setUbicacionPdf(nombreArchivo);
                }
                updatedFiles = true;
            } else if (guardado.getUbicacion() == null || guardado.getUbicacion().isEmpty()) {
                guardado.setUbicacion("SIN_ARCHIVO");
            }

            if (archivoPdf != null && !archivoPdf.isEmpty()) {
                Path folder = this.root.resolve("documentos");
                Files.createDirectories(folder);
                String nombrePdf = fileId + ".pdf";
                Path targetPdfPath = folder.resolve(nombrePdf);
                Files.copy(archivoPdf.getInputStream(), targetPdfPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                fileLocator.registrarNuevoArchivo(targetPdfPath);
                guardado.setUbicacionPdf(nombrePdf);
                if (guardado.getRutaArchivoLocal() == null || guardado.getRutaArchivoLocal().isEmpty() || "SIN_ARCHIVO".equals(guardado.getRutaArchivoLocal())) {
                    guardado.setRutaArchivoLocal(nombrePdf);
                }
                updatedFiles = true;
            }

            if (updatedFiles) {
                guardado = repository.save(guardado);
            }

            String histDesc = (guardado.getControlCambios() != null && !guardado.getControlCambios().isBlank()) 
                    ? guardado.getControlCambios() 
                    : "Documento creado y enviado a revisión";
            historialService.registrarHistorial(guardado.getId(), "CREACION", histDesc, usuario, guardado.getVersion());
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "Documento enviado a revisión", guardado));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<StructureResponses<Documento>> actualizar(
            @PathVariable Long id,
            @RequestBody Documento cambios,
            @AuthenticationPrincipal Usuario usuario) {
        try {
            Documento doc = repository.findById(id).orElseThrow();
            String oldVersion = doc.getVersion();
            String oldClean = (oldVersion != null) ? oldVersion.replaceAll("[^0-9]", "").trim() : "";
            String newClean = (cambios.getVersion() != null) ? cambios.getVersion().replaceAll("[^0-9]", "").trim() : "";
            boolean isNewVersion = !newClean.isEmpty() && !oldClean.isEmpty() && !newClean.equals(oldClean);

            if (isNewVersion) {
                String prevDesc = (doc.getControlCambios() != null && !doc.getControlCambios().isBlank()) 
                        ? doc.getControlCambios() 
                        : (doc.getDescripcion() != null && !doc.getDescripcion().isBlank()) ? doc.getDescripcion() : ("Versión " + oldVersion + " del documento");

                // Clonar versión previa y enviarla a OBSOLETOS
                Documento obsoletoDoc = Documento.builder()
                        .codigo(doc.getCodigo())
                        .nombre(doc.getNombre())
                        .tipo(doc.getTipo())
                        .proceso(doc.getProceso())
                        .sede(doc.getSede())
                        .version(oldVersion != null ? oldVersion : "1")
                        .estado("OBSOLETO")
                        .metodoCreacion(doc.getMetodoCreacion())
                        .alcance(doc.getAlcance())
                        .confidencialidad(doc.getConfidencialidad())
                        .mesesRevision(doc.getMesesRevision())
                        .otrosProcesos(doc.getOtrosProcesos())
                        .normas(doc.getNormas())
                        .elabora(doc.getElabora())
                        .revisa(doc.getRevisa())
                        .aprueba(doc.getAprueba())
                        .visualizacion(doc.getVisualizacion())
                        .impresion(doc.getImpresion())
                        .descargaOriginal(doc.getDescargaOriginal())
                        .descargaPdf(doc.getDescargaPdf())
                        .fechaElaboracion(doc.getFechaElaboracion())
                        .fechaRevision(doc.getFechaRevision())
                        .fechaAprobacion(doc.getFechaAprobacion())
                        .rutaArchivoLocal(doc.getRutaArchivoLocal())
                        .ubicacion(doc.getUbicacion())
                        .ubicacionPdf(doc.getUbicacionPdf())
                        .controlCambios(prevDesc)
                        .descripcion(prevDesc)
                        .build();
                Documento obsoletoGuardado = repository.save(obsoletoDoc);
                historialService.registrarHistorial(obsoletoGuardado.getId(), "CREACION_VERSION", historialService.limpiarSaltosLiteral(prevDesc), usuario, oldVersion, historialService.parsearFechaDocumento(obsoletoGuardado));
                
                String fechaHoy = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
                doc.setFechaRevision(fechaHoy);
                doc.setFechaAprobacion(fechaHoy);
            }

            if (cambios.getNombre() != null) doc.setNombre(cambios.getNombre());
            if (cambios.getTipo() != null) doc.setTipo(cambios.getTipo());
            if (cambios.getProceso() != null) doc.setProceso(cambios.getProceso());
            if (cambios.getSede() != null) doc.setSede(cambios.getSede());
            if (cambios.getAlcance() != null) doc.setAlcance(cambios.getAlcance());
            if (cambios.getVersion() != null) doc.setVersion(cambios.getVersion());
            if (cambios.getConfidencialidad() != null) doc.setConfidencialidad(cambios.getConfidencialidad());
            if (cambios.getMesesRevision() != null) doc.setMesesRevision(cambios.getMesesRevision());
            if (cambios.getCodigo() != null) doc.setCodigo(cambios.getCodigo());
            if (cambios.getOtrosProcesos() != null) doc.setOtrosProcesos(cambios.getOtrosProcesos());
            if (cambios.getNormas() != null) doc.setNormas(cambios.getNormas());
            if (cambios.getElabora() != null) doc.setElabora(cambios.getElabora());
            if (cambios.getRevisa() != null) doc.setRevisa(cambios.getRevisa());
            if (cambios.getAprueba() != null) doc.setAprueba(cambios.getAprueba());
            if (cambios.getVisualizacion() != null) doc.setVisualizacion(cambios.getVisualizacion());
            if (cambios.getImpresion() != null) doc.setImpresion(cambios.getImpresion());
            if (cambios.getDescargaOriginal() != null) doc.setDescargaOriginal(cambios.getDescargaOriginal());
            if (cambios.getDescargaPdf() != null) doc.setDescargaPdf(cambios.getDescargaPdf());
            if (cambios.getFechaElaboracion() != null) doc.setFechaElaboracion(cambios.getFechaElaboracion());
            if (cambios.getFechaRevision() != null) doc.setFechaRevision(cambios.getFechaRevision());
            if (cambios.getFechaAprobacion() != null) doc.setFechaAprobacion(cambios.getFechaAprobacion());
            if (cambios.getUbicacion() != null) doc.setUbicacion(cambios.getUbicacion());
            if (cambios.getUbicacionPdf() != null) doc.setUbicacionPdf(cambios.getUbicacionPdf());
            if (cambios.getRequiereAprobacion() != null) doc.setRequiereAprobacion(cambios.getRequiereAprobacion());
            if (cambios.getPermisoVisualizacionRegistros() != null) doc.setPermisoVisualizacionRegistros(cambios.getPermisoVisualizacionRegistros());
            if (cambios.getEdicionAprobadores() != null) doc.setEdicionAprobadores(cambios.getEdicionAprobadores());
            if (cambios.getEdicionOtros() != null) doc.setEdicionOtros(cambios.getEdicionOtros());
            if (cambios.getEdicionSolicitante() != null) doc.setEdicionSolicitante(cambios.getEdicionSolicitante());
            if (cambios.getReiniciarCicloAprobacion() != null) doc.setReiniciarCicloAprobacion(cambios.getReiniciarCicloAprobacion());
            if (cambios.getRequiereSeguimiento() != null) doc.setRequiereSeguimiento(cambios.getRequiereSeguimiento());
            if (cambios.getEvaluarGestion() != null) doc.setEvaluarGestion(cambios.getEvaluarGestion());
            if (cambios.getRetencionDonde() != null) doc.setRetencionDonde(cambios.getRetencionDonde());
            if (cambios.getRetencionComo() != null) doc.setRetencionComo(cambios.getRetencionComo());
            if (cambios.getRetencionRecuperacion() != null) doc.setRetencionRecuperacion(cambios.getRetencionRecuperacion());
            if (cambios.getRetencionTiempo() != null) doc.setRetencionTiempo(cambios.getRetencionTiempo());
            if (cambios.getDisposicionFinal() != null) doc.setDisposicionFinal(cambios.getDisposicionFinal());
            if (cambios.getQuienDiligencia() != null) doc.setQuienDiligencia(cambios.getQuienDiligencia());
            if (cambios.getQuienProtege() != null) doc.setQuienProtege(cambios.getQuienProtege());
            if (cambios.getQuienDisposicion() != null) doc.setQuienDisposicion(cambios.getQuienDisposicion());
            if (cambios.getLogo() != null) doc.setLogo(cambios.getLogo());
            if (cambios.getEstado() != null && !cambios.getEstado().isBlank()) doc.setEstado(cambios.getEstado().trim());
            if (cambios.getControlCambios() != null && !cambios.getControlCambios().isBlank()) {
                String cleanComm = historialService.limpiarSaltosLiteral(cambios.getControlCambios());
                doc.setControlCambios(cleanComm);
                doc.setDescripcion(cleanComm);
            }

            Documento guardado = repository.save(doc);

            if (isNewVersion) {
                String versionComment = (guardado.getControlCambios() != null && !guardado.getControlCambios().isBlank()) 
                        ? historialService.limpiarSaltosLiteral(guardado.getControlCambios()) 
                        : ("Nueva versión " + cambios.getVersion() + " creada e implementada");
                historialService.registrarHistorial(guardado.getId(), "CREACION_VERSION", versionComment, usuario, cambios.getVersion(), historialService.parsearFechaDocumento(guardado));
            } else if (cambios.getControlCambios() != null && !cambios.getControlCambios().isBlank()) {
                historialService.actualizarComentarioVersion(guardado.getId(), guardado.getVersion(), guardado.getControlCambios());
            }
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "Documento actualizado", guardado));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @Transactional
    @PutMapping("/{id}/cambiar-id")
    public ResponseEntity<StructureResponses<Documento>> cambiarIdDocumento(
            @PathVariable Long id,
            @RequestParam("nuevoId") Long nuevoId,
            @RequestParam("password") String password) {
        try {
            if (!"admin123".equals(password)) {
                return ResponseEntity.status(401).body(new StructureResponses<>("ERROR", "Contraseña de administrador incorrecta", null));
            }
            if (repository.existsById(nuevoId)) {
                return ResponseEntity.badRequest().body(new StructureResponses<>("ERROR", "El ID " + nuevoId + " ya existe en la base de datos", null));
            }
            entityManager.createNativeQuery("UPDATE documentos SET id = :nuevoId, kawak_id = :nuevoId WHERE id = :id OR kawak_id = :id")
                    .setParameter("nuevoId", nuevoId)
                    .setParameter("id", id)
                    .executeUpdate();
            
            try {
                entityManager.createNativeQuery("UPDATE documentos_historial SET documento_id = :nuevoId WHERE documento_id = :id")
                        .setParameter("nuevoId", nuevoId)
                        .setParameter("id", id)
                        .executeUpdate();
            } catch (Exception ignored) {}

            try {
                Object maxIdRes = entityManager.createNativeQuery(
                        "SELECT COALESCE(MAX(GREATEST(COALESCE(id, 0), COALESCE(kawak_id, 0))), 0) + 1 FROM documentos"
                ).getSingleResult();
                long nextAuto = (maxIdRes instanceof Number n) ? n.longValue() : Long.parseLong(String.valueOf(maxIdRes).trim());
                if (nextAuto > 0) {
                    entityManager.createNativeQuery("ALTER TABLE documentos AUTO_INCREMENT = " + nextAuto).executeUpdate();
                }
            } catch (Exception eAuto) {
                log.warn("No se pudo resincronizar AUTO_INCREMENT tras cambiar ID: {}", eAuto.getMessage());
            }

            Documento actualizado = repository.findById(nuevoId).orElse(null);
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "ID actualizado exitosamente a " + nuevoId, actualizado));
        } catch (Exception e) {
            log.error("Error al cambiar ID de documento {} a {}: {}", id, nuevoId, e.getMessage());
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @PostMapping("/{id}/actualizar")
    public ResponseEntity<StructureResponses<Documento>> actualizarContenido(
            @PathVariable Long id,
            @ModelAttribute Documento cambios,
            @RequestParam(value = "archivo", required = false) MultipartFile archivo,
            @RequestParam(value = "archivoPdf", required = false) MultipartFile archivoPdf,
            @AuthenticationPrincipal Usuario usuario) {
        try {
            Documento doc = findDocumentoByIdOrKawakId(id);
            if (doc == null) {
                throw new RuntimeException("Documento no encontrado con ID o Kawak ID: " + id);
            }
            Long fileId = doc.getKawakId() != null ? doc.getKawakId() : doc.getId();

            if (archivo != null && !archivo.isEmpty()) {
                Path folder = this.root.resolve("documentos");
                Files.createDirectories(folder);
                String origName = archivo.getOriginalFilename() != null ? archivo.getOriginalFilename() : "archivo";
                String ext = "";
                int lastDot = origName.lastIndexOf('.');
                if (lastDot >= 0) ext = origName.substring(lastDot);

                String nombreArchivo = fileId + ext;
                Path targetPath = folder.resolve(nombreArchivo);
                Files.copy(archivo.getInputStream(), targetPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                fileLocator.registrarNuevoArchivo(targetPath);
                doc.setUbicacion(nombreArchivo);
                doc.setRutaArchivoLocal(nombreArchivo);
                if (origName.toLowerCase().endsWith(".pdf")) {
                    doc.setUbicacionPdf(nombreArchivo);
                }
            }

            if (archivoPdf != null && !archivoPdf.isEmpty()) {
                Path folder = this.root.resolve("documentos");
                Files.createDirectories(folder);
                String nombrePdf = fileId + ".pdf";
                Path targetPdfPath = folder.resolve(nombrePdf);
                Files.copy(archivoPdf.getInputStream(), targetPdfPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                fileLocator.registrarNuevoArchivo(targetPdfPath);
                doc.setUbicacionPdf(nombrePdf);
                if (doc.getRutaArchivoLocal() == null || doc.getRutaArchivoLocal().isEmpty() || "SIN_ARCHIVO".equals(doc.getRutaArchivoLocal())) {
                    doc.setRutaArchivoLocal(nombrePdf);
                }
            }

            if (cambios.getNombre() != null && !cambios.getNombre().isBlank()) doc.setNombre(cambios.getNombre());
            if (cambios.getTipo() != null && !cambios.getTipo().isBlank()) doc.setTipo(cambios.getTipo());
            if (cambios.getProceso() != null && !cambios.getProceso().isBlank()) doc.setProceso(cambios.getProceso());
            if (cambios.getSede() != null && !cambios.getSede().isBlank()) doc.setSede(cambios.getSede());
            if (cambios.getAlcance() != null && !cambios.getAlcance().isBlank()) doc.setAlcance(cambios.getAlcance());
            if (cambios.getCodigo() != null && !cambios.getCodigo().isBlank()) doc.setCodigo(cambios.getCodigo());
            if (cambios.getElabora() != null) doc.setElabora(cambios.getElabora());
            if (cambios.getRevisa() != null) doc.setRevisa(cambios.getRevisa());
            if (cambios.getAprueba() != null) doc.setAprueba(cambios.getAprueba());
            if (cambios.getFechaElaboracion() != null && !cambios.getFechaElaboracion().isBlank()) doc.setFechaElaboracion(cambios.getFechaElaboracion().trim());
            if (cambios.getFechaRevision() != null && !cambios.getFechaRevision().isBlank()) doc.setFechaRevision(cambios.getFechaRevision().trim());
            if (cambios.getFechaAprobacion() != null && !cambios.getFechaAprobacion().isBlank()) doc.setFechaAprobacion(cambios.getFechaAprobacion().trim());
            boolean commentUpdated = false;
            if (cambios.getControlCambios() != null && !cambios.getControlCambios().isBlank()) {
                String cleanComm = historialService.limpiarSaltosLiteral(cambios.getControlCambios());
                doc.setControlCambios(cleanComm);
                doc.setDescripcion(cleanComm);
                commentUpdated = true;
            } else if (cambios.getDescripcion() != null && !cambios.getDescripcion().isBlank()) {
                String cleanComm = historialService.limpiarSaltosLiteral(cambios.getDescripcion());
                doc.setDescripcion(cleanComm);
                doc.setControlCambios(cleanComm);
                commentUpdated = true;
            }
            if (cambios.getVersion() != null && !cambios.getVersion().isBlank()) doc.setVersion(cambios.getVersion().trim());
            if (cambios.getEstado() != null && !cambios.getEstado().isBlank()) doc.setEstado(cambios.getEstado().trim());
            if (cambios.getVisualizacion() != null) doc.setVisualizacion(cambios.getVisualizacion());
            if (cambios.getImpresion() != null) doc.setImpresion(cambios.getImpresion());
            if (cambios.getDescargaOriginal() != null) doc.setDescargaOriginal(cambios.getDescargaOriginal());
            if (cambios.getDescargaPdf() != null) doc.setDescargaPdf(cambios.getDescargaPdf());
            if (cambios.getRequiereAprobacion() != null) doc.setRequiereAprobacion(cambios.getRequiereAprobacion());
            if (cambios.getPermisoVisualizacionRegistros() != null) doc.setPermisoVisualizacionRegistros(cambios.getPermisoVisualizacionRegistros());
            if (cambios.getEdicionAprobadores() != null) doc.setEdicionAprobadores(cambios.getEdicionAprobadores());
            if (cambios.getEdicionOtros() != null) doc.setEdicionOtros(cambios.getEdicionOtros());
            if (cambios.getEdicionSolicitante() != null) doc.setEdicionSolicitante(cambios.getEdicionSolicitante());
            if (cambios.getReiniciarCicloAprobacion() != null) doc.setReiniciarCicloAprobacion(cambios.getReiniciarCicloAprobacion());
            if (cambios.getRequiereSeguimiento() != null) doc.setRequiereSeguimiento(cambios.getRequiereSeguimiento());
            if (cambios.getEvaluarGestion() != null) doc.setEvaluarGestion(cambios.getEvaluarGestion());
            if (cambios.getRetencionDonde() != null) doc.setRetencionDonde(cambios.getRetencionDonde());
            if (cambios.getRetencionComo() != null) doc.setRetencionComo(cambios.getRetencionComo());
            if (cambios.getRetencionRecuperacion() != null) doc.setRetencionRecuperacion(cambios.getRetencionRecuperacion());
            if (cambios.getRetencionTiempo() != null) doc.setRetencionTiempo(cambios.getRetencionTiempo());
            if (cambios.getDisposicionFinal() != null) doc.setDisposicionFinal(cambios.getDisposicionFinal());
            if (cambios.getQuienDiligencia() != null) doc.setQuienDiligencia(cambios.getQuienDiligencia());
            if (cambios.getQuienProtege() != null) doc.setQuienProtege(cambios.getQuienProtege());
            if (cambios.getQuienDisposicion() != null) doc.setQuienDisposicion(cambios.getQuienDisposicion());
            if (cambios.getLogo() != null) doc.setLogo(cambios.getLogo());
            if (cambios.getContenidoHtml() != null) doc.setContenidoHtml(cambios.getContenidoHtml());
            if (cambios.getObservaciones() != null) doc.setObservaciones(cambios.getObservaciones());

            Documento guardado = repository.save(doc);
            if (commentUpdated) {
                historialService.actualizarComentarioVersion(guardado.getId(), guardado.getVersion(), guardado.getControlCambios());
            }
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "Contenido del documento actualizado sin alterar la trazabilidad", guardado));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @PostMapping("/{id}/nueva-version")
    public ResponseEntity<StructureResponses<Documento>> nuevaVersion(
            @PathVariable Long id,
            @RequestParam(value = "version", required = false) String version,
            @RequestParam(value = "controlCambios", required = false) String controlCambios,
            @RequestParam(value = "archivo", required = false) MultipartFile archivo,
            @RequestParam(value = "archivoPdf", required = false) MultipartFile archivoPdf,
            @RequestParam(value = "codigo", required = false) String codigo,
            @RequestParam(value = "nombre", required = false) String nombre,
            @RequestParam(value = "tipo", required = false) String tipo,
            @RequestParam(value = "proceso", required = false) String proceso,
            @RequestParam(value = "sede", required = false) String sede,
            @RequestParam(value = "alcance", required = false) String alcance,
            @RequestParam(value = "elabora", required = false) String elabora,
            @RequestParam(value = "revisa", required = false) String revisa,
            @RequestParam(value = "aprueba", required = false) String aprueba,
            @RequestParam(value = "visualizacion", required = false) String visualizacion,
            @RequestParam(value = "impresion", required = false) String impresion,
            @RequestParam(value = "descargaOriginal", required = false) String descargaOriginal,
            @RequestParam(value = "descargaPdf", required = false) String descargaPdf,
            @RequestParam(value = "fechaElaboracion", required = false) String fechaElaboracion,
            @RequestParam(value = "fechaRevision", required = false) String fechaRevision,
            @RequestParam(value = "fechaAprobacion", required = false) String fechaAprobacion,
            @AuthenticationPrincipal Usuario usuario) {
        try {
            Documento doc = findDocumentoByIdOrKawakId(id);
            if (doc == null) {
                throw new RuntimeException("Documento no encontrado con ID o Kawak ID: " + id);
            }

            String oldVersion = doc.getVersion();
            String rawPrevDesc = (doc.getControlCambios() != null && !doc.getControlCambios().isBlank())
                    ? doc.getControlCambios()
                    : (doc.getDescripcion() != null && !doc.getDescripcion().isBlank()) ? doc.getDescripcion() : "";
            String prevDesc = historialService.limpiarSaltosLiteral(rawPrevDesc);
            if (historialService.esRuidoAdjuntosKawak(prevDesc)) {
                prevDesc = "";
            }
            java.time.LocalDateTime fechaVersionAnterior = historialService.parsearFechaDocumento(doc);

            // 1. Archivar versión previa en OBSOLETOS (mantiene su ID histórico y su fecha original de aprobación)
            doc.setEstado("OBSOLETO");
            doc.setControlCambios(prevDesc.isBlank() ? null : prevDesc);
            repository.save(doc);
            String oldVerClean = oldVersion != null ? oldVersion.replaceAll("[^0-9]", "") : "1";
            if (!"1".equals(oldVerClean) || !historialService.esTextoGenericoV1(prevDesc)) {
                String logObsDesc = !prevDesc.isBlank() ? prevDesc : ("Versión " + oldVersion + " del documento");
                historialService.registrarHistorial(doc.getId(), "VERSION_ANTERIOR_OBSOLETA", logObsDesc, usuario, oldVersion, fechaVersionAnterior);
            }

            // 2. Incrementar número de versión para el nuevo registro vigente
            String nuevaVerStr = version;
            if (nuevaVerStr == null || nuevaVerStr.trim().isEmpty()) {
                int vNum = 1;
                try {
                    if (oldVersion != null) {
                        vNum = Integer.parseInt(oldVersion.replaceAll("[^0-9]", ""));
                    }
                } catch(Exception ignored) {}
                vNum++;
                nuevaVerStr = String.valueOf(vNum);
            }

            String rawCC = controlCambios != null ? historialService.limpiarSaltosLiteral(controlCambios) : "";
            String descLog = (!rawCC.isBlank() && !historialService.esRuidoAdjuntosKawak(rawCC))
                    ? rawCC
                    : "Actualización de documento a versión " + nuevaVerStr;
            String fechaHoy = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));

            // 3. Crear el nuevo registro VIGENTE (obtiene un nuevo ID autoincremental)
            Documento nuevoVigente = Documento.builder()
                    .kawakId(null)
                    .codigo(codigo != null && !codigo.isBlank() ? codigo.trim() : doc.getCodigo())
                    .nombre(nombre != null && !nombre.isBlank() ? nombre.trim() : doc.getNombre())
                    .tipo(tipo != null && !tipo.isBlank() ? tipo.trim() : doc.getTipo())
                    .proceso(proceso != null && !proceso.isBlank() ? proceso.trim() : doc.getProceso())
                    .sede(sede != null && !sede.isBlank() ? sede.trim() : doc.getSede())
                    .version(nuevaVerStr.trim())
                    .estado("VIGENTE")
                    .metodoCreacion(doc.getMetodoCreacion())
                    .alcance(alcance != null && !alcance.isBlank() ? alcance.trim() : doc.getAlcance())
                    .confidencialidad(doc.getConfidencialidad())
                    .mesesRevision(doc.getMesesRevision())
                    .otrosProcesos(doc.getOtrosProcesos())
                    .normas(doc.getNormas())
                    .elabora(elabora != null ? elabora : doc.getElabora())
                    .revisa(revisa != null ? revisa : doc.getRevisa())
                    .aprueba(aprueba != null ? aprueba : doc.getAprueba())
                    .visualizacion(visualizacion != null ? visualizacion : doc.getVisualizacion())
                    .impresion(impresion != null ? impresion : doc.getImpresion())
                    .descargaOriginal(descargaOriginal != null ? descargaOriginal : doc.getDescargaOriginal())
                    .descargaPdf(descargaPdf != null ? descargaPdf : doc.getDescargaPdf())
                    .fechaElaboracion(fechaElaboracion != null && !fechaElaboracion.isBlank() ? fechaElaboracion.trim() : (doc.getFechaElaboracion() != null ? doc.getFechaElaboracion() : fechaHoy))
                    .fechaRevision(fechaRevision != null && !fechaRevision.isBlank() ? fechaRevision.trim() : fechaHoy)
                    .fechaAprobacion(fechaAprobacion != null && !fechaAprobacion.isBlank() ? fechaAprobacion.trim() : fechaHoy)
                    .controlCambios(descLog)
                    .descripcion(descLog)
                    .ubicacion(doc.getUbicacion())
                    .ubicacionPdf(doc.getUbicacionPdf())
                    .rutaArchivoLocal(doc.getRutaArchivoLocal())
                    .build();

            Documento guardado = repository.save(nuevoVigente);

            Long fileId = guardado.getKawakId() != null ? guardado.getKawakId() : guardado.getId();

            if (archivo != null && !archivo.isEmpty()) {
                Path folder = this.root.resolve("documentos");
                Files.createDirectories(folder);
                String origName = archivo.getOriginalFilename() != null ? archivo.getOriginalFilename() : "archivo";
                String ext = "";
                int lastDot = origName.lastIndexOf('.');
                if (lastDot >= 0) ext = origName.substring(lastDot).toLowerCase();
                if (ext.isEmpty()) ext = ".docx";

                String nombreArchivo = fileId + ext;
                Path targetPath = folder.resolve(nombreArchivo);
                Files.copy(archivo.getInputStream(), targetPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                fileLocator.registrarNuevoArchivo(targetPath);
                guardado.setUbicacion(nombreArchivo);
                guardado.setRutaArchivoLocal(nombreArchivo);
                if (ext.endsWith(".pdf") && (archivoPdf == null || archivoPdf.isEmpty())) {
                    guardado.setUbicacionPdf(nombreArchivo);
                }
            }

            if (archivoPdf != null && !archivoPdf.isEmpty()) {
                Path folder = this.root.resolve("documentos");
                Files.createDirectories(folder);
                String nombrePdf = fileId + ".pdf";
                Path targetPdfPath = folder.resolve(nombrePdf);
                Files.copy(archivoPdf.getInputStream(), targetPdfPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                fileLocator.registrarNuevoArchivo(targetPdfPath);
                guardado.setUbicacionPdf(nombrePdf);
                if (guardado.getRutaArchivoLocal() == null || guardado.getRutaArchivoLocal().isEmpty() || "SIN_ARCHIVO".equals(guardado.getRutaArchivoLocal())) {
                    guardado.setRutaArchivoLocal(nombrePdf);
                }
            }

            guardado = repository.save(guardado);
            historialService.registrarHistorial(guardado.getId(), "CREACION_VERSION", descLog, usuario, nuevaVerStr, historialService.parsearFechaDocumento(guardado));

            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "Nueva versión creada exitosamente", guardado));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @PutMapping("/{id}/aprobar")
    public ResponseEntity<StructureResponses<Documento>> aprobar(@PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        try {
            Documento doc = findDocumentoByIdOrKawakId(id);
            if (doc == null) {
                return ResponseEntity.status(404).body(new StructureResponses<>("ERROR", "Documento no encontrado", null));
            }
            doc.setEstado("VIGENTE");
            doc.setFechaAprobacion(java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
            Documento guardado = repository.save(doc);
            historialService.registrarHistorial(doc.getId(), "APROBACION", "Documento aprobado y publicado como VIGENTE", usuario);
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "Aprobado", guardado));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @PutMapping("/{id}/obsoleto")
    public ResponseEntity<StructureResponses<Documento>> marcarObsoleto(
            @PathVariable Long id, 
            @RequestParam(value = "motivo", required = false, defaultValue = "Documento marcado como obsoleto por el administrador") String motivo,
            @AuthenticationPrincipal Usuario usuario) {
        try {
            Documento doc = findDocumentoByIdOrKawakId(id);
            if (doc == null) {
                return ResponseEntity.status(404).body(new StructureResponses<>("ERROR", "Documento no encontrado", null));
            }
            doc.setEstado("OBSOLETO");
            if (motivo != null && !motivo.isBlank()) {
                doc.setDescripcion(motivo);
            }
            Documento guardado = repository.save(doc);
            historialService.registrarHistorial(doc.getId(), "OBSOLETO", "Documento pasado a OBSOLETO: " + motivo, usuario, doc.getVersion());
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "Documento marcado como OBSOLETO", guardado));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @PutMapping("/{id}/restaurar")
    public ResponseEntity<StructureResponses<Documento>> restaurarObsoleto(
            @PathVariable Long id, 
            @AuthenticationPrincipal Usuario usuario) {
        try {
            Documento doc = findDocumentoByIdOrKawakId(id);
            if (doc == null) {
                return ResponseEntity.status(404).body(new StructureResponses<>("ERROR", "Documento no encontrado", null));
            }
            doc.setEstado("VIGENTE");
            Documento guardado = repository.save(doc);
            historialService.registrarHistorial(doc.getId(), "RESTAURACION", "Documento restaurado a VIGENTE desde OBSOLETO", usuario, doc.getVersion());
            return ResponseEntity.ok(new StructureResponses<>("SUCCESS", "Documento restaurado a VIGENTE", guardado));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(new StructureResponses<>("ERROR", e.getMessage(), null));
        }
    }

    @GetMapping("/descargar/{id}")
    public ResponseEntity<?> descargar(
            @PathVariable Long id, 
            @RequestParam(value = "tipo", required = false) String tipo,
            @AuthenticationPrincipal Usuario usuario) {
        try {
            Documento doc = repository.findById(id).orElse(null);
            if (doc == null) {
                return ResponseEntity.status(404).body(new StructureResponses<>("ERROR", "El documento con ID " + id + " no existe", null));
            }

            // Validar permisos de descarga según Kawak
            if ("original".equalsIgnoreCase(tipo)) {
                if (!permissionEvaluator.canDownloadOriginal(doc.getDescargaOriginal(), usuario)) {
                    return ResponseEntity.status(403).body(new StructureResponses<>("FORBIDDEN", "No tiene permisos para descargar el archivo original de este documento", null));
                }
            } else if ("pdf".equalsIgnoreCase(tipo)) {
                if (!permissionEvaluator.canDownloadPdf(doc.getDescargaPdf(), usuario)) {
                    return ResponseEntity.status(403).body(new StructureResponses<>("FORBIDDEN", "No tiene permisos para descargar la copia en PDF de este documento", null));
                }
            } else {
                if (!permissionEvaluator.canView(doc.getVisualizacion(), usuario)) {
                    return ResponseEntity.status(403).body(new StructureResponses<>("FORBIDDEN", "No tiene permisos para acceder a este documento", null));
                }
            }

            String archivoReal = null;
            
            // Probar candidatos deduplicados en orden de prioridad (O(1) en FileLocator, sin multiplicador de syscalls)
            java.util.LinkedHashSet<String> candidatos = new java.util.LinkedHashSet<>();
            Long kId = doc.getKawakId() != null ? doc.getKawakId() : doc.getId();
            Long docId = doc.getId();
            boolean sameId = java.util.Objects.equals(kId, docId);

            List<String> prefixes = List.of("", "LMD", "LMR", "LMC", "LMP");
            List<String> subdirs = List.of("files/Formatos/1", "files/Documentos/1", "files/Externos/1", "documentos", "files/Formatos/" + kId, "files/Documentos/" + kId, "files/Externos/" + kId);

            if ("original".equalsIgnoreCase(tipo)) {
                if (!isInvalidPath(doc.getRutaArchivoLocal()) && !doc.getRutaArchivoLocal().toLowerCase().endsWith(".pdf")) candidatos.add(doc.getRutaArchivoLocal());
                if (!isInvalidPath(doc.getUbicacion()) && !doc.getUbicacion().toLowerCase().endsWith(".pdf")) candidatos.add(doc.getUbicacion());

                for (String dir : subdirs) {
                    for (String pfx : prefixes) {
                        for (String ext : List.of(".docx", ".xlsx", ".doc", ".xls", ".pub", ".zip")) {
                            candidatos.add(dir + "/" + pfx + kId + ext);
                            if (!sameId) candidatos.add(dir + "/" + pfx + docId + ext);
                        }
                    }
                }

                if (!isInvalidPath(doc.getRutaArchivoLocal())) candidatos.add(doc.getRutaArchivoLocal());
                if (!isInvalidPath(doc.getUbicacion())) candidatos.add(doc.getUbicacion());
                if (!isInvalidPath(doc.getUbicacionPdf()) && !doc.getUbicacionPdf().toLowerCase().endsWith(".swf")) candidatos.add(doc.getUbicacionPdf());
            } else if ("pdf".equalsIgnoreCase(tipo)) {
                if (!isInvalidPath(doc.getUbicacionPdf()) && !doc.getUbicacionPdf().toLowerCase().endsWith(".swf")) {
                    candidatos.add(doc.getUbicacionPdf());
                }
                if (!isInvalidPath(doc.getUbicacion()) && doc.getUbicacion().toLowerCase().endsWith(".pdf")) {
                    candidatos.add(doc.getUbicacion());
                }
                if (!isInvalidPath(doc.getRutaArchivoLocal()) && doc.getRutaArchivoLocal().toLowerCase().endsWith(".pdf")) {
                    candidatos.add(doc.getRutaArchivoLocal());
                }
                for (String dir : subdirs) {
                    for (String pfx : prefixes) {
                        candidatos.add(dir + "/" + pfx + kId + ".pdf");
                        if (!sameId) candidatos.add(dir + "/" + pfx + docId + ".pdf");
                    }
                }
            }

            // Fallback a ubicaciones registradas en BD y extensiones estándar por ID
            if (!isInvalidPath(doc.getRutaArchivoLocal())) candidatos.add(doc.getRutaArchivoLocal());
            if (!isInvalidPath(doc.getUbicacion())) candidatos.add(doc.getUbicacion());
            if (!isInvalidPath(doc.getUbicacionPdf()) && doc.getUbicacionPdf() != null && !doc.getUbicacionPdf().toLowerCase().endsWith(".swf")) candidatos.add(doc.getUbicacionPdf());
            for (String pfx : prefixes) {
                for (String ext : List.of(".pdf", ".docx", ".xlsx", ".doc", ".xls")) {
                    candidatos.add(pfx + kId + ext);
                    if (!sameId) candidatos.add(pfx + docId + ext);
                }
            }

            Path file = null;
            // 1. Primera pasada ultrarrápida 100% en memoria O(1) (cero syscalls a disco)
            for (String cand : candidatos) {
                if (cand == null || cand.isBlank()) continue;
                Path indexed = fileLocator.buscarArchivo(cand);
                if (indexed != null && Files.exists(indexed) && Files.isReadable(indexed)) {
                    file = indexed;
                    break;
                }
            }

            // 2. Solo si no estaba en índice (ej. archivo recién subido fuera de memoria), probar disco directo sobre rutas de BD
            if (file == null) {
                for (String dbCand : List.of(
                        doc.getUbicacionPdf() != null ? doc.getUbicacionPdf() : "",
                        doc.getRutaArchivoLocal() != null ? doc.getRutaArchivoLocal() : "",
                        doc.getUbicacion() != null ? doc.getUbicacion() : ""
                )) {
                    if (isInvalidPath(dbCand)) continue;
                    Path direct = buscarArchivoFisico(dbCand, "documentos");
                    if (direct != null && Files.exists(direct) && Files.isReadable(direct)) {
                        file = direct;
                        fileLocator.registrarNuevoArchivo(direct);
                        break;
                    }
                }
            }

            if (file == null || !Files.exists(file) || !Files.isReadable(file)) {
                log.warn("Archivo físico no encontrado para Documento id={}", id);
                return ResponseEntity.status(404).body(new StructureResponses<>("ERROR", "El documento no tiene archivo físico registrado en el servidor", null));
            }

            Resource resource = new UrlResource(file.toUri());

            byte[] header = new byte[8];
            try (java.io.InputStream is = Files.newInputStream(file)) {
                int read = is.read(header);
            } catch (Exception ignored) {}

            boolean isPdf = header[0] == 0x25 && header[1] == 0x50 && header[2] == 0x44 && header[3] == 0x46; // %PDF
            boolean isZip = header[0] == 0x50 && header[1] == 0x4B && header[2] == 0x03 && header[3] == 0x04; // PK.. (docx/xlsx)
            boolean isOle = (header[0] & 0xFF) == 0xD0 && (header[1] & 0xFF) == 0xCF && (header[2] & 0xFF) == 0x11 && (header[3] & 0xFF) == 0xE0; // OLE Binary (doc/xls)

            String diskName = file.getFileName().toString().toLowerCase();
            String ext = "";
            int lastDot = diskName.lastIndexOf('.');
            if (lastDot > 0) {
                ext = diskName.substring(lastDot);
            }

            String contentType = "application/octet-stream";

            if (isPdf || ext.endsWith(".pdf")) {
                ext = ".pdf";
                contentType = MediaType.APPLICATION_PDF_VALUE;
            } else if (isOle) {
                if (ext.contains("xls")) {
                    ext = ".xls";
                    contentType = "application/vnd.ms-excel";
                } else {
                    ext = ".doc";
                    contentType = "application/msword";
                }
            } else if (isZip || ext.endsWith(".docx") || ext.endsWith(".xlsx")) {
                if (ext.contains("xls")) {
                    ext = ".xlsx";
                    contentType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                } else {
                    ext = ".docx";
                    contentType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
                }
            }

            try {
                historialService.registrarHistorial(id, "DESCARGA", "Archivo descargado o visualizado", usuario);
            } catch (Exception ignored) {}

            String codigoPrefix = (doc.getCodigo() != null && !doc.getCodigo().isBlank() && !"--".equals(doc.getCodigo().trim())) 
                    ? doc.getCodigo().trim() + " - " : "";
            String docNombre = doc.getNombre() != null && !doc.getNombre().isBlank() ? doc.getNombre().trim() : "documento";
            String displayFilename = codigoPrefix + docNombre + ext;
            String safeFilename = displayFilename.replaceAll("[\\\\/:*?\"<>|]", "_");
            
            // Generate clean ASCII filename for RFC header compatibility with Tomcat
            String asciiFilename = java.text.Normalizer.normalize(safeFilename, java.text.Normalizer.Form.NFD)
                    .replaceAll("[^\\p{ASCII}]", "")
                    .replaceAll("[^a-zA-Z0-9._ -]", "_")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (asciiFilename.isBlank()) asciiFilename = "documento" + ext;

            String encodedFilename = java.net.URLEncoder.encode(safeFilename, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");

            String disposition = ("pdf".equalsIgnoreCase(tipo) || ext.endsWith(".pdf")) ? "inline" : "attachment";

            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition + "; filename=\"" + asciiFilename + "\"; filename*=UTF-8''" + encodedFilename)
                    .header(HttpHeaders.CONTENT_TYPE, contentType)
                    .body(resource);
        } catch (Exception e) {
            log.error("Error al descargar documento id {}: {}", id, e.getMessage(), e);
            return ResponseEntity.status(404).body(new StructureResponses<>("ERROR", "No se pudo acceder al archivo físico del documento: " + e.getMessage(), null));
        }
    }


    private Path buscarArchivoFisico(String nombreArchivo, String subcarpeta) {
        if (nombreArchivo == null || nombreArchivo.trim().isEmpty() || "SIN_ARCHIVO".equalsIgnoreCase(nombreArchivo.trim())) return null;

        String cleanedName = nombreArchivo.trim().replace("\\", "/");
        if (cleanedName.startsWith("/")) cleanedName = cleanedName.substring(1);
        String strippedName = cleanedName.startsWith("data/") ? cleanedName.substring(5) : cleanedName;
        String baseName = Paths.get(cleanedName).getFileName().toString();

        // 1. Probar rutas directas exactas PRIMERO (garantiza servir el archivo exacto sin colisiones)
        try {
            Path directPath = root.resolve(cleanedName).normalize();
            if (Files.exists(directPath) && Files.isRegularFile(directPath)) return directPath;

            Path plainPath = root.resolve(strippedName).normalize();
            if (Files.exists(plainPath) && Files.isRegularFile(plainPath)) return plainPath;

            Path dockerPath = Paths.get("/app/uploads").resolve(cleanedName).normalize();
            if (Files.exists(dockerPath) && Files.isRegularFile(dockerPath)) return dockerPath;

            Path dockerPlain = Paths.get("/app/uploads").resolve(strippedName).normalize();
            if (Files.exists(dockerPlain) && Files.isRegularFile(dockerPlain)) return dockerPlain;

            Path dockerDataPath = Paths.get("/app/uploads/data").resolve(strippedName).normalize();
            if (Files.exists(dockerDataPath) && Files.isRegularFile(dockerDataPath)) return dockerDataPath;

            Path absPath = Paths.get(cleanedName);
            if (Files.exists(absPath) && Files.isRegularFile(absPath)) return absPath;
        } catch (Exception ignored) {}

        // 2. Probar via FileLocatorService (rutas reales indexadas del sistema Linux)
        Path fromService = fileLocator.buscarArchivo(cleanedName);
        if (fromService != null && Files.exists(fromService) && Files.isReadable(fromService)) return fromService;

        fromService = fileLocator.buscarArchivo(strippedName);
        if (fromService != null && Files.exists(fromService) && Files.isReadable(fromService)) return fromService;

        fromService = fileLocator.buscarArchivo(baseName);
        if (fromService != null && Files.exists(fromService) && Files.isReadable(fromService)) return fromService;

        try {
            // 3. Probar subcarpetas directas (incluyendo subcarpeta /documentos/)
            Path docSubfolderPath = root.resolve("documentos").resolve(baseName).normalize();
            if (Files.exists(docSubfolderPath) && Files.isRegularFile(docSubfolderPath)) return docSubfolderPath;

            Path dataPath = root.resolve("data/" + strippedName).normalize();
            if (Files.exists(dataPath) && Files.isRegularFile(dataPath)) return dataPath;
        } catch (Exception ignored) {}

        try {
            // 3. Probar como rutas absolutas (incluyendo /app/uploads/documentos/)
            Path absPath = Paths.get(cleanedName);
            if (Files.exists(absPath) && Files.isRegularFile(absPath)) return absPath;

            Path absDocPath = Paths.get("/app/uploads/documentos/" + baseName);
            if (Files.exists(absDocPath) && Files.isRegularFile(absDocPath)) return absDocPath;

            Path absDataPath = Paths.get("/app/uploads/data/" + strippedName);
            if (Files.exists(absDataPath) && Files.isRegularFile(absDataPath)) return absDataPath;

            Path absPlainPath = Paths.get("/app/uploads/" + strippedName);
            if (Files.exists(absPlainPath) && Files.isRegularFile(absPlainPath)) return absPlainPath;
        } catch (Exception ignored) {}

        // 4. Probar subcarpetas conocidas (Restaurado para resolver 100% de archivos Kawak)
        String[] carpetasExtendidas = {
            "files/Formatos/1", 
            "files/Documentos/1", 
            "files/Externos/1", 
            "documentos/1",
            "documentos", 
            "files/Formatos", 
            "files/Documentos", 
            "files/Externos", 
            "files/Internos", 
            "soportes/otros_soportes", 
            "soportes/sin_clasificar", 
            "certificados", 
            "fotos", 
            "soportes"
        };
        for (String dir : carpetasExtendidas) {
            Path path = root.resolve(dir).resolve(baseName).normalize();
            if (Files.exists(path) && Files.isRegularFile(path)) return path;

            Path dockerPath = Paths.get("/app/uploads").resolve(dir).resolve(baseName).normalize();
            if (Files.exists(dockerPath) && Files.isRegularFile(dockerPath)) return dockerPath;

            Path dockerDataPath = Paths.get("/app/uploads/data").resolve(dir).resolve(baseName).normalize();
            if (Files.exists(dockerDataPath) && Files.isRegularFile(dockerDataPath)) return dockerDataPath;
        }

        return null;
    }

    private String generarCodigo(String proceso, String tipo) {
        String abrevProceso = abreviarProceso(proceso);
        String abrevTipo = abreviarTipo(tipo);
        String prefix = abrevProceso + "-" + abrevTipo + "-";
        
        List<String> codigosExistentes = repository.findCodigosByPrefix(prefix);
        long maxNum = 0;
        int maxDigits = 2;
        if (codigosExistentes != null) {
            for (String c : codigosExistentes) {
                if (c != null && !c.isBlank()) {
                    String clean = c.trim();
                    int lastDash = clean.lastIndexOf('-');
                    if (lastDash != -1 && lastDash < clean.length() - 1) {
                        try {
                            String numPart = clean.substring(lastDash + 1).trim();
                            long num = Long.parseLong(numPart);
                            if (num > maxNum) maxNum = num;
                            if (numPart.length() > maxDigits) maxDigits = numPart.length();
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
        }
        long nextNum = maxNum + 1;
        String formattedNum = String.format("%0" + Math.max(2, maxDigits) + "d", nextNum);
        return prefix + formattedNum;
    }

    private String abreviarProceso(String proceso) {
        if (proceso == null || proceso.isBlank()) return "DOC";
        String pUpper = proceso.trim().toUpperCase()
                .replace("Á", "A").replace("É", "E").replace("Í", "I").replace("Ó", "O").replace("Ú", "U");

        if (pUpper.contains("SALUD PUBLICA")) return "PSP";
        if (pUpper.contains("SEGURIDAD DEL PACIENTE")) return "PGSP";
        if (pUpper.contains("SEGURIDAD Y SALUD")) return "PSST";
        if (pUpper.contains("TALENTO HUMANO")) return "PTH";
        if (pUpper.contains("SIAU")) return "PSIAU";
        if (pUpper.contains("CALIDAD") || pUpper.contains("PAMEC")) return "PGC";
        if (pUpper.contains("FINANCIERA")) return "PGF";
        if (pUpper.contains("INFRAESTRUCTURA")) return "PIT";
        if (pUpper.contains("FACTURACION")) return "PGFA";
        if (pUpper.contains("CUENTAS MEDICAS")) return "PGCME";
        if (pUpper.contains("COMERCIAL") || pUpper.contains("MERCADEO")) return "PGCM";
        if (pUpper.contains("ESTRATEGIC")) return "PGE";
        if (pUpper.contains("HUMANIZAC")) return "PGH";
        if (pUpper.contains("INTERNACION") || pUpper.contains("DOMICILIARI")) return "PADCE";
        if (pUpper.contains("CONSULTA EXTERNA")) return "PCE";
        if (pUpper.contains("MEDICINA GENERAL")) return "PMG";
        if (pUpper.contains("ENFERMERIA")) return "PE";
        if (pUpper.contains("ADMISIONES")) return "PAD";
        if (pUpper.contains("PSICOLOGIA")) return "PPS";
        if (pUpper.contains("NUTRICION")) return "PN";
        if (pUpper.contains("TRABAJO SOCIAL")) return "PTS";
        if (pUpper.contains("VACUNACION")) return "PVA";
        if (pUpper.contains("MEDICINA ESPECIALIZADA")) return "PME";
        if (pUpper.contains("APOYO DIAGNOSTICO") || pUpper.contains("APOYO DIAGNOST")) return "PGADT";
        if (pUpper.contains("FISIOTERAPIA")) return "PFT";
        if (pUpper.contains("TERAPIA OCUPACIONAL")) return "PTO";
        if (pUpper.contains("FONOAUDIOLOGIA")) return "PFO";
        if (pUpper.contains("FARMACEUTIC")) return "PSF";
        if (pUpper.contains("DOCENCIA") || pUpper.contains("INVESTIGAC")) return "PGDI";
        if (pUpper.contains("ODONTOLOGIA")) return "PO";
        if (pUpper.contains("PEDIATRIA")) return "PPE";
        if (pUpper.contains("MEDICINA INTERNA")) return "PMI";
        if (pUpper.contains("ORTOPEDIA")) return "POR";
        if (pUpper.contains("MEDICINA FISICA") || pUpper.contains("REHABILITAC")) return "PFI";
        if (pUpper.contains("MEDICINA DEL TRABAJO") || pUpper.contains("MEDICINA LABORAL")) return "PMTL";
        if (pUpper.contains("TECNOLOGIA") || pUpper.contains("SISTEMAS")) return "PTSI";
        if (pUpper.contains("ARCHIVO")) return "PGA";
        if (pUpper.contains("COMUNICAC")) return "PGCOM";
        if (pUpper.contains("COMPRAS")) return "PCO";
        if (pUpper.contains("EDUCACION CONTINUA")) return "PGEC";
        if (pUpper.contains("MEJORA CONTINUA") || pUpper.contains("ACREDITAC")) return "PGMA";

        String[] palabras = pUpper.split("[\\s]+");
        StringBuilder sb = new StringBuilder();
        if (!pUpper.startsWith("P")) sb.append("P");
        for (String p : palabras) {
            if (p.equalsIgnoreCase("DE") || p.equalsIgnoreCase("Y") || p.equalsIgnoreCase("E") || p.equalsIgnoreCase("EN") || p.equalsIgnoreCase("DEL")) continue;
            if (!p.isEmpty()) sb.append(p.charAt(0));
        }
        String siglas = sb.toString();
        return siglas.length() > 6 ? siglas.substring(0, 6) : siglas;
    }

    String abreviarTipo(String tipo) {
        if (tipo == null || tipo.isBlank()) return "DOC";
        String t = normalizarTexto(tipo);

        // Prioridad 1: consultar tabla tipos_documento (BD como fuente de verdad)
        List<TipoDocumento> catalogo = null;
        try {
            if (tipoDocumentoRepository != null) {
                catalogo = tipoDocumentoRepository.findAll();
            }
        } catch (Exception e) {
            log.warn("No se pudo consultar tipos_documento para abreviar '{}': {}", tipo, e.getMessage());
        }

        if (catalogo != null) {
            for (TipoDocumento td : catalogo) {
                if (td != null && td.getNombre() != null && td.getPrefijo() != null && !td.getPrefijo().isBlank()) {
                    if (normalizarTexto(td.getNombre()).equals(t)) {
                        return td.getPrefijo().trim().toUpperCase(java.util.Locale.ROOT);
                    }
                }
            }
        }

        // Prioridad 2: mapa oficial Kawak (siempre ANTES de cualquier chequeo length <= 4)
        String oficial = switch (t) {
            case "FORMATO"          -> "FO";
            case "REGISTRO"         -> "RE";
            case "AFICHE"           -> "AF";
            case "ANEXO"            -> "ANEXO";
            case "CARACTERIZACION"  -> "CAR";
            case "FOLLETO"          -> "FLL";
            case "GUIA"             -> "GU";
            case "INDICADOR"        -> "IND";
            case "INSTRUCTIVO"      -> "INS";
            case "MANUAL"           -> "MA";
            case "PLAN"             -> "PL";
            case "POLITICA"         -> "PO";
            case "PROCEDIMIENTO"    -> "PR";
            case "PROGRAMA"         -> "PG";
            case "PROTOCOLO"        -> "PT";
            case "REGLAMENTO"       -> "RG";
            case "TEST"             -> "TS";
            case "ESCALA"           -> "ES";
            case "TABLA MEDICA"     -> "TA";
            case "CARTILLA"         -> "CART";
            case "INFORME"          -> "IF";
            case "ACTA"             -> "AC";
            case "RESOLUCION"       -> "RS";
            case "CIRCULAR"         -> "CI";
            case "DOCUMENTO"        -> "DOC";
            default                 -> null;
        };
        if (oficial != null) return oficial;

        // Prioridad 3: si el parámetro ya coincide con un prefijo existente en tipos_documento
        if (catalogo != null) {
            for (TipoDocumento td : catalogo) {
                if (td != null && td.getPrefijo() != null && !td.getPrefijo().isBlank()) {
                    String pref = td.getPrefijo().trim().toUpperCase(java.util.Locale.ROOT);
                    if (pref.equals(t)) {
                        return pref;
                    }
                }
            }
        }

        // Prioridad 4: fallback final (solo si no coincidió con BD ni mapa Kawak)
        if (t.length() <= 4 && t.matches("^[A-Z]+$")) return t;
        String consonants = t.replaceAll("[AEIOU ]", "");
        return consonants.length() >= 2 ? consonants.substring(0, Math.min(3, consonants.length())) : "DOC";
    }

    private String normalizarTexto(String raw) {
        if (raw == null) return "";
        String nfd = java.text.Normalizer.normalize(raw.trim(), java.text.Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replaceAll("\\s+", " ")
                .toUpperCase(java.util.Locale.ROOT);
    }

    private boolean isInvalidPath(String path) {
        if (path == null || path.trim().isEmpty()) return true;
        String p = path.trim().toUpperCase();
        return p.equals("SIN_ARCHIVO") || p.equals("KAWAK") || p.equals("NONE") || p.equals("NULL");
    }
}