package com.clinova.service;

import com.clinova.dto.UsuarioRequestDTO;
import com.clinova.entity.Cargo;
import com.clinova.entity.Persona;
import com.clinova.entity.Role;
import com.clinova.entity.Usuario;
import com.clinova.entity.HojaVida;
import com.clinova.entity.Sede;
import com.clinova.repository.CargoRepository;
import com.clinova.repository.PersonaRepository;
import com.clinova.repository.UsuarioRepository;
import com.clinova.repository.HojaVidaRepository;
import com.clinova.repository.SedeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class UsuarioService {

    @PersistenceContext
    private EntityManager entityManager;

    private final UsuarioRepository usuarioRepository;
    private final PersonaRepository personaRepository;
    private final CargoRepository cargoRepository;
    private final HojaVidaRepository hojaVidaRepository;
    private final SedeRepository sedeRepository;
    private final PasswordEncoder passwordEncoder;
    private final CursosService cursosService;

    @Transactional(readOnly = true)
    public List<Usuario> listarTodos() {
        return usuarioRepository.findAllOptimized();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarUsuariosDTO() {
        List<Usuario> usuarios = usuarioRepository.findAllOptimized();
        List<Map<String, Object>> list = new ArrayList<>();
        
        for (Usuario u : usuarios) {
            Map<String, Object> map = mapearUsuarioADTO(u);
            if (map != null) {
                list.add(map);
            }
        }
        return list;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> obtenerUsuarioDTOPorDocumento(String numeroDocumento) {
        Usuario u = obtenerPorDocumento(numeroDocumento);
        return mapearUsuarioADTO(u);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> obtenerUsuarioDTOPorId(Long id) {
        if (id == null) return null;
        Usuario u = usuarioRepository.findById(id).orElse(null);
        return mapearUsuarioADTO(u);
    }

    public Map<String, Object> mapearUsuarioADTO(Usuario u) {
        if (u == null) return null;
        Map<String, Object> map = new HashMap<>();
        map.put("id", u.getId());
        map.put("username", u.getUsername());
        map.put("rol", u.getRol() != null ? u.getRol().name() : "USER");
        map.put("requiereCambioPassword", u.getRequiereCambioPassword() != null ? u.getRequiereCambioPassword() : false);
        
        // Persona
        Map<String, Object> personaMap = null;
        String pNom = "";
        String sNom = "";
        String pApe = "";
        String sApe = "";
        String docNum = u.getUsername();
        String finalCorreo = null;

        if (u.getPersona() != null) {
            Persona p = u.getPersona();
            personaMap = new HashMap<>();
            personaMap.put("id", p.getId());
            personaMap.put("tipoDocumento", p.getTipoDocumento());
            docNum = p.getNumeroDocumento() != null ? p.getNumeroDocumento() : u.getUsername();
            personaMap.put("numeroDocumento", docNum);
            pNom = p.getPrimerNombre() != null ? p.getPrimerNombre() : "";
            sNom = p.getSegundoNombre() != null ? p.getSegundoNombre() : "";
            pApe = p.getPrimerApellido() != null ? p.getPrimerApellido() : "";
            sApe = p.getSegundoApellido() != null ? p.getSegundoApellido() : "";
            personaMap.put("primerNombre", pNom);
            personaMap.put("segundoNombre", sNom);
            personaMap.put("primerApellido", pApe);
            personaMap.put("segundoApellido", sApe);
            personaMap.put("fechaNacimiento", p.getFechaNacimiento());
            personaMap.put("direccionResidencia", p.getDireccionResidencia());
            personaMap.put("numeroTelefono", p.getNumeroTelefono());
            personaMap.put("lugarNacimiento", p.getLugarNacimiento());
            String mailPersona = p.getCorreoElectronico();
            String mailHv = null;
            try {
                if (u.getHojaVida() != null && org.hibernate.Hibernate.isInitialized(u.getHojaVida())) {
                    mailHv = u.getHojaVida().getCorreoElectronico();
                }
            } catch (Exception ignored) {}
            String realHv = sanitizarCorreo(mailHv, u.getUsername(), docNum);
            String realP = sanitizarCorreo(mailPersona, u.getUsername(), docNum);
            finalCorreo = realHv != null ? realHv : (realP != null ? realP : (mailHv != null && !mailHv.isBlank() ? mailHv : mailPersona));
            personaMap.put("correoElectronico", finalCorreo);
            personaMap.put("perfilVacunacion", p.getPerfilVacunacion());
        }
        map.put("persona", personaMap);
        
        // Cargo
        Map<String, Object> cargoMap = null;
        if (u.getCargo() != null) {
            cargoMap = new HashMap<>();
            cargoMap.put("id", u.getCargo().getId());
            cargoMap.put("nombre", u.getCargo().getNombre());
            cargoMap.put("areaSemaforizacion", u.getCargo().getAreaSemaforizacion());
        }
        map.put("cargo", cargoMap);
        map.put("cargoId", u.getCargo() != null ? u.getCargo().getId() : null);
        map.put("cargoNombre", u.getCargo() != null ? u.getCargo().getNombre() : null);
        
        // HojaVida fields
        map.put("arl", u.getArl());
        map.put("eps", u.getEps());
        map.put("afp", u.getAfp());
        map.put("cajaCompensacion", u.getCajaCompensacion());
        map.put("fechaIngreso", u.getFechaIngreso());
        map.put("tipoContrato", u.getTipoContrato());
        map.put("salario", u.getSalario());
        map.put("subsidioTransporte", u.getSubsidioTransporte());
        map.put("estado", (u.getEstado() != null && !u.getEstado().isBlank()) ? u.getEstado() : "ACTIVO");
        map.put("fechaRetiro", u.getFechaRetiro());
        map.put("pesvFecha", u.getPesvFecha());
        map.put("motivoRetiro", u.getMotivoRetiro());

        // Sede
        Sede sedeObj = u.getSede();
        Map<String, Object> sedeMap = null;
        if (sedeObj != null) {
            sedeMap = new HashMap<>();
            sedeMap.put("id", sedeObj.getId());
            sedeMap.put("nombre", sedeObj.getNombre());
        }
        map.put("sede", sedeMap != null ? sedeMap : u.getSedeId());
        map.put("sedeId", u.getSedeId());
        map.put("sedeNombre", sedeObj != null ? sedeObj.getNombre() : null);
        map.put("responsableEvaluacionId", u.getResponsableEvaluacionId());

        // Helper top-level fields for full compatibility with frontend modules
        String fullNombres = (pNom + " " + sNom).trim();
        String fullApellidos = (pApe + " " + sApe).trim();
        String fullNombre = (fullNombres + " " + fullApellidos).trim();
        map.put("nombres", !fullNombres.isEmpty() ? fullNombres : u.getUsername());
        map.put("apellidos", fullApellidos);
        map.put("nombreCompleto", !fullNombre.isEmpty() ? fullNombre : u.getUsername());
        map.put("numeroDocumento", docNum);
        map.put("correoElectronico", finalCorreo);
        map.put("email", finalCorreo);
        
        return map;
    }

    private boolean esHojaVidaActiva(HojaVida hv) {
        if (hv == null) return false;
        if (hv.getFechaRetiro() != null && !hv.getFechaRetiro().isAfter(LocalDate.now())) {
            return false;
        }
        String estadoRaw = hv.getEstado() != null ? hv.getEstado().trim().toUpperCase() : "";
        if (estadoRaw.contains("INACTIVO") || estadoRaw.contains("RETIR") || estadoRaw.contains("DESCARTA")) {
            return false;
        }
        return estadoRaw.equals("ACTIVO")
                || estadoRaw.equals("CONTRATADO")
                || estadoRaw.contains("ACTIVO");
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> obtenerReporteUsuarios() {
        List<HojaVida> hojasVida = hojaVidaRepository.findAllWithDetails();
        return hojasVida.stream().map(hv -> {
            String nombre = ((hv.getNombres() != null ? hv.getNombres() : "") + " " + (hv.getApellidos() != null ? hv.getApellidos() : "")).trim();
            String estado = esHojaVidaActiva(hv) ? "ACTIVO" : "INACTIVO";
            String sede = hv.getSedes() != null && !hv.getSedes().isEmpty() ? hv.getSedes().get(0).getNombre() : "N/A";
            
            java.util.LinkedHashMap<Long, String> cargosOrdenados = new java.util.LinkedHashMap<>();
            if (hv.getUsuario() != null && hv.getUsuario().getCargo() != null && hv.getUsuario().getCargo().getId() != null) {
                cargosOrdenados.put(hv.getUsuario().getCargo().getId(), hv.getUsuario().getCargo().getNombre());
            }
            if (hv.getCargos() != null) {
                for (Cargo c : hv.getCargos()) {
                    if (c != null && c.getId() != null) {
                        cargosOrdenados.putIfAbsent(c.getId(), c.getNombre());
                    }
                }
            }
            String cargo = !cargosOrdenados.isEmpty()
                    ? String.join(" / ", cargosOrdenados.values())
                    : "N/A";
            
            String documento = hv.getCedula();
            String tipoContrato = hv.getTipoContrato();
            if ((tipoContrato == null || tipoContrato.isEmpty()) && hv.getUsuario() != null) {
                tipoContrato = hv.getUsuario().getTipoContrato();
            }
            
            Map<String, Object> map = new HashMap<>();
            map.put("id", hv.getId());
            map.put("documento", documento != null ? documento : "");
            map.put("nombre", nombre.replaceAll("\\s+", " "));
            map.put("cargo", cargo != null ? cargo : "N/A");
            map.put("sede", sede != null ? sede : "N/A");
            map.put("tipoContrato", tipoContrato != null ? tipoContrato : "");
            map.put("arl", hv.getArl() != null ? hv.getArl() : "");
            map.put("eps", hv.getEps() != null ? hv.getEps() : "");
            map.put("afp", hv.getAfp() != null ? hv.getAfp() : "");
            map.put("cajaCompensacion", hv.getCajaCompensacion() != null ? hv.getCajaCompensacion() : "");
            map.put("fechaRetiro", hv.getFechaRetiro() != null ? hv.getFechaRetiro().toString() : "");
            map.put("estadoReal", hv.getEstado() != null ? hv.getEstado() : "");
            map.put("estado", estado);
            return map;
        }).toList();
    }

    @Transactional(readOnly = true)
    public Usuario obtenerPorDocumento(String numeroDocumento) {
        return usuarioRepository.findByPersona_NumeroDocumento(numeroDocumento)
                .orElseGet(() -> usuarioRepository.findByUsername(numeroDocumento).orElse(null));
    }

    @Transactional
    public Usuario crearUsuario(UsuarioRequestDTO dto) {
        String username = dto.getUsername() != null && !dto.getUsername().trim().isEmpty() 
                ? dto.getUsername().trim() 
                : (dto.getNumeroDocumento() != null ? dto.getNumeroDocumento().trim() : null);

        if (username == null || username.isEmpty()) {
            throw new IllegalArgumentException("El nombre de usuario o documento es requerido");
        }

        if (usuarioRepository.existsByUsername(username)) {
            throw new IllegalArgumentException("El nombre de usuario o documento ya se encuentra registrado: " + username);
        }

        Cargo cargo = null;
        if (dto.getCargoId() != null) {
            cargo = cargoRepository.findById(dto.getCargoId()).orElse(null);
        }

        String docNum = dto.getNumeroDocumento() != null ? dto.getNumeroDocumento().trim() : username;

        // Reutilizar persona si ya existe por número de documento
        Persona persona = personaRepository.findByNumeroDocumento(docNum).orElse(null);
        if (persona == null) {
            persona = Persona.builder()
                    .tipoDocumento(dto.getTipoDocumento() != null ? dto.getTipoDocumento() : "CC")
                    .numeroDocumento(docNum)
                    .primerNombre(dto.getPrimerNombre())
                    .segundoNombre(dto.getSegundoNombre())
                    .primerApellido(dto.getPrimerApellido())
                    .segundoApellido(dto.getSegundoApellido())
                    .fechaNacimiento(dto.getFechaNacimiento())
                    .direccionResidencia(dto.getDireccionResidencia())
                    .numeroTelefono(dto.getNumeroTelefono())
                    .lugarNacimiento(dto.getLugarNacimiento())
                    .correoElectronico(sanitizarCorreo(dto.getCorreoElectronico(), username, docNum))
                    .perfilVacunacion(dto.getPerfilVacunacion())
                    .build();
            persona = personaRepository.save(persona);
        } else {
            // Actualizar datos básicos si vienen en el request
            if (dto.getPrimerNombre() != null) persona.setPrimerNombre(dto.getPrimerNombre());
            if (dto.getPrimerApellido() != null) persona.setPrimerApellido(dto.getPrimerApellido());
            if (dto.getCorreoElectronico() != null) persona.setCorreoElectronico(sanitizarCorreo(dto.getCorreoElectronico(), username, docNum));
            persona = personaRepository.save(persona);
        }

        String rawPassword = dto.getPassword() != null && !dto.getPassword().trim().isEmpty() 
                ? dto.getPassword().trim() 
                : username;

        Role roleEnum = parseRole(dto.getRol());
        if (cargo == null && roleEnum == Role.USER_PRACTICANTE) {
            cargo = cargoRepository.findByNombre("Aprendiz Sena")
                    .or(() -> cargoRepository.findByNombre("Practicante"))
                    .orElse(null);
        }

        Usuario usuario = Usuario.builder()
                .username(username)
                .password(passwordEncoder.encode(rawPassword))
                .rol(roleEnum)
                .cargo(cargo)
                .persona(persona)
                .requiereCambioPassword(true)
                .build();

        Usuario guardado = usuarioRepository.save(usuario);

        try {
            cursosService.asignarCursosGlobalesAUsuario(guardado);
        } catch (Exception e) {
            log.warn("No se pudieron asignar cursos globales automáticamente: {}", e.getMessage());
        }

        // Vincular o crear Hoja de Vida asociada
        String nombres = dto.getPrimerNombre() != null ? dto.getPrimerNombre().trim() : "";
        if (dto.getSegundoNombre() != null && !dto.getSegundoNombre().trim().isEmpty()) {
            nombres += " " + dto.getSegundoNombre().trim();
        }
        String apellidos = dto.getPrimerApellido() != null ? dto.getPrimerApellido().trim() : "";
        if (dto.getSegundoApellido() != null && !dto.getSegundoApellido().trim().isEmpty()) {
            apellidos += " " + dto.getSegundoApellido().trim();
        }

        List<Sede> sedes = new ArrayList<>();
        if (dto.getSedeId() != null) {
            sedeRepository.findById(dto.getSedeId()).ifPresent(sedes::add);
        }

        List<Cargo> cargosList = new ArrayList<>();
        if (cargo != null) {
            cargosList.add(cargo);
        }

        LocalDate fechaIngreso = parseLocalDate(dto.getFechaIngreso());
        if (fechaIngreso == null) {
            fechaIngreso = LocalDate.now();
        }

        String currentUser = "Sistema";
        try {
            if (org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication() != null) {
                currentUser = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getName();
            }
        } catch (Exception ignored) {}

        HojaVida hojaVida = hojaVidaRepository.findByCedula(docNum).orElse(null);
        if (hojaVida == null) {
            hojaVida = HojaVida.builder()
                    .cedula(docNum)
                    .build();
        }

        hojaVida.setUsuario(guardado);
        hojaVida.setNombres(nombres);
        hojaVida.setApellidos(apellidos);
        if (dto.getFechaNacimiento() != null && !dto.getFechaNacimiento().isBlank()) hojaVida.setFechaNacimiento(parseLocalDate(dto.getFechaNacimiento()));
        if (dto.getDireccionResidencia() != null) hojaVida.setDireccionResidencia(dto.getDireccionResidencia());
        if (dto.getNumeroTelefono() != null) hojaVida.setTelefono(dto.getNumeroTelefono());
        if (dto.getArl() != null) hojaVida.setArl(dto.getArl());
        if (dto.getEps() != null) hojaVida.setEps(dto.getEps());
        if (dto.getAfp() != null) hojaVida.setAfp(dto.getAfp());
        if (dto.getCajaCompensacion() != null) hojaVida.setCajaCompensacion(dto.getCajaCompensacion());
        if (dto.getSalario() != null) hojaVida.setSalario(dto.getSalario());
        if (dto.getSubsidioTransporte() != null) hojaVida.setSubsidioTransporte(dto.getSubsidioTransporte());
        hojaVida.setFechaIngreso(fechaIngreso);
        if (dto.getEstado() != null && !dto.getEstado().isBlank()) {
            hojaVida.setEstado(dto.getEstado());
        } else if (hojaVida.getEstado() == null || hojaVida.getEstado().isBlank()) {
            hojaVida.setEstado("ACTIVO");
        }
        String tipoContratoVal = dto.getTipoContrato();
        if ((tipoContratoVal == null || tipoContratoVal.isBlank()) && roleEnum == Role.USER_PRACTICANTE) {
            tipoContratoVal = "Aprendizaje";
        }
        if (tipoContratoVal != null && !tipoContratoVal.isBlank()) {
            hojaVida.setTipoContrato(tipoContratoVal);
        }
        if (dto.getFechaRetiro() != null && !dto.getFechaRetiro().isBlank()) hojaVida.setFechaRetiro(parseLocalDate(dto.getFechaRetiro()));
        if (dto.getMotivoRetiro() != null) hojaVida.setMotivoRetiro(dto.getMotivoRetiro());
        if (dto.getCorreoElectronico() != null) hojaVida.setCorreoElectronico(dto.getCorreoElectronico());
        if (dto.getPesvFecha() != null) hojaVida.setPesv(dto.getPesvFecha());
        if (dto.getPerfilVacunacion() != null) hojaVida.setPerfilVacunacion(dto.getPerfilVacunacion());
        if (dto.getResponsableEvaluacionId() != null) hojaVida.setResponsableEvaluacionId(dto.getResponsableEvaluacionId());
        
        if (!cargosList.isEmpty()) hojaVida.setCargos(cargosList);
        if (!sedes.isEmpty()) hojaVida.setSedes(sedes);
        
        hojaVida.setFechaUltimaEdicion(LocalDateTime.now());
        hojaVida.setUsuarioUltimaEdicion(currentUser);

        hojaVidaRepository.save(hojaVida);

        return guardado;
    }

    @Transactional
    public void cambiarPasswordPrimerIngreso(Long usuarioId, String nuevaPassword) {
        Usuario usuario = usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new RuntimeException("Usuario no encontrado"));

        usuario.setPassword(passwordEncoder.encode(nuevaPassword));
        usuario.setRequiereCambioPassword(false);

        usuarioRepository.save(usuario);
    }

    @Transactional
    public Usuario actualizarUsuario(Long id, UsuarioRequestDTO dto) {
        Usuario usuarioExistente = usuarioRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Usuario no encontrado"));

        if (dto.getRol() != null && !dto.getRol().trim().isEmpty()) {
            Role roleEnum = parseRole(dto.getRol());
            usuarioExistente.setRol(roleEnum);
            if (usuarioExistente.getCargo() == null && roleEnum == Role.USER_PRACTICANTE && dto.getCargoId() == null) {
                cargoRepository.findByNombre("Aprendiz Sena")
                        .or(() -> cargoRepository.findByNombre("Practicante"))
                        .ifPresent(usuarioExistente::setCargo);
            }
        }

        if (dto.getPassword() != null && !dto.getPassword().isEmpty()) {
            usuarioExistente.setPassword(passwordEncoder.encode(dto.getPassword()));
        }

        Long oldCargoId = usuarioExistente.getCargo() != null ? usuarioExistente.getCargo().getId() : null;
        if (dto.getCargoId() != null) {
            Cargo cargo = cargoRepository.findById(dto.getCargoId()).orElse(null);
            if (cargo != null) {
                usuarioExistente.setCargo(cargo);
            }
        } else {
            usuarioExistente.setCargo(null);
        }

        Persona pExistente = usuarioExistente.getPersona();
        if (pExistente == null) {
            pExistente = new Persona();
            usuarioExistente.setPersona(pExistente);
        }

        pExistente.setTipoDocumento(dto.getTipoDocumento());
        pExistente.setNumeroDocumento(dto.getNumeroDocumento());
        pExistente.setPrimerNombre(dto.getPrimerNombre());
        pExistente.setSegundoNombre(dto.getSegundoNombre());
        pExistente.setPrimerApellido(dto.getPrimerApellido());
        pExistente.setSegundoApellido(dto.getSegundoApellido());
        pExistente.setFechaNacimiento(dto.getFechaNacimiento());
        pExistente.setDireccionResidencia(dto.getDireccionResidencia());
        pExistente.setNumeroTelefono(dto.getNumeroTelefono());
        pExistente.setLugarNacimiento(dto.getLugarNacimiento());
        pExistente.setCorreoElectronico(sanitizarCorreo(dto.getCorreoElectronico(), usuarioExistente.getUsername(), dto.getNumeroDocumento()));
        pExistente.setPerfilVacunacion(dto.getPerfilVacunacion());

        personaRepository.save(pExistente);
        Usuario guardado = usuarioRepository.save(usuarioExistente);

        // Actualizar/Crear Hoja de Vida asociada
        String nombres = dto.getPrimerNombre();
        if (dto.getSegundoNombre() != null && !dto.getSegundoNombre().trim().isEmpty()) {
            nombres += " " + dto.getSegundoNombre().trim();
        }
        String apellidos = dto.getPrimerApellido();
        if (dto.getSegundoApellido() != null && !dto.getSegundoApellido().trim().isEmpty()) {
            apellidos += " " + dto.getSegundoApellido().trim();
        }

        List<Sede> sedes = new ArrayList<>();
        if (dto.getSedeId() != null) {
            sedeRepository.findById(dto.getSedeId()).ifPresent(sedes::add);
        }

        LocalDate fechaIngreso = parseLocalDate(dto.getFechaIngreso());

        String currentUser = null;
        try {
            currentUser = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getName();
        } catch (Exception e) {
            currentUser = "Sistema";
        }

        HojaVida hojaVida = hojaVidaRepository.findByUsuario_Id(guardado.getId()).orElse(null);
        if (hojaVida == null && dto.getNumeroDocumento() != null && !dto.getNumeroDocumento().trim().isEmpty()) {
            hojaVida = hojaVidaRepository.findByCedula(dto.getNumeroDocumento().trim()).orElse(null);
        }
        if (hojaVida == null) {
            hojaVida = HojaVida.builder()
                    .usuario(guardado)
                    .build();
        } else {
            hojaVida.setUsuario(guardado);
        }

        if (fechaIngreso == null) {
            fechaIngreso = hojaVida.getFechaIngreso() != null ? hojaVida.getFechaIngreso() : LocalDate.now();
        }

        java.util.LinkedHashMap<Long, Cargo> cargosSync = new java.util.LinkedHashMap<>();
        if (guardado.getCargo() != null && guardado.getCargo().getId() != null) {
            cargosSync.put(guardado.getCargo().getId(), guardado.getCargo());
        }
        if (hojaVida.getCargos() != null) {
            for (Cargo existingCargo : hojaVida.getCargos()) {
                if (existingCargo != null && existingCargo.getId() != null) {
                    if (oldCargoId != null && oldCargoId.equals(existingCargo.getId())) {
                        continue;
                    }
                    cargosSync.putIfAbsent(existingCargo.getId(), existingCargo);
                }
            }
        }
        List<Cargo> cargosList = new ArrayList<>(cargosSync.values());

        hojaVida.setNombres(nombres);
        hojaVida.setApellidos(apellidos);
        hojaVida.setCedula(dto.getNumeroDocumento());
        hojaVida.setFechaNacimiento(parseLocalDate(dto.getFechaNacimiento()));
        hojaVida.setDireccionResidencia(dto.getDireccionResidencia());
        hojaVida.setTelefono(dto.getNumeroTelefono());
        hojaVida.setArl(dto.getArl());
        hojaVida.setEps(dto.getEps());
        hojaVida.setAfp(dto.getAfp());
        hojaVida.setCajaCompensacion(dto.getCajaCompensacion());
        hojaVida.setSalario(dto.getSalario());
        hojaVida.setSubsidioTransporte(dto.getSubsidioTransporte());
        hojaVida.setFechaIngreso(fechaIngreso);
        LocalDate fechaRetiroParsed = parseLocalDate(dto.getFechaRetiro());
        if (dto.getEstado() != null && !dto.getEstado().isBlank()) {
            hojaVida.setEstado(dto.getEstado().trim());
        } else if (fechaRetiroParsed != null && !fechaRetiroParsed.isAfter(LocalDate.now())) {
            hojaVida.setEstado("RETIRADO");
        }
        String tipoContratoActualizar = dto.getTipoContrato();
        if ((tipoContratoActualizar == null || tipoContratoActualizar.isBlank()) && usuarioExistente.getRol() == Role.USER_PRACTICANTE) {
            if (hojaVida.getTipoContrato() == null || hojaVida.getTipoContrato().isBlank()) {
                tipoContratoActualizar = "Aprendizaje";
            }
        }
        if (tipoContratoActualizar != null && !tipoContratoActualizar.isBlank()) {
            hojaVida.setTipoContrato(tipoContratoActualizar);
        }
        if (fechaRetiroParsed != null) {
            hojaVida.setFechaRetiro(fechaRetiroParsed);
        } else if (dto.getEstado() != null && dto.getEstado().trim().equalsIgnoreCase("ACTIVO")) {
            hojaVida.setFechaRetiro(null);
        }
        if (dto.getMotivoRetiro() != null) {
            hojaVida.setMotivoRetiro(dto.getMotivoRetiro());
        }
        hojaVida.setCorreoElectronico(sanitizarCorreo(dto.getCorreoElectronico(), usuarioExistente.getUsername(), dto.getNumeroDocumento()));
        hojaVida.setPesv(dto.getPesvFecha());
        hojaVida.setPerfilVacunacion(dto.getPerfilVacunacion());
        hojaVida.setResponsableEvaluacionId(dto.getResponsableEvaluacionId());
        hojaVida.setCargos(cargosList);
        hojaVida.setSedes(sedes);
        hojaVida.setFechaUltimaEdicion(LocalDateTime.now());
        hojaVida.setUsuarioUltimaEdicion(currentUser);

        hojaVidaRepository.save(hojaVida);

        return guardado;
    }

    @Transactional
    public void eliminarUsuario(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("ID de usuario requerido");
        }
        try {
            // 1. Obtener IDs relacionados antes de tocar cualquier cosa
            Long personaId = null;
            try {
                Object p = entityManager.createNativeQuery("SELECT persona_id FROM usuarios WHERE id = :id")
                        .setParameter("id", id)
                        .getSingleResult();
                if (p != null) personaId = ((Number) p).longValue();
            } catch (Exception ignored) {}

            List<Long> hvIds = new ArrayList<>();
            try {
                @SuppressWarnings("unchecked")
                List<Object> results = entityManager.createNativeQuery("SELECT id FROM hojas_vida WHERE usuario_id = :id")
                        .setParameter("id", id)
                        .getResultList();
                for (Object obj : results) {
                    if (obj != null) hvIds.add(((Number) obj).longValue());
                }
            } catch (Exception ignored) {}

            // Limpiar la persistencia de Hibernate para que no retenga entidades sucias en memoria
            entityManager.clear();

            // Deshabilitar temporalmente chequeos de claves foráneas con restauración garantizada en finally
            entityManager.createNativeQuery("SET FOREIGN_KEY_CHECKS = 0").executeUpdate();
            try {
                // 2. Eliminar todas las tablas hijas de la Hoja de Vida (nombres reales de @Table + parámetros seguros)
                for (Long hid : hvIds) {
                    entityManager.createNativeQuery("DELETE FROM hojas_vida_cargos WHERE hoja_vida_id = :hid").setParameter("hid", hid).executeUpdate();
                    entityManager.createNativeQuery("DELETE FROM hojas_vida_sedes WHERE hoja_vida_id = :hid").setParameter("hid", hid).executeUpdate();
                    entityManager.createNativeQuery("DELETE FROM grupo_distribucion_integrantes WHERE hoja_vida_id = :hid").setParameter("hid", hid).executeUpdate();
                    entityManager.createNativeQuery("DELETE FROM soportes WHERE hoja_vida_id = :hid").setParameter("hid", hid).executeUpdate();
                    entityManager.createNativeQuery("DELETE FROM educacion WHERE hoja_vida_id = :hid").setParameter("hid", hid).executeUpdate();
                    entityManager.createNativeQuery("DELETE FROM experiencia_laboral WHERE hoja_vida_id = :hid").setParameter("hid", hid).executeUpdate();
                    entityManager.createNativeQuery("DELETE FROM cursos WHERE hoja_vida_id = :hid").setParameter("hid", hid).executeUpdate();
                    entityManager.createNativeQuery("DELETE FROM hojas_vida_historial WHERE hoja_vida_id = :hid").setParameter("hid", hid).executeUpdate();
                    entityManager.createNativeQuery("DELETE FROM hojas_vida WHERE id = :hid").setParameter("hid", hid).executeUpdate();
                }
                entityManager.createNativeQuery("DELETE FROM hojas_vida WHERE usuario_id = :id").setParameter("id", id).executeUpdate();

                // 3. Eliminar asignaciones, permisos directos y dependencias del usuario
                entityManager.createNativeQuery("DELETE FROM usuario_permisos WHERE usuario_id = :id").setParameter("id", id).executeUpdate();
                entityManager.createNativeQuery("DELETE FROM curso_asignado WHERE usuario_id = :id").setParameter("id", id).executeUpdate();
                entityManager.createNativeQuery("DELETE FROM incapacidades WHERE usuario_id = :id").setParameter("id", id).executeUpdate();
                entityManager.createNativeQuery("UPDATE comentarios_acta SET autor_id = NULL WHERE autor_id = :id").setParameter("id", id).executeUpdate();

                // 4. Eliminar registros de vacunas asociados a la persona
                if (personaId != null) {
                    entityManager.createNativeQuery("DELETE FROM registro_vacuna WHERE persona_id = :pid").setParameter("pid", personaId).executeUpdate();
                }

                // 5. Eliminar usuario
                entityManager.createNativeQuery("DELETE FROM usuarios WHERE id = :id").setParameter("id", id).executeUpdate();

                // 6. Eliminar persona
                if (personaId != null) {
                    entityManager.createNativeQuery("DELETE FROM personas WHERE id = :pid").setParameter("pid", personaId).executeUpdate();
                }
            } finally {
                entityManager.createNativeQuery("SET FOREIGN_KEY_CHECKS = 1").executeUpdate();
            }

            // Limpiar de nuevo el EntityManager para que Hibernate no intente flush de entidades fantasmas
            entityManager.clear();

            log.info("Usuario id={} y sus dependencias han sido eliminados correctamente", id);
        } catch (Exception e) {
            log.error("Error al eliminar usuario id={}: {}", id, e.getMessage(), e);
            throw new RuntimeException("Error al eliminar usuario: " + e.getMessage(), e);
        }
    }

    private LocalDate parseLocalDate(String dateStr) {
        if (dateStr == null || dateStr.trim().isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(dateStr);
        } catch (Exception e) {
            return null;
        }
    }

    private Role parseRole(String rolStr) {
        if (rolStr == null || rolStr.trim().isEmpty()) return Role.USER;
        try {
            return Role.valueOf(rolStr.trim().toUpperCase());
        } catch (Exception e) {
            String upper = rolStr.trim().toUpperCase();
            if (upper.contains("ADMIN")) return Role.ADMIN;
            if (upper.contains("HR") || upper.contains("TRABAJADOR") || upper.contains("MANAGER")) return Role.HR_MANAGER;
            if (upper.contains("LIDER")) return Role.LIDER_DE_PROCESO;
            if (upper.contains("PRACTICANTE") || upper.contains("APRENDIZ") || upper.contains("SENA")) return Role.USER_PRACTICANTE;
            return Role.USER;
        }
    }

    public String sanitizarCorreo(String email, String username, String docNum) {
        if (email == null || email.trim().isEmpty()) return null;
        String clean = email.trim().toLowerCase();
        if (!clean.contains("@")) return null;
        String localPart = clean.split("@")[0];

        String u = username != null ? username.trim().toLowerCase() : "";
        String d = docNum != null ? docNum.trim().toLowerCase() : "";

        if (!u.isEmpty() && localPart.equals(u)) return null;
        if (!d.isEmpty() && localPart.equals(d)) return null;
        if (localPart.matches("^\\d+$")) return null;

        return email.trim();
    }
}