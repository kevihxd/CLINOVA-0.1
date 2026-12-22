package com.clinova.service;

import com.clinova.entity.*;
import com.clinova.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class SigService {

    private final SigTratamientoAccionRepository tratamientoRepo;
    private final SigRiesgoAdministrativoRepository riesgoAdminRepo;
    private final SigRiesgoAmfeRepository amfeRepo;
    private final SigIndicadorRepository indicadorRepo;
    private final SigGestionCambioRepository cambioRepo;

    // =========================================================================
    // 1. TRATAMIENTO DE ACCIONES (PGC-FO-04)
    // =========================================================================

    @Transactional(readOnly = true)
    public List<SigTratamientoAccion> listarAcciones(Integer anio, String proceso, String tipoAccion, String eficaz) {
        return tratamientoRepo.findAllByOrderByAnioDescTipoAccionAscConsecutivoAsc().stream()
                .filter(a -> anio == null || Objects.equals(a.getAnio(), anio))
                .filter(a -> proceso == null || proceso.isBlank() || equalsNorm(a.getProceso(), proceso))
                .filter(a -> tipoAccion == null || tipoAccion.isBlank() || tipoAccion.equalsIgnoreCase(a.getTipoAccion()))
                .filter(a -> eficaz == null || eficaz.isBlank() || eficaz.equalsIgnoreCase(a.getEficaz()))
                .toList();
    }

    @Transactional
    public SigTratamientoAccion guardarAccion(Long id, SigTratamientoAccion payload, String username) {
        SigTratamientoAccion entity = (id != null)
                ? tratamientoRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("Acción no encontrada: " + id))
                : new SigTratamientoAccion();

        String tipo = normalizeTipoAccion(payload.getTipoAccion());
        LocalDate fechaForm = payload.getFechaFormulacion() != null ? payload.getFechaFormulacion() : LocalDate.now();
        int anio = payload.getAnio() != null ? payload.getAnio() : fechaForm.getYear();

        Integer consecutivo = payload.getConsecutivo();
        if (consecutivo == null || consecutivo <= 0) {
            if (id != null && entity.getConsecutivo() != null && tipo.equals(entity.getTipoAccion()) && Objects.equals(anio, entity.getAnio())) {
                consecutivo = entity.getConsecutivo();
            } else {
                Integer max = tratamientoRepo.findMaxConsecutivoByTipoAndAnio(tipo, anio);
                consecutivo = (max != null ? max : 0) + 1;
            }
        }

        entity.setTipoAccion(tipo);
        entity.setConsecutivo(consecutivo);
        entity.setAnio(anio);
        entity.setFechaFormulacion(fechaForm);
        entity.setProceso(payload.getProceso() != null ? payload.getProceso().trim() : "GESTIÓN DE CALIDAD");
        entity.setOrigen(payload.getOrigen());
        entity.setDescripcion(payload.getDescripcion() != null ? payload.getDescripcion().trim() : "");
        entity.setCorreccion(payload.getCorreccion());
        entity.setAnalisisCausas("MEJORA".equals(tipo) ? null : payload.getAnalisisCausas());
        entity.setPlanAccion(payload.getPlanAccion());
        entity.setPlazoMes(payload.getPlazoMes());
        entity.setPlazoAnio(payload.getPlazoAnio());
        entity.setResponsable(payload.getResponsable());
        entity.setFechaCierre(payload.getFechaCierre());
        entity.setEficaz(normalizeEficaz(payload.getEficaz()));
        entity.setVerificacionEficacia(payload.getVerificacionEficacia());
        if (entity.getCreadoPor() == null) entity.setCreadoPor(username);
        entity.setActualizadoPor(username);

        return tratamientoRepo.save(entity);
    }

    @Transactional
    public void eliminarAccion(Long id) {
        if (!tratamientoRepo.existsById(id)) throw new IllegalArgumentException("Acción no encontrada: " + id);
        tratamientoRepo.deleteById(id);
    }

    // =========================================================================
    // 2. RIESGO ADMINISTRATIVO (PGC-FO-11)
    // =========================================================================

    private static final String[][] MATRIZ_5X5 = {
            {"B", "B", "M", "A", "A"}, // Prob 1 (Raro)
            {"B", "B", "M", "A", "E"}, // Prob 2 (Improbable)
            {"B", "M", "A", "E", "E"}, // Prob 3 (Posible)
            {"M", "A", "A", "E", "E"}, // Prob 4 (Probable)
            {"A", "A", "E", "E", "E"}  // Prob 5 (Casi Seguro)
    };

    public static String calcularNivelRiesgoAdmin(Integer prob, Integer impacto) {
        if (prob == null || impacto == null) return null;
        int p = Math.max(1, Math.min(5, prob));
        int i = Math.max(1, Math.min(5, impacto));
        return MATRIZ_5X5[p - 1][i - 1];
    }

    public static String sugerirTratamientoAdmin(String nivel) {
        if (nivel == null) return null;
        return switch (nivel.toUpperCase()) {
            case "B" -> "Asumir el riesgo";
            case "M" -> "Reducir el riesgo";
            case "A" -> "Reducir, evitar, compartir o transferir";
            case "E" -> "Reducir, evitar, compartir o transferir (Prioritario)";
            default -> null;
        };
    }

    @Transactional(readOnly = true)
    public List<SigRiesgoAdministrativo> listarRiesgosAdmin(Integer anio, String proceso, String nivelResidual) {
        return riesgoAdminRepo.findAllByOrderByAnioDescProcesoAscIdAsc().stream()
                .filter(r -> anio == null || Objects.equals(r.getAnio(), anio))
                .filter(r -> proceso == null || proceso.isBlank() || equalsNorm(r.getProceso(), proceso))
                .filter(r -> nivelResidual == null || nivelResidual.isBlank() || nivelResidual.equalsIgnoreCase(r.getNivelResidual()))
                .toList();
    }

    @Transactional
    public SigRiesgoAdministrativo guardarRiesgoAdmin(Long id, SigRiesgoAdministrativo payload, String username) {
        SigRiesgoAdministrativo entity = (id != null)
                ? riesgoAdminRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("Riesgo administrativo no encontrado: " + id))
                : new SigRiesgoAdministrativo();

        int probInh = clamp(payload.getProbInherente(), 1, 5, 1);
        int impInh = clamp(payload.getImpactoInherente(), 1, 5, 1);
        String nivelInh = calcularNivelRiesgoAdmin(probInh, impInh);

        Integer probRes = payload.getProbResidual() != null ? clamp(payload.getProbResidual(), 1, 5, probInh) : probInh;
        Integer impRes = payload.getImpactoResidual() != null ? clamp(payload.getImpactoResidual(), 1, 5, impInh) : impInh;
        String nivelRes = calcularNivelRiesgoAdmin(probRes, impRes);

        entity.setAnio(payload.getAnio() != null ? payload.getAnio() : LocalDate.now().getYear());
        entity.setProceso(payload.getProceso() != null ? payload.getProceso().trim() : "GESTIÓN DE CALIDAD");
        entity.setFactorRiesgo(payload.getFactorRiesgo());
        entity.setTipoRiesgo("EXTERNO".equalsIgnoreCase(payload.getTipoRiesgo()) ? "EXTERNO" : "INTERNO");
        entity.setCausa(payload.getCausa());
        entity.setRiesgo(payload.getRiesgo() != null ? payload.getRiesgo().trim() : "");
        entity.setPosiblesConsecuencias(payload.getPosiblesConsecuencias());
        entity.setProbInherente(probInh);
        entity.setImpactoInherente(impInh);
        entity.setNivelInherente(nivelInh);
        entity.setDescripcionControles(payload.getDescripcionControles());
        entity.setEstadoControl(payload.getEstadoControl());
        entity.setProbResidual(probRes);
        entity.setImpactoResidual(impRes);
        entity.setNivelResidual(nivelRes);
        entity.setTratamiento(payload.getTratamiento() != null && !payload.getTratamiento().isBlank()
                ? payload.getTratamiento() : sugerirTratamientoAdmin(nivelRes));
        entity.setAcciones(payload.getAcciones());
        entity.setResponsable(payload.getResponsable());
        entity.setSeguimiento(payload.getSeguimiento());
        if (entity.getCreadoPor() == null) entity.setCreadoPor(username);
        entity.setActualizadoPor(username);

        return riesgoAdminRepo.save(entity);
    }

    @Transactional
    public void eliminarRiesgoAdmin(Long id) {
        if (!riesgoAdminRepo.existsById(id)) throw new IllegalArgumentException("Riesgo administrativo no encontrado: " + id);
        riesgoAdminRepo.deleteById(id);
    }

    // =========================================================================
    // 3. RIESGO ASISTENCIAL AMFE (PGSP-FO-55)
    // =========================================================================

    public static String calcularPrioridadAmfe(Integer valor) {
        if (valor == null) return null;
        if (valor >= 21) return "PRIORIDAD A";
        if (valor >= 11) return "PRIORIDAD B";
        return "PRIORIDAD C";
    }

    @Transactional(readOnly = true)
    public List<SigRiesgoAmfe> listarAmfe(Integer anio, String proceso, String prioridad) {
        return amfeRepo.findAllByOrderByAnioDescProcesoAscIdAsc().stream()
                .filter(r -> anio == null || Objects.equals(r.getAnio(), anio))
                .filter(r -> proceso == null || proceso.isBlank() || equalsNorm(r.getProceso(), proceso))
                .filter(r -> prioridad == null || prioridad.isBlank() || prioridad.equalsIgnoreCase(r.getCriticidadPrioridad()))
                .toList();
    }

    @Transactional
    public SigRiesgoAmfe guardarAmfe(Long id, SigRiesgoAmfe payload, String username) {
        SigRiesgoAmfe entity = (id != null)
                ? amfeRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("Registro AMFE no encontrado: " + id))
                : new SigRiesgoAmfe();

        int is = payload.getSeveridadIs() != null ? payload.getSeveridadIs() : 1;
        int ifr = payload.getFrecuenciaIf() != null ? payload.getFrecuenciaIf() : 1;
        int ipd = payload.getDeteccionIpd() != null ? payload.getDeteccionIpd() : 1;
        int crit = is + ifr + ipd;

        entity.setAnio(payload.getAnio() != null ? payload.getAnio() : LocalDate.now().getYear());
        entity.setProceso(payload.getProceso() != null ? payload.getProceso().trim() : "SEGURIDAD DEL PACIENTE");
        entity.setActividadComponente(payload.getActividadComponente());
        entity.setModoFalla(payload.getModoFalla() != null ? payload.getModoFalla().trim() : "");
        entity.setFactorContributivo(payload.getFactorContributivo());
        entity.setCausasFalla(payload.getCausasFalla());
        entity.setEfectoUsuario(payload.getEfectoUsuario());
        entity.setTipoBarrera(payload.getTipoBarrera());
        entity.setBarreraPropuesta(payload.getBarreraPropuesta());
        entity.setSeveridadIs(is);
        entity.setFrecuenciaIf(ifr);
        entity.setDeteccionIpd(ipd);
        entity.setCriticidadValor(crit);
        entity.setCriticidadPrioridad(calcularPrioridadAmfe(crit));
        entity.setAccionPreventiva(payload.getAccionPreventiva());
        entity.setResponsable(payload.getResponsable());
        entity.setFechaAccion(payload.getFechaAccion());
        entity.setMonitoreoIndicador(payload.getMonitoreoIndicador());
        entity.setMonitoreoFechaMedicion(payload.getMonitoreoFechaMedicion());
        entity.setMonitoreoResultado(payload.getMonitoreoResultado());
        entity.setMonitoreoCualFecha(payload.getMonitoreoCualFecha());
        entity.setMonitoreoCualDescripcion(payload.getMonitoreoCualDescripcion());
        entity.setFechaMonitoreoLider(payload.getFechaMonitoreoLider());
        entity.setRiesgoMaterializado(normalizeEficaz(payload.getRiesgoMaterializado()));

        entity.setNuevaSeveridad(payload.getNuevaSeveridad());
        entity.setNuevaFrecuencia(payload.getNuevaFrecuencia());
        entity.setNuevaDeteccion(payload.getNuevaDeteccion());
        if (payload.getNuevaSeveridad() != null && payload.getNuevaFrecuencia() != null && payload.getNuevaDeteccion() != null) {
            int nuevaCrit = payload.getNuevaSeveridad() + payload.getNuevaFrecuencia() + payload.getNuevaDeteccion();
            entity.setNuevaCriticidadValor(nuevaCrit);
            entity.setNuevaPrioridad(calcularPrioridadAmfe(nuevaCrit));
        } else {
            entity.setNuevaCriticidadValor(null);
            entity.setNuevaPrioridad(null);
        }

        if (entity.getCreadoPor() == null) entity.setCreadoPor(username);
        entity.setActualizadoPor(username);
        return amfeRepo.save(entity);
    }

    @Transactional
    public void eliminarAmfe(Long id) {
        if (!amfeRepo.existsById(id)) throw new IllegalArgumentException("Registro AMFE no encontrado: " + id);
        amfeRepo.deleteById(id);
    }

    // =========================================================================
    // 4. INDICADORES (PXXX-IND-01)
    // =========================================================================

    @Transactional(readOnly = true)
    public List<SigIndicador> listarIndicadores(Integer anio, String proceso) {
        return indicadorRepo.findAllByOrderByAnioDescProcesoAscCodigoAsc().stream()
                .filter(i -> anio == null || Objects.equals(i.getAnio(), anio))
                .filter(i -> proceso == null || proceso.isBlank() || equalsNorm(i.getProceso(), proceso))
                .toList();
    }

    @Transactional(readOnly = true)
    public SigIndicador obtenerIndicador(Long id) {
        return indicadorRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Indicador no encontrado: " + id));
    }

    @Transactional
    public SigIndicador guardarIndicador(Long id, SigIndicador payload, String username) {
        SigIndicador entity = (id != null)
                ? indicadorRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("Indicador no encontrado: " + id))
                : new SigIndicador();

        entity.setCodigo(payload.getCodigo() != null && !payload.getCodigo().isBlank() ? payload.getCodigo().trim().toUpperCase() : "PXXX-IND-01");
        entity.setProceso(payload.getProceso() != null ? payload.getProceso().trim() : "GESTIÓN DE CALIDAD");
        entity.setFechaAprobacion(payload.getFechaAprobacion());
        entity.setVersion(payload.getVersion() != null && !payload.getVersion().isBlank() ? payload.getVersion().trim() : "01");
        entity.setAnio(payload.getAnio() != null ? payload.getAnio() : LocalDate.now().getYear());
        entity.setObjetivoEstrategico(payload.getObjetivoEstrategico());
        entity.setTipoEje(payload.getTipoEje() != null ? payload.getTipoEje().toUpperCase() : "CALIDAD");
        entity.setNombreIndicador(payload.getNombreIndicador() != null ? payload.getNombreIndicador().trim() : "");
        entity.setIndiceFormula(payload.getIndiceFormula());
        entity.setMeta(payload.getMeta());
        entity.setUnidad(payload.getUnidad() != null ? payload.getUnidad().toUpperCase() : "PORCENTAJE");
        entity.setSentido(payload.getSentido() != null ? payload.getSentido().toUpperCase() : "MAYOR_MEJOR");
        entity.setRangoExcelente(payload.getRangoExcelente() != null ? payload.getRangoExcelente() : "90% - 100%");
        entity.setRangoBueno(payload.getRangoBueno() != null ? payload.getRangoBueno() : "80% - 89%");
        entity.setRangoAceptable(payload.getRangoAceptable() != null ? payload.getRangoAceptable() : "70% - 79%");
        entity.setRangoCritico(payload.getRangoCritico() != null ? payload.getRangoCritico() : "Menos de 70%");
        entity.setVariable1Nombre(payload.getVariable1Nombre());
        entity.setVariable2Nombre(payload.getVariable2Nombre());
        entity.setFuenteInformacion(payload.getFuenteInformacion());
        entity.setFrecuenciaMedicion(payload.getFrecuenciaMedicion() != null ? payload.getFrecuenciaMedicion() : "Mensual");
        entity.setResponsableMedicion(payload.getResponsableMedicion());

        if (entity.getCreadoPor() == null) entity.setCreadoPor(username);
        entity.setActualizadoPor(username);

        // Sincronizar las 12 mediciones mensuales (mes 1..12)
        Map<Integer, SigIndicadorMedicion> incoming = new HashMap<>();
        if (payload.getMediciones() != null) {
            for (SigIndicadorMedicion m : payload.getMediciones()) {
                if (m.getMes() != null && m.getMes() >= 1 && m.getMes() <= 12) {
                    incoming.put(m.getMes(), m);
                }
            }
        }

        entity.getMediciones().clear();
        boolean isPct = "PORCENTAJE".equalsIgnoreCase(entity.getUnidad());
        for (int mes = 1; mes <= 12; mes++) {
            SigIndicadorMedicion src = incoming.get(mes);
            Double v1 = src != null ? src.getVariable1Valor() : null;
            Double v2 = src != null ? src.getVariable2Valor() : null;
            Double res = null;
            if (v1 != null && v2 != null && v2 != 0.0) {
                res = Math.round((isPct ? (v1 / v2) * 100.0 : (v1 / v2)) * 100.0) / 100.0;
            }
            SigIndicadorMedicion med = SigIndicadorMedicion.builder()
                    .indicador(entity)
                    .mes(mes)
                    .variable1Valor(v1)
                    .variable2Valor(v2)
                    .resultadoValor(res)
                    .analisis(src != null ? src.getAnalisis() : null)
                    .build();
            entity.getMediciones().add(med);
        }

        return indicadorRepo.save(entity);
    }

    @Transactional
    public void eliminarIndicador(Long id) {
        if (!indicadorRepo.existsById(id)) throw new IllegalArgumentException("Indicador no encontrado: " + id);
        indicadorRepo.deleteById(id);
    }

    // =========================================================================
    // 5. GESTIÓN DEL CAMBIO (PGC-FO-14)
    // =========================================================================

    @Transactional(readOnly = true)
    public List<SigGestionCambio> listarCambios(String proceso, String estado) {
        List<SigGestionCambio> all = cambioRepo.findAllByOrderByFechaElaboracionDescIdDesc();
        List<SigGestionCambio> filtered = all.stream()
                .filter(c -> proceso == null || proceso.isBlank() || equalsNorm(c.getProceso(), proceso))
                .filter(c -> estado == null || estado.isBlank() || estado.equalsIgnoreCase(c.getEstado()))
                .toList();
        // Inicializar colecciones dentro de la transacción de lectura (evita LazyInitializationException y MultipleBagFetch)
        for (SigGestionCambio c : filtered) {
            c.getRiesgos().size();
            c.getActividades().size();
        }
        return filtered;
    }

    @Transactional(readOnly = true)
    public SigGestionCambio obtenerCambio(Long id) {
        SigGestionCambio c = cambioRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Gestión del cambio no encontrada: " + id));
        c.getRiesgos().size();
        c.getActividades().size();
        return c;
    }

    @Transactional
    public SigGestionCambio guardarCambio(Long id, SigGestionCambio payload, String username) {
        SigGestionCambio entity = (id != null)
                ? cambioRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("Gestión del cambio no encontrada: " + id))
                : new SigGestionCambio();

        entity.setTitulo(payload.getTitulo() != null ? payload.getTitulo().trim() : "Cambio SIG");
        entity.setProceso(payload.getProceso());
        entity.setFechaElaboracion(payload.getFechaElaboracion() != null ? payload.getFechaElaboracion() : LocalDate.now());
        entity.setEstado(payload.getEstado() != null && !payload.getEstado().isBlank() ? payload.getEstado().toUpperCase() : "PLANEACION");
        entity.setDescripcionCambio(payload.getDescripcionCambio() != null ? payload.getDescripcionCambio().trim() : "");
        entity.setProposito(payload.getProposito());
        entity.setConsecuencias(payload.getConsecuencias());
        entity.setRequisitoLegal(payload.getRequisitoLegal());
        entity.setImpactosGenerales(payload.getImpactosGenerales());
        entity.setExtImpactoFinanciero(payload.getExtImpactoFinanciero());
        entity.setExtImpactoImagen(payload.getExtImpactoImagen());
        entity.setExtImpactoComunidad(payload.getExtImpactoComunidad());
        entity.setIntPersonal(payload.getIntPersonal());
        entity.setIntImpactoFinanciero(payload.getIntImpactoFinanciero());
        entity.setIntImpactoEstrategia(payload.getIntImpactoEstrategia());
        entity.setIntImpactoProcesos(payload.getIntImpactoProcesos());

        if (entity.getCreadoPor() == null) entity.setCreadoPor(username);
        entity.setActualizadoPor(username);

        entity.getRiesgos().clear();
        if (payload.getRiesgos() != null) {
            int ord = 1;
            for (SigGestionCambioRiesgo r : payload.getRiesgos()) {
                if ((r.getRiesgo() == null || r.getRiesgo().isBlank()) && (r.getPlanAccion() == null || r.getPlanAccion().isBlank())) {
                    continue;
                }
                entity.getRiesgos().add(SigGestionCambioRiesgo.builder()
                        .cambio(entity)
                        .orden(ord++)
                        .riesgo(r.getRiesgo() != null ? r.getRiesgo().trim() : "")
                        .planAccion(r.getPlanAccion() != null ? r.getPlanAccion().trim() : "")
                        .build());
            }
        }

        entity.getActividades().clear();
        if (payload.getActividades() != null) {
            int ord = 1;
            for (SigGestionCambioActividad a : payload.getActividades()) {
                if (a.getActividad() == null || a.getActividad().isBlank()) continue;
                entity.getActividades().add(SigGestionCambioActividad.builder()
                        .cambio(entity)
                        .orden(ord++)
                        .actividad(a.getActividad().trim())
                        .responsable(a.getResponsable())
                        .recursos(a.getRecursos())
                        .fechaLimite(a.getFechaLimite())
                        .fechaSeguimiento(a.getFechaSeguimiento())
                        .resultados(a.getResultados())
                        .build());
            }
        }

        SigGestionCambio saved = cambioRepo.save(entity);
        saved.getRiesgos().size();
        saved.getActividades().size();
        return saved;
    }

    @Transactional
    public void eliminarCambio(Long id) {
        if (!cambioRepo.existsById(id)) throw new IllegalArgumentException("Gestión del cambio no encontrada: " + id);
        cambioRepo.deleteById(id);
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    private String normalizeTipoAccion(String tipo) {
        if (tipo == null) return "CORRECTIVA";
        String u = tipo.trim().toUpperCase();
        if (u.startsWith("PREV") || u.equals("AP")) return "PREVENTIVA";
        if (u.startsWith("MEJ") || u.equals("AM")) return "MEJORA";
        return "CORRECTIVA";
    }

    private String normalizeEficaz(String v) {
        if (v == null || v.isBlank()) return "PENDIENTE";
        String u = v.trim().toUpperCase();
        if (u.equals("SI") || u.equals("SÍ")) return "SI";
        if (u.equals("NO")) return "NO";
        return "PENDIENTE";
    }

    private int clamp(Integer val, int min, int max, int def) {
        if (val == null) return def;
        return Math.max(min, Math.min(max, val));
    }

    private boolean equalsNorm(String a, String b) {
        if (a == null || b == null) return false;
        return a.trim().equalsIgnoreCase(b.trim());
    }
}
