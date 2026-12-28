package com.clinova.service;

import com.clinova.entity.*;
import com.clinova.repository.*;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReclutamientoService {

    public static final String NOMBRE_PLANTILLA_ENTREVISTA = "CITACION_ENTREVISTA";
    public static final String VERSION_POLITICA_DATOS = "LEY1581-V1-2026";
    private static final long MAX_PDF_BYTES = 5L * 1024L * 1024L; // 5 MB
    private static final int RATE_LIMIT_MAX_REQUESTS = 5;
    private static final long RATE_LIMIT_WINDOW_MS = 15L * 60L * 1000L; // 15 min
    private static final Pattern LINKEDIN_PATTERN = Pattern.compile("^https://([a-z]{2,3}\\.|www\\.)?linkedin\\.com/.*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final VacanteRepository vacanteRepository;
    private final PostulacionRepository postulacionRepository;
    private final VacanteAuditoriaRepository auditoriaRepository;
    private final CargoRepository cargoRepository;
    private final SedeRepository sedeRepository;
    private final PlantillaCorreoRepository plantillaCorreoRepository;
    private final EmailService emailService;

    @Value("${uploads.root-path:uploads}")
    private String uploadsRootPath;

    private Path privateStorageRoot;
    private final ConcurrentHashMap<String, Deque<Long>> rateLimitByIp = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        this.privateStorageRoot = Paths.get(uploadsRootPath)
                .toAbsolutePath()
                .normalize()
                .resolve(".reclutamiento_privado");
        try {
            Files.createDirectories(this.privateStorageRoot);
        } catch (IOException e) {
            log.warn("No se pudo inicializar carpeta privada de reclutamiento {}: {}", this.privateStorageRoot, e.getMessage());
        }
        asegurarPlantillaEntrevistaPorDefecto();
    }

    private void asegurarPlantillaEntrevistaPorDefecto() {
        try {
            if (plantillaCorreoRepository.findByNombreIgnoreCase(NOMBRE_PLANTILLA_ENTREVISTA).isEmpty()) {
                PlantillaCorreo plantilla = PlantillaCorreo.builder()
                        .nombre(NOMBRE_PLANTILLA_ENTREVISTA)
                        .asunto("Citación a Entrevista — Vacante: {vacante} | IPS Clinical House")
                        .cuerpo(
                                "Cordial saludo, {nombre_aspirante}:\n\n" +
                                "Desde el área de Talento Humano de IPS Clinical House nos complace informarte que tu perfil ha sido preseleccionado (APTO) para continuar en el proceso de selección de la vacante {vacante}.\n\n" +
                                "Detalles de tu entrevista:\n" +
                                "• Fecha: {fecha_entrevista}\n" +
                                "• Hora: {hora_entrevista}\n" +
                                "• Modalidad: {modalidad}\n" +
                                "• Lugar / Enlace: {lugar_o_enlace}\n" +
                                "• Sede: {sede}\n\n" +
                                "Observaciones adicionales:\n" +
                                "{observaciones}\n\n" +
                                "Por favor confirma tu asistencia respondiendo a este correo. ¡Te deseamos muchos éxitos!\n\n" +
                                "Atentamente,\n" +
                                "Talento Humano — IPS Clinical House"
                        )
                        .build();
                plantillaCorreoRepository.save(plantilla);
                log.info("Plantilla de correo '{}' creada automáticamente.", NOMBRE_PLANTILLA_ENTREVISTA);
            }
        } catch (Exception e) {
            log.warn("No se pudo validar/crear plantilla '{}': {}", NOMBRE_PLANTILLA_ENTREVISTA, e.getMessage());
        }
    }

    public PlantillaCorreo obtenerPlantillaEntrevista() {
        asegurarPlantillaEntrevistaPorDefecto();
        return plantillaCorreoRepository.findByNombreIgnoreCase(NOMBRE_PLANTILLA_ENTREVISTA).orElse(null);
    }

    // ==================== PORTAL PÚBLICO ====================

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarVacantesPublicas() {
        List<Vacante> abiertas = vacanteRepository.findByEstadoOrderByFechaCreacionDesc("ABIERTA");
        List<Map<String, Object>> result = new ArrayList<>();
        LocalDate hoy = LocalDate.now();
        for (Vacante v : abiertas) {
            if (v.getFechaCierreEstimada() != null && v.getFechaCierreEstimada().isBefore(hoy)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", v.getId());
            item.put("codigo", v.getCodigo());
            item.put("titulo", v.getTitulo());
            item.put("cargoNombre", v.getCargo() != null ? v.getCargo().getNombre() : null);
            item.put("sedeNombre", v.getSede() != null ? v.getSede().getNombre() : null);
            item.put("tipoContrato", v.getTipoContrato());
            item.put("modalidad", v.getModalidad());
            item.put("numeroCupos", v.getNumeroCupos());
            item.put("descripcion", v.getDescripcion());
            item.put("requisitos", v.getRequisitos());
            item.put("fechaCierreEstimada", v.getFechaCierreEstimada());
            result.add(item);
        }
        return result;
    }

    public void validarRateLimit(String ip) {
        String key = (ip == null || ip.isBlank()) ? "unknown" : ip.trim();
        long now = System.currentTimeMillis();
        Deque<Long> timestamps = rateLimitByIp.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && (now - timestamps.peekFirst()) > RATE_LIMIT_WINDOW_MS) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= RATE_LIMIT_MAX_REQUESTS) {
                throw new IllegalStateException("Has superado el límite de postulaciones temporales desde esta red. Intenta nuevamente en 15 minutos.");
            }
            timestamps.addLast(now);
        }
    }

    @Transactional
    public Map<String, Object> registrarPostulacionPublica(
            Long vacanteId,
            String tipoDocumento,
            String numeroDocumento,
            String nombres,
            String apellidos,
            String correo,
            String telefono,
            String ciudad,
            String profesionPerfil,
            String urlLinkedin,
            Boolean autorizacionDatos,
            String honeypot,
            MultipartFile archivoPdf,
            String clientIp
    ) {
        // 1. Anti-bot honeypot
        if (honeypot != null && !honeypot.trim().isEmpty()) {
            throw new IllegalArgumentException("Solicitud rechazada por validación anti-spam.");
        }

        // 2. Rate limit por IP
        validarRateLimit(clientIp);

        // 3. Validaciones de campos obligatorios y Habeas Data (Ley 1581)
        if (vacanteId == null) throw new IllegalArgumentException("Debe seleccionar una vacante.");
        if (!Boolean.TRUE.equals(autorizacionDatos)) {
            throw new IllegalArgumentException("Debe aceptar la autorización de tratamiento de datos personales (Ley 1581 de 2012).");
        }
        if (isBlank(numeroDocumento) || isBlank(nombres) || isBlank(apellidos) || isBlank(correo) || isBlank(telefono)) {
            throw new IllegalArgumentException("Todos los campos obligatorios deben estar diligenciados.");
        }

        String docLimpio = numeroDocumento.trim().replaceAll("[^0-9A-Za-z-]", "");
        String correoLimpio = correo.trim().toLowerCase();
        if (docLimpio.length() < 4 || docLimpio.length() > 25) {
            throw new IllegalArgumentException("Número de documento inválido.");
        }
        if (!EMAIL_PATTERN.matcher(correoLimpio).matches()) {
            throw new IllegalArgumentException("Correo electrónico inválido.");
        }

        String linkedinLimpio = null;
        if (!isBlank(urlLinkedin)) {
            linkedinLimpio = urlLinkedin.trim();
            if (!linkedinLimpio.toLowerCase().startsWith("https://")) {
                linkedinLimpio = "https://" + linkedinLimpio.replaceFirst("(?i)^http://", "");
            }
            if (!LINKEDIN_PATTERN.matcher(linkedinLimpio).matches()) {
                throw new IllegalArgumentException("El enlace de LinkedIn debe ser una URL válida de linkedin.com.");
            }
        }

        // 4. Verificar que la vacante exista y esté ABIERTA
        Vacante vacante = vacanteRepository.findById(vacanteId)
                .orElseThrow(() -> new IllegalArgumentException("La vacante seleccionada no existe."));
        if (!"ABIERTA".equalsIgnoreCase(vacante.getEstado())) {
            throw new IllegalArgumentException("La vacante seleccionada ya no está recibiendo postulaciones.");
        }

        // 5. Anti-duplicados por vacante
        if (postulacionRepository.existsByVacante_IdAndNumeroDocumentoIgnoreCase(vacanteId, docLimpio)
                || postulacionRepository.existsByVacante_IdAndCorreoIgnoreCase(vacanteId, correoLimpio)) {
            throw new IllegalArgumentException("Ya existe una postulación registrada con tu documento o correo para esta vacante.");
        }

        // 6. Validación estricta del archivo PDF (tamaño + Magic Bytes %PDF-)
        if (archivoPdf == null || archivoPdf.isEmpty()) {
            throw new IllegalArgumentException("Debe adjuntar su Hoja de Vida en formato PDF.");
        }
        if (archivoPdf.getSize() > MAX_PDF_BYTES) {
            throw new IllegalArgumentException("La Hoja de Vida no debe superar los 5 MB.");
        }
        byte[] pdfBytes;
        try {
            pdfBytes = archivoPdf.getBytes();
        } catch (IOException e) {
            throw new RuntimeException("No se pudo leer el archivo adjunto.");
        }
        if (!esPdfValido(pdfBytes)) {
            throw new IllegalArgumentException("El archivo adjunto no corresponde a un documento PDF válido.");
        }

        // 7. Almacenamiento seguro privado (UUID, sin Path Traversal, fuera del /uploads público)
        String sha256 = calcularSha256(pdfBytes);
        String nombreOriginal = sanitizarNombreArchivo(archivoPdf.getOriginalFilename());
        String uuidFile = UUID.randomUUID().toString().replace("-", "") + ".pdf";
        Path carpetaVacante = privateStorageRoot.resolve("vacante_" + vacanteId).normalize();
        Path destino = carpetaVacante.resolve(uuidFile).normalize();
        if (!destino.startsWith(privateStorageRoot)) {
            throw new SecurityException("Ruta de almacenamiento inválida.");
        }
        try {
            Files.createDirectories(carpetaVacante);
            Files.write(destino, pdfBytes);
        } catch (IOException e) {
            throw new RuntimeException("Error al almacenar el documento PDF de forma segura.", e);
        }

        String codigoRadicado = "POST-" + LocalDate.now().getYear() + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        Postulacion postulacion = Postulacion.builder()
                .vacante(vacante)
                .codigoRadicado(codigoRadicado)
                .tipoDocumento(isBlank(tipoDocumento) ? "CC" : tipoDocumento.trim().toUpperCase())
                .numeroDocumento(docLimpio)
                .nombres(nombres.trim().toUpperCase())
                .apellidos(apellidos.trim().toUpperCase())
                .correo(correoLimpio)
                .telefono(telefono.trim())
                .ciudad(!isBlank(ciudad) ? ciudad.trim().toUpperCase() : null)
                .profesionPerfil(!isBlank(profesionPerfil) ? profesionPerfil.trim() : null)
                .urlLinkedin(linkedinLimpio)
                .nombreArchivoHv(nombreOriginal)
                .rutaArchivoPrivado("vacante_" + vacanteId + "/" + uuidFile)
                .tamanoArchivo((long) pdfBytes.length)
                .sha256Archivo(sha256)
                .estado("POSTULADO")
                .autorizacionDatos(true)
                .versionPoliticaDatos(VERSION_POLITICA_DATOS)
                .ipPostulacion(clientIp)
                .build();

        Postulacion guardada = postulacionRepository.save(postulacion);
        registrarAuditoria(vacante.getId(), guardada.getId(), "NUEVA_POSTULACION",
                "Postulación recibida con radicado " + codigoRadicado, "PORTAL_PUBLICO");

        // Correo de confirmación de recepción (no bloquea ni falla la postulación)
        enviarConfirmacionRecepcionSegura(guardada, vacante);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("status", "OK");
        resp.put("codigoRadicado", guardada.getCodigoRadicado());
        resp.put("vacante", vacante.getTitulo());
        resp.put("fechaPostulacion", guardada.getFechaPostulacion());
        resp.put("message", "Tu postulación fue registrada exitosamente.");
        return resp;
    }

    private void enviarConfirmacionRecepcionSegura(Postulacion p, Vacante v) {
        try {
            String nombre = (p.getNombres() + " " + p.getApellidos()).trim();
            String html = construirHtmlCorreoInstitucional(
                    "Postulación Recibida",
                    "<p>Cordial saludo, <strong>" + escaparHtml(nombre) + "</strong>:</p>"
                            + "<p>Hemos recibido correctamente tu hoja de vida para la vacante <strong>" + escaparHtml(v.getTitulo()) + "</strong>.</p>"
                            + "<p>Nuestro equipo de Talento Humano revisará tu perfil y, en caso de avanzar a entrevista, nos comunicaremos contigo a este mismo correo electrónico.</p>"
                            + "<p style='margin-top:20px;'>Atentamente,<br/><strong>Talento Humano — IPS Clinical House</strong></p>"
            );
            emailService.enviarCorreoHtml(p.getCorreo(), "Confirmación de postulación — IPS Clinical House", html);
        } catch (Exception e) {
            log.warn("No se pudo enviar correo de confirmación a {}: {}", p.getCorreo(), e.getMessage());
        }
    }

    // ==================== GESTIÓN DE VACANTES (INTERNO) ====================

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarTodasLasVacantes() {
        List<Vacante> lista = vacanteRepository.findAllByOrderByFechaCreacionDesc();
        List<Map<String, Object>> res = new ArrayList<>();
        for (Vacante v : lista) {
            res.add(mapearVacanteConContadores(v));
        }
        return res;
    }

    @Transactional
    public Map<String, Object> crearVacante(Map<String, Object> payload, Usuario actor) {
        String titulo = str(payload.get("titulo"));
        if (isBlank(titulo)) {
            throw new IllegalArgumentException("El título de la vacante es obligatorio.");
        }

        Cargo cargo = null;
        if (payload.get("cargoId") != null && !str(payload.get("cargoId")).isBlank()) {
            Long cargoId = Long.valueOf(str(payload.get("cargoId")));
            cargo = cargoRepository.findById(cargoId).orElse(null);
        }

        Sede sede = null;
        if (payload.get("sedeId") != null && !str(payload.get("sedeId")).isBlank()) {
            Long sedeId = Long.valueOf(str(payload.get("sedeId")));
            sede = sedeRepository.findById(sedeId).orElse(null);
        }

        int cupos = 1;
        if (payload.get("numeroCupos") != null && !str(payload.get("numeroCupos")).isBlank()) {
            cupos = Math.max(1, Integer.parseInt(str(payload.get("numeroCupos"))));
        }

        LocalDate fechaCierreEst = parseDate(str(payload.get("fechaCierreEstimada")));
        String codigo = "VAC-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 5).toUpperCase();

        Vacante vacante = Vacante.builder()
                .codigo(codigo)
                .titulo(titulo.trim())
                .cargo(cargo)
                .sede(sede)
                .tipoContrato(strOrNull(payload.get("tipoContrato")))
                .modalidad(strOrDefault(payload.get("modalidad"), "PRESENCIAL").toUpperCase())
                .numeroCupos(cupos)
                .descripcion(strOrNull(payload.get("descripcion")))
                .requisitos(strOrNull(payload.get("requisitos")))
                .estado(strOrDefault(payload.get("estado"), "ABIERTA").toUpperCase())
                .fechaApertura(LocalDate.now())
                .fechaCierreEstimada(fechaCierreEst)
                .creadoPor(actor != null ? actor.getUsername() : "ADMIN")
                .build();

        Vacante guardada = vacanteRepository.save(vacante);
        registrarAuditoria(guardada.getId(), null, "CREAR_VACANTE",
                "Vacante creada: " + guardada.getTitulo() + " (" + guardada.getCodigo() + ")",
                actor != null ? actor.getUsername() : "ADMIN");
        return mapearVacanteConContadores(guardada);
    }

    @Transactional
    public Map<String, Object> actualizarVacante(Long id, Map<String, Object> payload, Usuario actor) {
        Vacante vacante = vacanteRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Vacante no encontrada."));

        if (payload.containsKey("titulo") && !isBlank(str(payload.get("titulo")))) {
            vacante.setTitulo(str(payload.get("titulo")).trim());
        }
        if (payload.containsKey("cargoId")) {
            String cid = str(payload.get("cargoId"));
            vacante.setCargo(!isBlank(cid) ? cargoRepository.findById(Long.valueOf(cid)).orElse(null) : null);
        }
        if (payload.containsKey("sedeId")) {
            String sid = str(payload.get("sedeId"));
            vacante.setSede(!isBlank(sid) ? sedeRepository.findById(Long.valueOf(sid)).orElse(null) : null);
        }
        if (payload.containsKey("tipoContrato")) vacante.setTipoContrato(strOrNull(payload.get("tipoContrato")));
        if (payload.containsKey("modalidad")) vacante.setModalidad(strOrDefault(payload.get("modalidad"), "PRESENCIAL").toUpperCase());
        if (payload.containsKey("numeroCupos") && !isBlank(str(payload.get("numeroCupos")))) {
            vacante.setNumeroCupos(Math.max(1, Integer.parseInt(str(payload.get("numeroCupos")))));
        }
        if (payload.containsKey("descripcion")) vacante.setDescripcion(strOrNull(payload.get("descripcion")));
        if (payload.containsKey("requisitos")) vacante.setRequisitos(strOrNull(payload.get("requisitos")));
        if (payload.containsKey("fechaCierreEstimada")) vacante.setFechaCierreEstimada(parseDate(str(payload.get("fechaCierreEstimada"))));
        if (payload.containsKey("estado") && !isBlank(str(payload.get("estado")))) {
            String nuevoEstado = str(payload.get("estado")).trim().toUpperCase();
            vacante.setEstado(nuevoEstado);
            if ("CERRADA".equals(nuevoEstado) && vacante.getFechaCierreReal() == null) {
                vacante.setFechaCierreReal(LocalDateTime.now());
            }
        }

        Vacante guardada = vacanteRepository.save(vacante);
        registrarAuditoria(guardada.getId(), null, "EDITAR_VACANTE",
                "Vacante actualizada (" + guardada.getEstado() + ")",
                actor != null ? actor.getUsername() : "ADMIN");
        return mapearVacanteConContadores(guardada);
    }

    @Transactional
    public Map<String, Object> cerrarVacanteYEnviarAlBanco(Long vacanteId, Usuario actor) {
        Vacante vacante = vacanteRepository.findById(vacanteId)
                .orElseThrow(() -> new IllegalArgumentException("Vacante no encontrada."));
        String usuarioNombre = actor != null ? actor.getUsername() : "ADMIN";
        int movidosAlBanco = ejecutarCierreYTrasladoABanco(vacante, usuarioNombre);
        Map<String, Object> res = mapearVacanteConContadores(vacante);
        res.put("movidosAlBanco", movidosAlBanco);
        return res;
    }

    private int ejecutarCierreYTrasladoABanco(Vacante vacante, String usuarioNombre) {
        vacante.setEstado("CERRADA");
        vacante.setFechaCierreReal(LocalDateTime.now());
        vacanteRepository.save(vacante);

        List<Postulacion> activos = postulacionRepository.findByVacante_IdOrderByFechaPostulacionDesc(vacante.getId());
        int movidos = 0;
        for (Postulacion p : activos) {
            if ("POSTULADO".equalsIgnoreCase(p.getEstado()) || "APTO".equalsIgnoreCase(p.getEstado())) {
                p.setEstado("EN_BANCO");
                p.setActualizadoPor(usuarioNombre);
                postulacionRepository.save(p);
                movidos++;
            }
        }

        registrarAuditoria(vacante.getId(), null, "CIERRE_VACANTE",
                "Vacante cerrada. " + movidos + " aspirante(s) trasladados automáticamente al Banco de Hojas de Vida.",
                usuarioNombre);
        return movidos;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarPostulantesPorVacante(Long vacanteId) {
        List<Postulacion> lista = postulacionRepository.findByVacante_IdOrderByFechaPostulacionDesc(vacanteId);
        List<Map<String, Object>> res = new ArrayList<>();
        for (Postulacion p : lista) {
            res.add(mapearPostulacion(p));
        }
        return res;
    }

    @Transactional
    public Map<String, Object> actualizarEstadoPostulante(Long postulacionId, Map<String, Object> body, Usuario actor) {
        Postulacion postulacion = postulacionRepository.findByIdWithVacante(postulacionId)
                .orElseThrow(() -> new IllegalArgumentException("Postulación no encontrada."));
        Vacante vacante = postulacion.getVacante();
        String usuarioNombre = actor != null ? actor.getUsername() : "ADMIN";
        String nuevoEstado = str(body.get("estado")).trim().toUpperCase();

        if (isBlank(nuevoEstado)) {
            throw new IllegalArgumentException("Debe indicar el nuevo estado del aspirante.");
        }

        // CASO 1: NO_APTO -> Descarte y purga física definitiva (BD + PDF) con auditoría ANONIMIZADA
        if ("NO_APTO".equals(nuevoEstado)) {
            eliminarArchivoFisicoSilencioso(postulacion.getRutaArchivoPrivado());
            Long vId = vacante.getId();
            postulacionRepository.delete(postulacion);
            registrarAuditoria(vId, null, "DESCARTE_NO_APTO",
                    "Aspirante marcado como NO APTO: registro y archivo PDF eliminados definitivamente (Ley 1581).",
                    usuarioNombre);

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("status", "OK");
            resp.put("eliminado", true);
            resp.put("vacanteCerrada", false);
            resp.put("message", "Aspirante marcado como NO APTO. Sus datos y hoja de vida fueron eliminados definitivamente.");
            return resp;
        }

        // CASO 2: APTO -> Programación de entrevista + envío de correo con plantilla
        if ("APTO".equals(nuevoEstado)) {
            String fechaStr = str(body.get("fechaEntrevista"));
            if (isBlank(fechaStr)) {
                throw new IllegalArgumentException("Para marcar como APTO debe asignar la fecha y hora de la entrevista.");
            }
            LocalDateTime fechaEntrevista = parseDateTime(fechaStr);
            if (fechaEntrevista == null) {
                throw new IllegalArgumentException("Formato de fecha y hora de entrevista inválido.");
            }

            String modalidad = strOrDefault(body.get("modalidadEntrevista"), "PRESENCIAL").toUpperCase();
            String lugarOEnlace = "VIRTUAL".equals(modalidad) ? null : strOrNull(body.get("lugarOEnlaceEntrevista"));
            String notas = strOrNull(body.get("notasEvaluacion"));
            boolean enviarCorreo = body.get("enviarCorreo") == null || Boolean.parseBoolean(str(body.get("enviarCorreo")));
            String asuntoCustom = strOrNull(body.get("asuntoCorreo"));
            String cuerpoCustom = strOrNull(body.get("cuerpoCorreo"));

            postulacion.setEstado("APTO");
            postulacion.setFechaEntrevista(fechaEntrevista);
            postulacion.setModalidadEntrevista(modalidad);
            postulacion.setLugarOEnlaceEntrevista(lugarOEnlace);
            postulacion.setNotasEvaluacion(notas);
            postulacion.setActualizadoPor(usuarioNombre);

            boolean correoOk = false;
            String errorCorreo = null;
            if (enviarCorreo) {
                try {
                    enviarCorreoCitacionEntrevista(postulacion, vacante, asuntoCustom, cuerpoCustom);
                    postulacion.setCorreoEntrevistaEnviado(true);
                    postulacion.setFechaEnvioCorreo(LocalDateTime.now());
                    correoOk = true;
                } catch (Exception exMail) {
                    errorCorreo = exMail.getMessage();
                    log.error("Error enviando correo de citación a {}: {}", postulacion.getCorreo(), exMail.getMessage());
                }
            }

            Postulacion guardada = postulacionRepository.save(postulacion);
            registrarAuditoria(vacante.getId(), guardada.getId(), "CAMBIO_ESTADO_APTO",
                    "Marcado APTO. Entrevista: " + fechaEntrevista + " (" + modalidad + "). Correo enviado: " + correoOk,
                    usuarioNombre);

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("status", "OK");
            resp.put("eliminado", false);
            resp.put("correoEnviado", correoOk);
            resp.put("errorCorreo", errorCorreo);
            resp.put("postulacion", mapearPostulacion(guardada));
            resp.put("message", correoOk
                    ? "Aspirante marcado como APTO y citación enviada por correo."
                    : "Aspirante marcado como APTO" + (errorCorreo != null ? " (advertencia al enviar correo: " + errorCorreo + ")" : "."));
            return resp;
        }

        // CASO 3: CONTRATADO -> Cierra vacante (cuando completa cupos o si cerrarVacante=true) y mueve los demás al Banco
        if ("CONTRATADO".equals(nuevoEstado)) {
            postulacion.setEstado("CONTRATADO");
            if (body.containsKey("notasEvaluacion")) {
                postulacion.setNotasEvaluacion(strOrNull(body.get("notasEvaluacion")));
            }
            postulacion.setActualizadoPor(usuarioNombre);
            Postulacion guardada = postulacionRepository.save(postulacion);

            registrarAuditoria(vacante.getId(), guardada.getId(), "CANDIDATO_CONTRATADO",
                    "Aspirante " + guardada.getCodigoRadicado() + " marcado como CONTRATADO.",
                    usuarioNombre);

            long contratadosActuales = postulacionRepository.countByVacante_IdAndEstado(vacante.getId(), "CONTRATADO");
            boolean forzarCierre = body.get("cerrarVacante") == null || Boolean.parseBoolean(str(body.get("cerrarVacante")));
            boolean debeCerrar = forzarCierre || contratadosActuales >= (vacante.getNumeroCupos() != null ? vacante.getNumeroCupos() : 1);

            int movidosAlBanco = 0;
            if (debeCerrar) {
                movidosAlBanco = ejecutarCierreYTrasladoABanco(vacante, usuarioNombre);
            }

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("status", "OK");
            resp.put("eliminado", false);
            resp.put("vacanteCerrada", debeCerrar);
            resp.put("movidosAlBanco", movidosAlBanco);
            resp.put("postulacion", mapearPostulacion(guardada));
            resp.put("message", debeCerrar
                    ? "Aspirante contratado. Vacante cerrada y " + movidosAlBanco + " aspirante(s) movidos al Banco de Hojas de Vida."
                    : "Aspirante marcado como CONTRATADO (" + contratadosActuales + "/" + vacante.getNumeroCupos() + " cupos).");
            return resp;
        }

        // CASO 4: POSTULADO o EN_BANCO (cambio directo)
        if ("POSTULADO".equals(nuevoEstado) || "EN_BANCO".equals(nuevoEstado)) {
            postulacion.setEstado(nuevoEstado);
            if (body.containsKey("notasEvaluacion")) {
                postulacion.setNotasEvaluacion(strOrNull(body.get("notasEvaluacion")));
            }
            postulacion.setActualizadoPor(usuarioNombre);
            Postulacion guardada = postulacionRepository.save(postulacion);
            registrarAuditoria(vacante.getId(), guardada.getId(), "CAMBIO_ESTADO",
                    "Estado cambiado a " + nuevoEstado, usuarioNombre);

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("status", "OK");
            resp.put("eliminado", false);
            resp.put("postulacion", mapearPostulacion(guardada));
            resp.put("message", "Estado actualizado a " + nuevoEstado + ".");
            return resp;
        }

        throw new IllegalArgumentException("Estado no permitido: " + nuevoEstado);
    }

    @Transactional
    public Map<String, Object> reenviarCitacionEntrevista(Long postulacionId, Map<String, Object> body, Usuario actor) {
        Postulacion postulacion = postulacionRepository.findByIdWithVacante(postulacionId)
                .orElseThrow(() -> new IllegalArgumentException("Postulación no encontrada."));
        if (postulacion.getFechaEntrevista() == null) {
            throw new IllegalArgumentException("Este aspirante no tiene una fecha de entrevista programada.");
        }
        String asuntoCustom = body != null ? strOrNull(body.get("asuntoCorreo")) : null;
        String cuerpoCustom = body != null ? strOrNull(body.get("cuerpoCorreo")) : null;
        enviarCorreoCitacionEntrevista(postulacion, postulacion.getVacante(), asuntoCustom, cuerpoCustom);
        postulacion.setCorreoEntrevistaEnviado(true);
        postulacion.setFechaEnvioCorreo(LocalDateTime.now());
        postulacionRepository.save(postulacion);
        registrarAuditoria(postulacion.getVacante().getId(), postulacion.getId(), "ENVIO_CORREO",
                "Reenvío de citación de entrevista a " + postulacion.getCodigoRadicado(),
                actor != null ? actor.getUsername() : "ADMIN");

        return Map.of("status", "OK", "message", "Correo de citación reenviado exitosamente.");
    }

    private void enviarCorreoCitacionEntrevista(Postulacion p, Vacante v, String asuntoCustom, String cuerpoCustom) {
        PlantillaCorreo plantilla = obtenerPlantillaEntrevista();
        String asuntoBase = !isBlank(asuntoCustom)
                ? asuntoCustom
                : (plantilla != null ? plantilla.getAsunto() : "Citación a Entrevista — {vacante} | IPS Clinical House");
        String cuerpoBase = !isBlank(cuerpoCustom)
                ? cuerpoCustom
                : (plantilla != null ? plantilla.getCuerpo() : "Hola {nombre_aspirante}, te citamos a entrevista el {fecha_entrevista} a las {hora_entrevista}.");

        DateTimeFormatter fmtFecha = DateTimeFormatter.ofPattern("dd/MM/yyyy");
        DateTimeFormatter fmtHora = DateTimeFormatter.ofPattern("hh:mm a", Locale.forLanguageTag("es-CO"));

        String nombreCompleto = (p.getNombres() + " " + p.getApellidos()).trim();
        String fechaFmt = p.getFechaEntrevista() != null ? p.getFechaEntrevista().format(fmtFecha) : "Por confirmar";
        String horaFmt = p.getFechaEntrevista() != null ? p.getFechaEntrevista().format(fmtHora) : "Por confirmar";
        String sedeNombre = v.getSede() != null ? v.getSede().getNombre() : "IPS Clinical House";
        String cargoNombre = v.getCargo() != null ? v.getCargo().getNombre() : v.getTitulo();
        String modalidad = p.getModalidadEntrevista() != null ? p.getModalidadEntrevista().trim().toUpperCase() : "PRESENCIAL";
        boolean esVirtual = "VIRTUAL".equals(modalidad);
        String modalidadLabel = esVirtual ? "Virtual" : "Presencial";
        String lugar = esVirtual ? "" : (!isBlank(p.getLugarOEnlaceEntrevista()) ? p.getLugarOEnlaceEntrevista() : sedeNombre);
        String obs = !isBlank(p.getNotasEvaluacion()) ? p.getNotasEvaluacion().trim() : "";

        String asuntoFinal = reemplazarVariables(asuntoBase, nombreCompleto, v.getTitulo(), cargoNombre, sedeNombre, fechaFmt, horaFmt, modalidadLabel, lugar, obs);

        String contenidoHtml;
        if (!isBlank(cuerpoCustom)) {
            String cuerpoProcesado = cuerpoCustom;
            if (esVirtual) {
                // Eliminar líneas de lugar si es virtual
                cuerpoProcesado = cuerpoProcesado.replaceAll("(?m)^.*\\{lugar_o_enlace\\}.*\\r?\\n?", "");
            }
            String cuerpoTexto = reemplazarVariables(cuerpoProcesado, nombreCompleto, v.getTitulo(), cargoNombre, sedeNombre, fechaFmt, horaFmt, modalidadLabel, lugar,
                    !isBlank(obs) ? obs : (esVirtual ? "Asegúrate de contar con buena conexión a internet." : "Presentarse 10 minutos antes con documento de identidad."));
            contenidoHtml = "<div style='font-size:14px;line-height:1.65;color:#334155;'>"
                    + escaparHtml(cuerpoTexto).replace("\n", "<br/>")
                    + "</div>";
        } else {
            String badgeBg = esVirtual ? "#e0e7ff" : "#dbeafe";
            String badgeColor = esVirtual ? "#3730a3" : "#1d4ed8";
            StringBuilder card = new StringBuilder();
            card.append("<p style='margin:0 0 14px;font-size:14px;color:#1e293b;'>Cordial saludo, <strong>")
                    .append(escaparHtml(nombreCompleto))
                    .append("</strong>:</p>");
            card.append("<p style='margin:0 0 18px;font-size:14px;line-height:1.6;color:#334155;'>")
                    .append("Desde el área de Talento Humano de <strong>IPS Clinical House</strong> nos complace informarte que tu perfil ha sido preseleccionado (<strong>APTO</strong>) para continuar en el proceso de selección de la vacante <strong>")
                    .append(escaparHtml(v.getTitulo()))
                    .append("</strong>.</p>");

            card.append("<div style='background:#f8fafc;border:1px solid #e2e8f0;border-radius:12px;padding:18px 20px;margin:0 0 18px;'>")
                    .append("<div style='font-size:11px;font-weight:700;text-transform:uppercase;letter-spacing:1px;color:#64748b;margin-bottom:12px;'>Detalles de tu entrevista</div>")
                    .append("<table style='width:100%;border-collapse:collapse;font-size:13.5px;color:#1e293b;'>")
                    .append("<tr><td style='padding:6px 0;color:#64748b;width:130px;font-weight:600;'>Fecha:</td><td style='padding:6px 0;font-weight:700;'>").append(escaparHtml(fechaFmt)).append("</td></tr>")
                    .append("<tr><td style='padding:6px 0;color:#64748b;font-weight:600;'>Hora:</td><td style='padding:6px 0;font-weight:700;'>").append(escaparHtml(horaFmt)).append("</td></tr>")
                    .append("<tr><td style='padding:6px 0;color:#64748b;font-weight:600;'>Modalidad:</td><td style='padding:6px 0;'>")
                    .append("<span style='display:inline-block;padding:3px 10px;border-radius:999px;font-size:12px;font-weight:700;background:").append(badgeBg).append(";color:").append(badgeColor).append(";'>")
                    .append(escaparHtml(modalidadLabel)).append("</span></td></tr>");

            if (!esVirtual && !isBlank(lugar)) {
                card.append("<tr><td style='padding:8px 0 4px;color:#64748b;font-weight:600;vertical-align:top;'>Ubicación:</td>")
                        .append("<td style='padding:8px 0 4px;font-weight:700;color:#0f172a;'>").append(escaparHtml(lugar)).append("</td></tr>");
            }
            card.append("</table></div>");

            if (!isBlank(obs)) {
                card.append("<div style='background:#fffbeb;border:1px solid #fde68a;border-radius:10px;padding:12px 16px;margin:0 0 18px;font-size:13px;color:#78350f;'>")
                        .append("<strong>Observaciones:</strong> ").append(escaparHtml(obs).replace("\n", "<br/>"))
                        .append("</div>");
            } else if (!esVirtual) {
                card.append("<p style='margin:0 0 16px;font-size:13px;color:#475569;'>Por favor preséntate 10 minutos antes de la hora citada con tu documento de identidad.</p>");
            }

            card.append("<p style='margin:0 0 18px;font-size:13.5px;color:#334155;'>Por favor confirma tu asistencia respondiendo a este correo. ¡Te deseamos muchos éxitos!</p>")
                    .append("<p style='margin:0;font-size:13.5px;color:#1e293b;'>Atentamente,<br/><strong>Talento Humano — IPS Clinical House</strong></p>");
            contenidoHtml = card.toString();
        }

        String htmlCompleto = construirHtmlCorreoInstitucional("Citación a Entrevista", contenidoHtml);
        emailService.enviarCorreoHtml(p.getCorreo(), asuntoFinal, htmlCompleto);
    }

    private String reemplazarVariables(String texto, String nombre, String vacante, String cargo, String sede,
                                       String fecha, String hora, String modalidad, String lugar, String obs) {
        if (texto == null) return "";
        return texto
                .replace("{nombre_aspirante}", nombre)
                .replace("{vacante}", vacante)
                .replace("{cargo}", cargo)
                .replace("{sede}", sede)
                .replace("{fecha_entrevista}", fecha)
                .replace("{hora_entrevista}", hora)
                .replace("{modalidad}", modalidad)
                .replace("{lugar_o_enlace}", lugar)
                .replace("{observaciones}", obs);
    }

    private String construirHtmlCorreoInstitucional(String tituloBanner, String contenidoHtml) {
        return "<!DOCTYPE html><html><body style='margin:0;padding:24px;background:#f1f5f9;font-family:Segoe UI,Arial,sans-serif;'>"
                + "<div style='max-width:620px;margin:0 auto;background:#ffffff;border-radius:14px;overflow:hidden;border:1px solid #e2e8f0;box-shadow:0 6px 20px rgba(15,23,42,0.06);'>"
                + "<div style='background:linear-gradient(135deg,#0c2443,#1a559e);padding:22px 28px;color:#ffffff;'>"
                + "<div style='font-size:11px;letter-spacing:1.4px;text-transform:uppercase;color:#bae6fd;font-weight:700;'>IPS Clinical House · Talento Humano</div>"
                + "<h1 style='margin:6px 0 0;font-size:20px;font-weight:800;color:#ffffff;'>" + escaparHtml(tituloBanner) + "</h1>"
                + "</div>"
                + "<div style='padding:26px 28px;'>" + contenidoHtml + "</div>"
                + "<div style='background:#f8fafc;border-top:1px solid #e2e8f0;padding:14px 28px;font-size:11px;color:#64748b;text-align:center;'>"
                + "Notificación generada automáticamente desde Clinova — IPS Clinical House."
                + "</div></div></body></html>";
    }

    // ==================== BANCO DE HOJAS DE VIDA ====================

    @Transactional(readOnly = true)
    public List<Map<String, Object>> obtenerBancoPorCarpetas() {
        List<Postulacion> enBanco = postulacionRepository.findAllEnBancoWithVacante();
        Map<Long, Map<String, Object>> carpetas = new LinkedHashMap<>();

        for (Postulacion p : enBanco) {
            Vacante v = p.getVacante();
            Map<String, Object> carpeta = carpetas.computeIfAbsent(v.getId(), id -> {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("vacanteId", v.getId());
                c.put("codigo", v.getCodigo());
                c.put("titulo", v.getTitulo());
                c.put("cargoNombre", v.getCargo() != null ? v.getCargo().getNombre() : null);
                c.put("sedeNombre", v.getSede() != null ? v.getSede().getNombre() : null);
                c.put("estadoVacante", v.getEstado());
                c.put("fechaCierreReal", v.getFechaCierreReal());
                c.put("aspirantes", new ArrayList<Map<String, Object>>());
                return c;
            });

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> list = (List<Map<String, Object>>) carpeta.get("aspirantes");
            list.add(mapearPostulacion(p));
        }

        for (Map<String, Object> c : carpetas.values()) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> list = (List<Map<String, Object>>) c.get("aspirantes");
            c.put("totalAspirantes", list.size());
        }
        return new ArrayList<>(carpetas.values());
    }

    @Transactional
    public Path obtenerRutaPdfAutenticada(Long postulacionId, Usuario actor) {
        Postulacion p = postulacionRepository.findByIdWithVacante(postulacionId)
                .orElseThrow(() -> new IllegalArgumentException("Postulación no encontrada."));
        Path archivo = privateStorageRoot.resolve(p.getRutaArchivoPrivado()).normalize();
        if (!archivo.startsWith(privateStorageRoot) || !Files.exists(archivo)) {
            throw new IllegalArgumentException("Archivo PDF no encontrado en el almacenamiento privado.");
        }
        registrarAuditoria(p.getVacante().getId(), p.getId(), "DESCARGA_HV",
                "Visualización/descarga de HV (" + p.getCodigoRadicado() + ")",
                actor != null ? actor.getUsername() : "ADMIN");
        return archivo;
    }

    @Transactional(readOnly = true)
    public Postulacion obtenerPostulacionParaArchivo(Long postulacionId) {
        return postulacionRepository.findByIdWithVacante(postulacionId)
                .orElseThrow(() -> new IllegalArgumentException("Postulación no encontrada."));
    }

    @Transactional
    public void generarZipCarpetaBanco(Long vacanteId, OutputStream out, Usuario actor) throws IOException {
        Vacante vacante = vacanteRepository.findById(vacanteId)
                .orElseThrow(() -> new IllegalArgumentException("Vacante no encontrada."));
        List<Postulacion> aspirantes = postulacionRepository.findByVacante_IdAndEstadoOrderByFechaPostulacionDesc(vacanteId, "EN_BANCO");
        if (aspirantes.isEmpty()) {
            throw new IllegalArgumentException("No hay hojas de vida en el banco para esta vacante.");
        }

        Set<String> nombresUsados = new HashSet<>();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Postulacion p : aspirantes) {
                Path file = privateStorageRoot.resolve(p.getRutaArchivoPrivado()).normalize();
                if (!file.startsWith(privateStorageRoot) || !Files.exists(file)) continue;

                String baseName = sanitizarNombreArchivo(p.getNumeroDocumento() + "_" + p.getNombres() + "_" + p.getApellidos())
                        .replaceAll("\\.pdf$", "") + ".pdf";
                String entryName = baseName;
                int counter = 1;
                while (!nombresUsados.add(entryName.toLowerCase())) {
                    entryName = baseName.replace(".pdf", "_" + (counter++) + ".pdf");
                }
                zos.putNextEntry(new ZipEntry(entryName));
                Files.copy(file, zos);
                zos.closeEntry();
            }
            zos.finish();
        }

        registrarAuditoria(vacante.getId(), null, "DESCARGA_ZIP",
                "Descarga masiva ZIP del Banco de HV (" + aspirantes.size() + " archivos).",
                actor != null ? actor.getUsername() : "ADMIN");
    }

    @Transactional
    public Map<String, Object> reasignarDesdeBancoAVacante(Long postulacionId, Long nuevaVacanteId, Usuario actor) {
        Postulacion origen = postulacionRepository.findByIdWithVacante(postulacionId)
                .orElseThrow(() -> new IllegalArgumentException("Postulación de origen no encontrada."));
        Vacante destinoVacante = vacanteRepository.findById(nuevaVacanteId)
                .orElseThrow(() -> new IllegalArgumentException("Vacante destino no encontrada."));
        if (!"ABIERTA".equalsIgnoreCase(destinoVacante.getEstado())) {
            throw new IllegalArgumentException("Solo se puede reasignar a una vacante en estado ABIERTA.");
        }
        if (postulacionRepository.existsByVacante_IdAndNumeroDocumentoIgnoreCase(nuevaVacanteId, origen.getNumeroDocumento())) {
            throw new IllegalArgumentException("Este aspirante ya se encuentra postulado en la vacante seleccionada.");
        }

        Path pdfOrigen = privateStorageRoot.resolve(origen.getRutaArchivoPrivado()).normalize();
        if (!pdfOrigen.startsWith(privateStorageRoot) || !Files.exists(pdfOrigen)) {
            throw new IllegalArgumentException("No se encontró el archivo PDF original en el banco.");
        }

        String nuevoUuid = UUID.randomUUID().toString().replace("-", "") + ".pdf";
        Path carpetaDest = privateStorageRoot.resolve("vacante_" + nuevaVacanteId).normalize();
        Path pdfDestino = carpetaDest.resolve(nuevoUuid).normalize();
        try {
            Files.createDirectories(carpetaDest);
            Files.copy(pdfOrigen, pdfDestino, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new RuntimeException("No se pudo copiar la hoja de vida a la nueva vacante.", e);
        }

        String nuevoRadicado = "POST-" + LocalDate.now().getYear() + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String usuarioNombre = actor != null ? actor.getUsername() : "ADMIN";

        Postulacion copia = Postulacion.builder()
                .vacante(destinoVacante)
                .codigoRadicado(nuevoRadicado)
                .tipoDocumento(origen.getTipoDocumento())
                .numeroDocumento(origen.getNumeroDocumento())
                .nombres(origen.getNombres())
                .apellidos(origen.getApellidos())
                .correo(origen.getCorreo())
                .telefono(origen.getTelefono())
                .ciudad(origen.getCiudad())
                .profesionPerfil(origen.getProfesionPerfil())
                .urlLinkedin(origen.getUrlLinkedin())
                .nombreArchivoHv(origen.getNombreArchivoHv())
                .rutaArchivoPrivado("vacante_" + nuevaVacanteId + "/" + nuevoUuid)
                .tamanoArchivo(origen.getTamanoArchivo())
                .sha256Archivo(origen.getSha256Archivo())
                .estado("POSTULADO")
                .notasEvaluacion("Reasignado desde Banco de HV (vacante origen: " + origen.getVacante().getTitulo() + ")")
                .autorizacionDatos(origen.getAutorizacionDatos())
                .versionPoliticaDatos(origen.getVersionPoliticaDatos())
                .ipPostulacion(origen.getIpPostulacion())
                .actualizadoPor(usuarioNombre)
                .build();

        Postulacion guardada = postulacionRepository.save(copia);
        registrarAuditoria(destinoVacante.getId(), guardada.getId(), "REASIGNACION_DESDE_BANCO",
                "Aspirante reasignado desde vacante '" + origen.getVacante().getTitulo() + "' con radicado " + nuevoRadicado,
                usuarioNombre);

        return Map.of(
                "status", "OK",
                "message", "Aspirante vinculado a la vacante '" + destinoVacante.getTitulo() + "'.",
                "postulacion", mapearPostulacion(guardada)
        );
    }

    @Transactional
    public void eliminarDelBanco(Long postulacionId, Usuario actor) {
        Postulacion p = postulacionRepository.findByIdWithVacante(postulacionId)
                .orElseThrow(() -> new IllegalArgumentException("Registro no encontrado."));
        eliminarArchivoFisicoSilencioso(p.getRutaArchivoPrivado());
        Long vId = p.getVacante().getId();
        postulacionRepository.delete(p);
        registrarAuditoria(vId, null, "DEPURACION_BANCO_HV",
                "Registro y archivo PDF eliminados definitivamente del Banco de Hojas de Vida (Ley 1581).",
                actor != null ? actor.getUsername() : "ADMIN");
    }

    // ==================== HELPERS ====================

    private Map<String, Object> mapearVacanteConContadores(Vacante v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", v.getId());
        m.put("codigo", v.getCodigo());
        m.put("titulo", v.getTitulo());
        m.put("cargoId", v.getCargo() != null ? v.getCargo().getId() : null);
        m.put("cargoNombre", v.getCargo() != null ? v.getCargo().getNombre() : null);
        m.put("sedeId", v.getSede() != null ? v.getSede().getId() : null);
        m.put("sedeNombre", v.getSede() != null ? v.getSede().getNombre() : null);
        m.put("tipoContrato", v.getTipoContrato());
        m.put("modalidad", v.getModalidad());
        m.put("numeroCupos", v.getNumeroCupos());
        m.put("descripcion", v.getDescripcion());
        m.put("requisitos", v.getRequisitos());
        m.put("estado", v.getEstado());
        m.put("fechaApertura", v.getFechaApertura());
        m.put("fechaCierreEstimada", v.getFechaCierreEstimada());
        m.put("fechaCierreReal", v.getFechaCierreReal());
        m.put("creadoPor", v.getCreadoPor());
        m.put("fechaCreacion", v.getFechaCreacion());

        long total = postulacionRepository.countByVacante_Id(v.getId());
        long postulados = postulacionRepository.countByVacante_IdAndEstado(v.getId(), "POSTULADO");
        long aptos = postulacionRepository.countByVacante_IdAndEstado(v.getId(), "APTO");
        long contratados = postulacionRepository.countByVacante_IdAndEstado(v.getId(), "CONTRATADO");
        long enBanco = postulacionRepository.countByVacante_IdAndEstado(v.getId(), "EN_BANCO");

        m.put("totalPostulantes", total);
        m.put("postulados", postulados);
        m.put("aptos", aptos);
        m.put("contratados", contratados);
        m.put("enBanco", enBanco);
        return m;
    }

    private Map<String, Object> mapearPostulacion(Postulacion p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("vacanteId", p.getVacante() != null ? p.getVacante().getId() : null);
        m.put("vacanteTitulo", p.getVacante() != null ? p.getVacante().getTitulo() : null);
        m.put("codigoRadicado", p.getCodigoRadicado());
        m.put("tipoDocumento", p.getTipoDocumento());
        m.put("numeroDocumento", p.getNumeroDocumento());
        m.put("nombres", p.getNombres());
        m.put("apellidos", p.getApellidos());
        m.put("correo", p.getCorreo());
        m.put("telefono", p.getTelefono());
        m.put("ciudad", p.getCiudad());
        m.put("profesionPerfil", p.getProfesionPerfil());
        m.put("urlLinkedin", p.getUrlLinkedin());
        m.put("nombreArchivoHv", p.getNombreArchivoHv());
        m.put("tamanoArchivo", p.getTamanoArchivo());
        m.put("estado", p.getEstado());
        m.put("fechaEntrevista", p.getFechaEntrevista());
        m.put("modalidadEntrevista", p.getModalidadEntrevista());
        m.put("lugarOEnlaceEntrevista", p.getLugarOEnlaceEntrevista());
        m.put("notasEvaluacion", p.getNotasEvaluacion());
        m.put("correoEntrevistaEnviado", p.getCorreoEntrevistaEnviado());
        m.put("fechaEnvioCorreo", p.getFechaEnvioCorreo());
        m.put("autorizacionDatos", p.getAutorizacionDatos());
        m.put("versionPoliticaDatos", p.getVersionPoliticaDatos());
        m.put("fechaPostulacion", p.getFechaPostulacion());
        long meses = p.getFechaPostulacion() != null ? ChronoUnit.MONTHS.between(p.getFechaPostulacion(), LocalDateTime.now()) : 0;
        m.put("antiguedadMeses", meses);
        m.put("superaRetencion12Meses", meses >= 12);
        return m;
    }

    private void registrarAuditoria(Long vacanteId, Long postulacionId, String accion, String detalle, String usuario) {
        try {
            auditoriaRepository.save(VacanteAuditoria.builder()
                    .vacanteId(vacanteId)
                    .postulacionId(postulacionId)
                    .accion(accion)
                    .detalle(detalle)
                    .usuario(usuario != null ? usuario : "SISTEMA")
                    .fecha(LocalDateTime.now())
                    .build());
        } catch (Exception e) {
            log.warn("Error registrando auditoría de reclutamiento: {}", e.getMessage());
        }
    }

    private void eliminarArchivoFisicoSilencioso(String rutaRelativa) {
        if (isBlank(rutaRelativa)) return;
        try {
            Path p = privateStorageRoot.resolve(rutaRelativa).normalize();
            if (p.startsWith(privateStorageRoot)) {
                Files.deleteIfExists(p);
            }
        } catch (Exception e) {
            log.warn("No se pudo eliminar PDF privado {}: {}", rutaRelativa, e.getMessage());
        }
    }

    private boolean esPdfValido(byte[] bytes) {
        if (bytes == null || bytes.length < 5) return false;
        return bytes[0] == 0x25 && bytes[1] == 0x50 && bytes[2] == 0x44 && bytes[3] == 0x46 && bytes[4] == 0x2D; // %PDF-
    }

    private String calcularSha256(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private String sanitizarNombreArchivo(String raw) {
        if (isBlank(raw)) return "hoja_de_vida.pdf";
        String base = Paths.get(raw).getFileName().toString();
        String limpio = base.replaceAll("[^a-zA-Z0-9áéíóúÁÉÍÓÚñÑ._\\- ]", "_").trim();
        if (!limpio.toLowerCase().endsWith(".pdf")) limpio += ".pdf";
        return limpio.length() > 180 ? limpio.substring(0, 176) + ".pdf" : limpio;
    }

    private String escaparHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private LocalDate parseDate(String s) {
        if (isBlank(s)) return null;
        try {
            return LocalDate.parse(s.trim().substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }

    private LocalDateTime parseDateTime(String s) {
        if (isBlank(s)) return null;
        try {
            String trimmed = s.trim();
            if (trimmed.length() == 16) trimmed += ":00";
            return LocalDateTime.parse(trimmed);
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private String strOrNull(Object o) {
        String s = str(o).trim();
        return s.isEmpty() ? null : s;
    }

    private String strOrDefault(Object o, String def) {
        String s = str(o).trim();
        return s.isEmpty() ? def : s;
    }
}
