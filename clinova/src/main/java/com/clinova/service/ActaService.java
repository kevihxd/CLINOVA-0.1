package com.clinova.service;

import com.clinova.dto.ActaDTO;
import com.clinova.entity.Acta;
import com.clinova.entity.Role;
import com.clinova.entity.Usuario;
import com.clinova.repository.ActaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ActaService {

    private static final Pattern BASE64_IMG_PATTERN = Pattern.compile(
            "src=([\"'])data:image/(png|jpeg|jpg|gif|webp);base64,([A-Za-z0-9+/=\\r\\n\\s]+)\\1",
            Pattern.CASE_INSENSITIVE
    );

    private final ActaRepository actaRepository;
    private final ActaHistorialService actaHistorialService;

    @Value("${uploads.root-path:uploads}")
    private String uploadsRootPath;

    @Value("${clinova.public-api-url:https://apiclinovavps.clinicalhouse.co}")
    private String publicApiUrl;

    /**
     * Extrae imágenes incrustadas en base64 dentro del HTML del acta y las guarda en disco
     * (uploads/actas_img/) para evitar inflar la tabla actas en MySQL.
     */
    private String extraerImagenesBase64(String html) {
        if (html == null || !html.contains("data:image/")) {
            return html;
        }
        try {
            Path imgDir = Paths.get(uploadsRootPath, "actas_img").toAbsolutePath().normalize();
            Files.createDirectories(imgDir);
            String baseUrl = publicApiUrl.replaceAll("/+$", "");

            Matcher matcher = BASE64_IMG_PATTERN.matcher(html);
            StringBuilder sb = new StringBuilder();
            int extraidas = 0;

            while (matcher.find()) {
                String quote = matcher.group(1);
                String rawExt = matcher.group(2).toLowerCase();
                String ext = "jpeg".equals(rawExt) ? "jpg" : rawExt;
                String b64 = matcher.group(3).replaceAll("\\s+", "");

                try {
                    byte[] bytes = Base64.getDecoder().decode(b64);
                    if (bytes.length == 0 || bytes.length > 20 * 1024 * 1024) {
                        matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
                        continue;
                    }
                    String filename = "acta_" + UUID.randomUUID().toString().replace("-", "") + "." + ext;
                    Path target = imgDir.resolve(filename).normalize();
                    if (!target.startsWith(imgDir)) {
                        matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
                        continue;
                    }
                    Files.write(target, bytes);
                    String publicSrc = "src=" + quote + baseUrl + "/api/v1/uploads/actas_img/" + filename + quote;
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(publicSrc));
                    extraidas++;
                } catch (Exception imgErr) {
                    log.warn("No se pudo extraer una imagen base64 del acta: {}", imgErr.getMessage());
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
                }
            }
            matcher.appendTail(sb);
            if (extraidas > 0) {
                log.info("Extraídas {} imágenes base64 de acta hacia uploads/actas_img/", extraidas);
            }
            return sb.toString();
        } catch (Exception e) {
            log.warn("Error preparando carpeta de imágenes de actas: {}", e.getMessage());
            return html;
        }
    }

    @Transactional
    public ActaDTO crearActa(ActaDTO actaDTO, Usuario usuarioAutenticado) {
        String creador = usuarioAutenticado != null ? usuarioAutenticado.getUsername() : "Sistema";
        String contenidoLimpio = extraerImagenesBase64(actaDTO.contenidoHtml());
        Acta acta = Acta.builder()
                .titulo(actaDTO.titulo())
                .contenidoHtml(contenidoLimpio)
                .estado(actaDTO.estado())
                .tipo(actaDTO.tipo())
                .responsable(actaDTO.responsable() != null && !actaDTO.responsable().isEmpty() ? actaDTO.responsable() : creador)
                .fecha(actaDTO.fecha() != null ? actaDTO.fecha() : LocalDate.now())
                .proceso(actaDTO.proceso())
                .sede(actaDTO.sede())
                .fechaInicio(actaDTO.fechaInicio())
                .horaInicio(actaDTO.horaInicio())
                .fechaFin(actaDTO.fechaFin())
                .horaFin(actaDTO.horaFin())
                .lugar(actaDTO.lugar())
                .enlaceVirtual(actaDTO.enlaceVirtual())
                .quienCita(actaDTO.quienCita())
                .confidencial(actaDTO.confidencial() != null ? actaDTO.confidencial() : false)
                .elaborador(actaDTO.elaborador())
                .area(actaDTO.area())
                .palabrasClave(actaDTO.palabrasClave())
                .compromisosAprobacion(actaDTO.compromisosAprobacion())
                .convertirDocumento(actaDTO.convertirDocumento())
                .requiereAprobacionActa(actaDTO.requiereAprobacionActa())
                .build();

        acta = actaRepository.save(acta);

        // Registrar en historial de trazabilidad
        String desc = "Creación inicial del acta. Proceso: " + (acta.getProceso() != null ? acta.getProceso() : "Ninguno") + ".";
        actaHistorialService.registrarHistorial(acta.getId(), "CREACION", desc, usuarioAutenticado);

        return mapearADto(acta);
    }

    @Transactional(readOnly = true)
    public List<ActaDTO> obtenerTodas() {
        return actaRepository.findAllResumen().stream()
                .map(this::mapearAResumenDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<String> obtenerProcesosDisponibles() {
        return actaRepository.findDistinctProcesos();
    }

    @Transactional(readOnly = true)
    public ActaDTO obtenerPorId(Long id) {
        return mapearADto(buscarActaPorId(id));
    }

    @Transactional
    public ActaDTO actualizarActa(Long id, ActaDTO actaDTO, Usuario usuarioAutenticado) {
        Acta acta = buscarActaPorId(id);

        validarPermisoEdicion(acta, usuarioAutenticado);

        // Detectar cambios para la descripción de trazabilidad
        StringBuilder cambios = new StringBuilder("Modificación del acta.");
        boolean huboCambios = false;

        if (!acta.getTitulo().equals(actaDTO.titulo())) {
            cambios.append(" Título cambiado de '").append(acta.getTitulo()).append("' a '").append(actaDTO.titulo()).append("'.");
            huboCambios = true;
        }
        if (!acta.getEstado().equals(actaDTO.estado())) {
            cambios.append(" Estado cambiado de '").append(acta.getEstado()).append("' a '").append(actaDTO.estado()).append("'.");
            huboCambios = true;
            
            // También registramos un evento específico de CAMBIO_ESTADO
            actaHistorialService.registrarHistorial(
                    acta.getId(),
                    "CAMBIO_ESTADO",
                    "Estado cambiado de '" + acta.getEstado() + "' a '" + actaDTO.estado() + "'",
                    usuarioAutenticado
            );
        }
        String procesoActual = acta.getProceso() != null ? acta.getProceso() : "";
        String procesoNuevo = actaDTO.proceso() != null ? actaDTO.proceso() : "";
        if (!procesoActual.equals(procesoNuevo)) {
            cambios.append(" Proceso asociado cambiado de '").append(procesoActual.isEmpty() ? "Ninguno" : procesoActual).append("' a '").append(procesoNuevo.isEmpty() ? "Ninguno" : procesoNuevo).append("'.");
            huboCambios = true;
        }

        acta.setTitulo(actaDTO.titulo());
        if (actaDTO.contenidoHtml() != null) {
            acta.setContenidoHtml(extraerImagenesBase64(actaDTO.contenidoHtml()));
        }
        acta.setEstado(actaDTO.estado());
        acta.setTipo(actaDTO.tipo());
        acta.setProceso(actaDTO.proceso());
        if (actaDTO.fecha() != null) {
            acta.setFecha(actaDTO.fecha());
        }
        acta.setSede(actaDTO.sede());
        acta.setFechaInicio(actaDTO.fechaInicio());
        acta.setHoraInicio(actaDTO.horaInicio());
        acta.setFechaFin(actaDTO.fechaFin());
        acta.setHoraFin(actaDTO.horaFin());
        acta.setLugar(actaDTO.lugar());
        acta.setEnlaceVirtual(actaDTO.enlaceVirtual());
        acta.setQuienCita(actaDTO.quienCita());
        acta.setConfidencial(actaDTO.confidencial() != null ? actaDTO.confidencial() : false);
        acta.setElaborador(actaDTO.elaborador());
        acta.setArea(actaDTO.area());
        acta.setPalabrasClave(actaDTO.palabrasClave());
        acta.setCompromisosAprobacion(actaDTO.compromisosAprobacion());
        acta.setConvertirDocumento(actaDTO.convertirDocumento());
        acta.setRequiereAprobacionActa(actaDTO.requiereAprobacionActa());

        acta = actaRepository.save(acta);

        if (huboCambios) {
            actaHistorialService.registrarHistorial(acta.getId(), "MODIFICACION", cambios.toString(), usuarioAutenticado);
        } else {
            actaHistorialService.registrarHistorial(acta.getId(), "MODIFICACION", "Modificación del contenido o metadatos sin alterar título/proceso/estado.", usuarioAutenticado);
        }

        return mapearADto(acta);
    }

    @Transactional
    public void eliminarActa(Long id, Usuario usuarioAutenticado) {
        Acta acta = buscarActaPorId(id);
        // Registrar en historial antes de eliminar para mantener registro de auditoría
        actaHistorialService.registrarHistorial(
                acta.getId(),
                "ELIMINACION",
                "Acta '" + acta.getTitulo() + "' (ID: " + id + ") eliminada permanentemente.",
                usuarioAutenticado
        );
        actaRepository.delete(acta);
    }

    private Acta buscarActaPorId(Long id) {
        return actaRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Acta no encontrada con ID: " + id));
    }

    private ActaDTO mapearAResumenDto(Acta acta) {
        return new ActaDTO(
                acta.getId(),
                acta.getTitulo(),
                null, // omit contenidoHtml for list views to save memory
                acta.getEstado(),
                acta.getTipo(),
                acta.getResponsable(),
                acta.getFecha(),
                acta.getProceso(),
                acta.getSede(),
                acta.getFechaInicio(),
                acta.getHoraInicio(),
                acta.getFechaFin(),
                acta.getHoraFin(),
                acta.getLugar(),
                acta.getEnlaceVirtual(),
                acta.getQuienCita(),
                acta.getConfidencial(),
                acta.getElaborador(),
                acta.getArea(),
                acta.getPalabrasClave(),
                acta.getCompromisosAprobacion(),
                acta.getConvertirDocumento(),
                acta.getRequiereAprobacionActa()
        );
    }

    private ActaDTO mapearADto(Acta acta) {
        return new ActaDTO(
                acta.getId(),
                acta.getTitulo(),
                acta.getContenidoHtml(),
                acta.getEstado(),
                acta.getTipo(),
                acta.getResponsable(),
                acta.getFecha(),
                acta.getProceso(),
                acta.getSede(),
                acta.getFechaInicio(),
                acta.getHoraInicio(),
                acta.getFechaFin(),
                acta.getHoraFin(),
                acta.getLugar(),
                acta.getEnlaceVirtual(),
                acta.getQuienCita(),
                acta.getConfidencial(),
                acta.getElaborador(),
                acta.getArea(),
                acta.getPalabrasClave(),
                acta.getCompromisosAprobacion(),
                acta.getConvertirDocumento(),
                acta.getRequiereAprobacionActa()
        );
    }

    private void validarPermisoEdicion(Acta acta, Usuario usuarioAutenticado) {
        if (usuarioAutenticado.getRol() == Role.ADMIN) {
            return;
        }

        if (usuarioAutenticado.getRol() == Role.LIDER_DE_PROCESO) {
            boolean esPropietario = acta.getResponsable().equals(usuarioAutenticado.getUsername());
            if (!esPropietario) {
                throw new AccessDeniedException("No tienes permiso para editar un acta creada por otro líder de proceso.");
            }
        }
    }
}