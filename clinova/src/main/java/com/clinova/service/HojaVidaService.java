package com.clinova.service;

import com.clinova.dto.CargoDTO;
import com.clinova.dto.SedeDTO;
import com.clinova.dto.HojaVidaRequestDTO;
import com.clinova.dto.HojaVidaResponseDTO;
import com.clinova.entity.Cargo;
import com.clinova.entity.HojaVida;
import com.clinova.entity.Sede;
import com.clinova.entity.Usuario;
import com.clinova.repository.CargoRepository;
import com.clinova.repository.HojaVidaRepository;
import com.clinova.repository.SedeRepository;
import com.clinova.repository.UsuarioRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class HojaVidaService {

    private final HojaVidaRepository hojaVidaRepository;
    private final UsuarioRepository usuarioRepository;
    private final CargoRepository cargoRepository;
    private final SedeRepository sedeRepository;
    private final HojaVidaHistorialService historialService;

    private static final String UPLOADS_DIR = System.getenv().getOrDefault("UPLOADS_ROOT_PATH", "uploads");
    private final Path rootLocation = Paths.get(UPLOADS_DIR, "fotos").toAbsolutePath().normalize();

    @PostConstruct
    public void init() {
        try {
            Files.createDirectories(rootLocation);
        } catch (IOException e) {
            throw new RuntimeException("No se pudo inicializar el directorio para las fotos", e);
        }
    }

    @Transactional
    public HojaVidaResponseDTO crearHojaVida(HojaVidaRequestDTO request) {

        if (request.cedula() != null && !request.cedula().trim().isEmpty()) {
            java.util.Optional<HojaVida> existentePorCedula = hojaVidaRepository.findByCedula(request.cedula().trim());
            if (existentePorCedula.isPresent()) {
                return actualizarHojaVida(existentePorCedula.get().getId(), request);
            }
        }
        if (request.usuarioId() != null) {
            java.util.Optional<HojaVida> existentePorUsuario = hojaVidaRepository.findByUsuario_Id(request.usuarioId());
            if (existentePorUsuario.isPresent()) {
                return actualizarHojaVida(existentePorUsuario.get().getId(), request);
            }
        }

        Usuario usuario = resolverUsuarioAsociado(null, request.usuarioId(), request.cedula());

        List<Cargo> cargos = resolverCargosOrdenados(request.cargosIds(), request.cargoPrincipalId());

        List<Sede> sedes = (request.sedesIds() != null && !request.sedesIds().isEmpty())
                ? sedeRepository.findAllById(request.sedesIds())
                : new ArrayList<>();

        LocalDate fechaIngresoSegura = request.fechaIngreso() != null ? request.fechaIngreso() : LocalDate.now();

        HojaVida hojaVida = HojaVida.builder()
                .nombres(request.nombres())
                .apellidos(request.apellidos())
                .cedula(request.cedula())
                .fechaNacimiento(request.fechaNacimiento())
                .direccionResidencia(request.direccionResidencia())
                .telefono(request.telefono())
                .contactoEmergencia(request.contactoEmergencia())
                .telefonoContactoEmergencia(request.telefonoContactoEmergencia())
                .arl(request.arl())
                .eps(request.eps())
                .afp(request.afp())
                .cajaCompensacion(request.cajaCompensacion())
                .salario(request.salario())
                .subsidioTransporte(request.subsidioTransporte())
                .fechaIngreso(fechaIngresoSegura)
                .estado(request.estado())
                .tipoContrato(request.tipoContrato())
                .fechaRetiro(request.fechaRetiro())
                .motivoRetiro(request.motivoRetiro())
                .correoElectronico(request.correoElectronico())
                .pesv(request.pesv())
                .responsableEvaluacionId(request.responsableEvaluacionId())
                .fechaUltimaEdicion(LocalDateTime.now())
                .usuarioUltimaEdicion(request.usuarioUltimaEdicion())
                .perfilVacunacion(request.perfilVacunacion())
                .detalleVacunas(request.detalleVacunas())
                .usuario(usuario)
                .cargos(cargos)
                .sedes(sedes)
                .build();

        HojaVida hojaVidaGuardada = hojaVidaRepository.save(hojaVida);
        sincronizarCargoEnUsuario(usuario, cargos);
        return mapearAResponseDTO(hojaVidaGuardada);
    }

    @Transactional
    public HojaVidaResponseDTO actualizarHojaVida(Long id, HojaVidaRequestDTO request) {
        HojaVida hojaVida = hojaVidaRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Hoja de vida no encontrada"));

        Usuario usuario = resolverUsuarioAsociado(hojaVida, request.usuarioId(), request.cedula() != null ? request.cedula() : hojaVida.getCedula());

        List<Cargo> cargos = resolverCargosOrdenados(request.cargosIds(), request.cargoPrincipalId());

        List<Sede> sedes = (request.sedesIds() != null && !request.sedesIds().isEmpty())
                ? sedeRepository.findAllById(request.sedesIds())
                : new ArrayList<>();

        String contratoAnterior = hojaVida.getTipoContrato();
        String contratoNuevo = request.tipoContrato();
        String cargosAnteriores = hojaVida.getCargos() != null
                ? hojaVida.getCargos().stream().map(Cargo::getNombre).collect(Collectors.joining(", "))
                : "";
        String cargosNuevos = cargos.stream().map(Cargo::getNombre).collect(Collectors.joining(", "));
        boolean cargoCambio = !cargosAnteriores.equalsIgnoreCase(cargosNuevos);

        boolean vacunasCambiaron = (request.detalleVacunas() != null && !request.detalleVacunas().equals(hojaVida.getDetalleVacunas()))
                || (request.perfilVacunacion() != null && !request.perfilVacunacion().equalsIgnoreCase(hojaVida.getPerfilVacunacion() != null ? hojaVida.getPerfilVacunacion() : ""));
        boolean contratoCambio = contratoNuevo != null && !contratoNuevo.equalsIgnoreCase(contratoAnterior != null ? contratoAnterior : "");
        String currentUser = request.usuarioUltimaEdicion() != null ? request.usuarioUltimaEdicion() : "Sistema";

        if (contratoCambio) {
            historialService.registrarHistorial(
                    id, 
                    "CAMBIO_CONTRATO", 
                    "Cambio de Tipo de Contrato de [" + (contratoAnterior != null ? contratoAnterior : "N/A") + "] a [" + contratoNuevo + "]", 
                    currentUser
            );
        } else if (cargoCambio) {
            historialService.registrarHistorial(
                    id,
                    "CAMBIO_CARGO",
                    "Cambio de Cargo(s) de [" + (!cargosAnteriores.isEmpty() ? cargosAnteriores : "N/A") + "] a [" + (!cargosNuevos.isEmpty() ? cargosNuevos : "N/A") + "]",
                    currentUser
            );
        } else if (vacunasCambiaron) {
            historialService.registrarHistorial(
                    id,
                    "ACTUALIZACION_VACUNA",
                    "Se actualizó el esquema/registro de vacunas (" + (request.perfilVacunacion() != null ? request.perfilVacunacion() : "General") + ")",
                    currentUser
            );
        } else {
            historialService.registrarHistorial(
                    id,
                    "ACTUALIZACION_DATOS",
                    "Se actualizaron los datos del colaborador",
                    currentUser
            );
        }

        hojaVida.setNombres(request.nombres() != null ? request.nombres().trim().toUpperCase() : null);
        hojaVida.setApellidos(request.apellidos() != null ? request.apellidos().trim().toUpperCase() : null);
        hojaVida.setCedula(request.cedula());
        hojaVida.setFechaNacimiento(request.fechaNacimiento());
        hojaVida.setDireccionResidencia(request.direccionResidencia());
        hojaVida.setTelefono(request.telefono());
        hojaVida.setContactoEmergencia(request.contactoEmergencia());
        hojaVida.setTelefonoContactoEmergencia(request.telefonoContactoEmergencia());
        hojaVida.setArl(request.arl());
        hojaVida.setEps(request.eps());
        hojaVida.setAfp(request.afp());
        hojaVida.setCajaCompensacion(request.cajaCompensacion());
        hojaVida.setSalario(request.salario());
        hojaVida.setSubsidioTransporte(request.subsidioTransporte());
        if (request.fechaIngreso() != null) {
            hojaVida.setFechaIngreso(request.fechaIngreso());
        } else if (hojaVida.getFechaIngreso() == null) {
            hojaVida.setFechaIngreso(LocalDate.now());
        }
        hojaVida.setEstado(request.estado());
        hojaVida.setTipoContrato(request.tipoContrato());
        hojaVida.setFechaRetiro(request.fechaRetiro());
        hojaVida.setMotivoRetiro(request.motivoRetiro());
        hojaVida.setCorreoElectronico(request.correoElectronico());
        hojaVida.setPesv(request.pesv());
        hojaVida.setResponsableEvaluacionId(request.responsableEvaluacionId());
        hojaVida.setFechaUltimaEdicion(LocalDateTime.now());
        hojaVida.setUsuarioUltimaEdicion(request.usuarioUltimaEdicion());
        hojaVida.setPerfilVacunacion(request.perfilVacunacion());
        hojaVida.setDetalleVacunas(request.detalleVacunas());
        hojaVida.setUsuario(usuario);
        hojaVida.setCargos(cargos);
        hojaVida.setSedes(sedes);

        HojaVida hojaVidaActualizada = hojaVidaRepository.save(hojaVida);
        sincronizarCargoEnUsuario(usuario, cargos);
        return mapearAResponseDTO(hojaVidaActualizada);
    }

    private Usuario resolverUsuarioAsociado(HojaVida hojaVidaExistente, Long requestUsuarioId, String cedula) {
        if (requestUsuarioId != null) {
            Usuario encontrado = usuarioRepository.findById(requestUsuarioId).orElse(null);
            if (encontrado != null) {
                return encontrado;
            }
        }
        if (hojaVidaExistente != null && hojaVidaExistente.getUsuario() != null) {
            return hojaVidaExistente.getUsuario();
        }
        if (cedula != null && !cedula.trim().isEmpty()) {
            String doc = cedula.trim();
            return usuarioRepository.findByPersona_NumeroDocumento(doc)
                    .or(() -> usuarioRepository.findByUsername(doc))
                    .orElse(null);
        }
        return null;
    }

    private List<Cargo> resolverCargosOrdenados(List<Long> cargosIds, Long cargoPrincipalId) {
        LinkedHashSet<Long> idsOrdenados = new LinkedHashSet<>();
        if (cargoPrincipalId != null) {
            idsOrdenados.add(cargoPrincipalId);
        }
        if (cargosIds != null) {
            for (Long cid : cargosIds) {
                if (cid != null) {
                    idsOrdenados.add(cid);
                }
            }
        }
        if (idsOrdenados.isEmpty()) {
            return new ArrayList<>();
        }
        Map<Long, Cargo> porId = new LinkedHashMap<>();
        for (Cargo c : cargoRepository.findAllById(idsOrdenados)) {
            porId.put(c.getId(), c);
        }
        List<Cargo> ordenados = new ArrayList<>();
        for (Long cid : idsOrdenados) {
            Cargo c = porId.get(cid);
            if (c != null) {
                ordenados.add(c);
            }
        }
        return ordenados;
    }

    private void sincronizarCargoEnUsuario(Usuario usuario, List<Cargo> cargosOrdenados) {
        if (usuario == null) return;
        Cargo cargoPrincipal = (cargosOrdenados != null && !cargosOrdenados.isEmpty()) ? cargosOrdenados.get(0) : null;
        Long actualId = usuario.getCargo() != null ? usuario.getCargo().getId() : null;
        Long nuevoId = cargoPrincipal != null ? cargoPrincipal.getId() : null;
        if (!Objects.equals(actualId, nuevoId)) {
            usuario.setCargo(cargoPrincipal);
            usuarioRepository.save(usuario);
        }
    }

    @Transactional
    public HojaVidaResponseDTO subirFoto(Long id, MultipartFile archivo) {
        if (archivo.isEmpty()) {
            throw new RuntimeException("El archivo de la foto está vacío");
        }

        HojaVida hojaVida = hojaVidaRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Hoja de vida no encontrada"));

        try {
            String originalName = archivo.getOriginalFilename() != null ? archivo.getOriginalFilename() : "foto.jpg";
            // Sanitizar nombre de archivo para evitar errores 404 por espacios o caracteres especiales
            String cleanName = originalName.replaceAll("[^a-zA-Z0-9._-]", "_");
            String nombreArchivo = UUID.randomUUID().toString() + "_" + cleanName;
            Path destino = this.rootLocation.resolve(nombreArchivo).normalize();

            Files.createDirectories(destino.getParent());
            Files.copy(archivo.getInputStream(), destino, StandardCopyOption.REPLACE_EXISTING);

            hojaVida.setFotoUrl("/api/v1/uploads/fotos/" + nombreArchivo);
            hojaVida.setFechaUltimaEdicion(LocalDateTime.now());
            HojaVida hojaVidaActualizada = hojaVidaRepository.save(hojaVida);

            try {
                String usuarioEdicion = hojaVidaActualizada.getUsuarioUltimaEdicion() != null ? hojaVidaActualizada.getUsuarioUltimaEdicion() : "Sistema";
                historialService.registrarHistorial(
                        id,
                        "CARGA_FOTO",
                        "Se actualizó la foto de perfil (" + originalName + ")",
                        usuarioEdicion
                );
            } catch (Exception ignored) {}

            return mapearAResponseDTO(hojaVidaActualizada);

        } catch (IOException e) {
            throw new RuntimeException("Error al guardar la foto", e);
        }
    }

    @Transactional(readOnly = true)
    public HojaVidaResponseDTO obtenerHojaVidaPorId(Long id) {
        HojaVida hojaVida = hojaVidaRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Hoja de vida no encontrada"));
        return mapearAResponseDTO(hojaVida);
    }

    @Transactional(readOnly = true)
    public List<HojaVidaResponseDTO> obtenerTodasLasHojasDeVida() {
        return hojaVidaRepository.findAllWithDetails().stream()
                .map(this::mapearAResponseDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<java.util.Map<String, Object>> buscarRapido(String query, int limit) {
        if (query == null || query.trim().length() < 2) {
            return java.util.Collections.emptyList();
        }
        String term = query.trim();
        int safeLimit = Math.max(1, Math.min(limit, 25));
        List<HojaVida> matches = hojaVidaRepository.buscarPorCedulaONombre(term, org.springframework.data.domain.PageRequest.of(0, safeLimit));
        List<java.util.Map<String, Object>> res = new ArrayList<>(matches.size());
        for (HojaVida hv : matches) {
            String nombre = ((hv.getNombres() != null ? hv.getNombres() : "") + " " + (hv.getApellidos() != null ? hv.getApellidos() : "")).replaceAll("\\s+", " ").trim();
            String cargo = "N/A";
            if (hv.getUsuario() != null && hv.getUsuario().getCargo() != null && hv.getUsuario().getCargo().getNombre() != null) {
                cargo = hv.getUsuario().getCargo().getNombre();
            } else if (hv.getCargos() != null && !hv.getCargos().isEmpty() && hv.getCargos().get(0) != null) {
                cargo = hv.getCargos().get(0).getNombre();
            }
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", hv.getId());
            m.put("documento", hv.getCedula() != null ? hv.getCedula() : "");
            m.put("nombre", nombre);
            m.put("cargo", cargo);
            m.put("estado", hv.getEstado() != null ? hv.getEstado() : "ACTIVO");
            res.add(m);
        }
        return res;
    }

    @Transactional(readOnly = true)
    public HojaVidaResponseDTO obtenerHojaVidaPorCedula(String query) {
        if (query == null || query.trim().isEmpty()) {
            throw new RuntimeException("Criterio de búsqueda vacío");
        }
        String term = query.trim();
        HojaVida hojaVida = hojaVidaRepository.findByCedula(term)
                .orElseGet(() -> {
                    List<HojaVida> matches = hojaVidaRepository.buscarPorCedulaONombre(term);
                    if (!matches.isEmpty()) {
                        return matches.get(0);
                    }
                    throw new RuntimeException("Hoja de vida no encontrada para: " + term);
                });
        return mapearAResponseDTO(hojaVida);
    }

    private HojaVidaResponseDTO mapearAResponseDTO(HojaVida hojaVida) {
        Long usuarioId = hojaVida.getUsuario() != null ? hojaVida.getUsuario().getId() : null;

        Long principalId = (hojaVida.getUsuario() != null && hojaVida.getUsuario().getCargo() != null)
                ? hojaVida.getUsuario().getCargo().getId()
                : null;

        List<CargoDTO> cargosDTO = new ArrayList<>();
        LinkedHashSet<Long> vistos = new LinkedHashSet<>();
        if (hojaVida.getCargos() != null) {
            for (Cargo c : hojaVida.getCargos()) {
                if (c != null && c.getId() != null && vistos.add(c.getId())) {
                    cargosDTO.add(new CargoDTO(c.getId(), c.getNombre()));
                }
            }
        }
        if (principalId != null && cargosDTO.size() > 1) {
            int idx = -1;
            for (int i = 0; i < cargosDTO.size(); i++) {
                if (Objects.equals(cargosDTO.get(i).id(), principalId)) {
                    idx = i;
                    break;
                }
            }
            if (idx > 0) {
                CargoDTO principalDto = cargosDTO.remove(idx);
                cargosDTO.add(0, principalDto);
            }
        }

        List<SedeDTO> sedesDTO = hojaVida.getSedes() != null ? hojaVida.getSedes().stream()
                .map(s -> new SedeDTO(s.getId(), s.getNombre()))
                .collect(Collectors.toList()) : new ArrayList<>();

        return new HojaVidaResponseDTO(
                hojaVida.getId(),
                hojaVida.getNombres(),
                hojaVida.getApellidos(),
                hojaVida.getCedula(),
                hojaVida.getFechaNacimiento(),
                hojaVida.getDireccionResidencia(),
                hojaVida.getTelefono(),
                hojaVida.getContactoEmergencia(),
                hojaVida.getTelefonoContactoEmergencia(),
                hojaVida.getArl(),
                hojaVida.getEps(),
                hojaVida.getAfp(),
                hojaVida.getCajaCompensacion(),
                hojaVida.getSalario(),
                hojaVida.getSubsidioTransporte(),
                hojaVida.getFotoUrl(),
                hojaVida.getFechaIngreso(),
                hojaVida.getEstado(),
                hojaVida.getTipoContrato(),
                hojaVida.getFechaRetiro(),
                hojaVida.getMotivoRetiro(),
                hojaVida.getCorreoElectronico(),
                hojaVida.getPesv(),
                usuarioId,
                hojaVida.getResponsableEvaluacionId(),
                hojaVida.getFechaUltimaEdicion(),
                hojaVida.getUsuarioUltimaEdicion(),
                hojaVida.getPerfilVacunacion(),
                hojaVida.getDetalleVacunas(),
                cargosDTO,
                sedesDTO
        );
    }
}