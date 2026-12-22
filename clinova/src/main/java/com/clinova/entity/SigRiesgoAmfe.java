package com.clinova.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "sig_riesgo_amfe",
    indexes = {
        @Index(name = "idx_sig_amfe_anio", columnList = "anio"),
        @Index(name = "idx_sig_amfe_proceso", columnList = "proceso"),
        @Index(name = "idx_sig_amfe_prio", columnList = "criticidad_prioridad")
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SigRiesgoAmfe {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Integer anio;

    @Column(nullable = false, length = 180)
    private String proceso;

    @Column(name = "actividad_componente", length = 220)
    private String actividadComponente;

    @Column(name = "modo_falla", columnDefinition = "TEXT", nullable = false)
    private String modoFalla;

    @Column(name = "factor_contributivo", length = 200)
    private String factorContributivo;

    @Column(name = "causas_falla", columnDefinition = "TEXT")
    private String causasFalla;

    @Column(name = "efecto_usuario", columnDefinition = "TEXT")
    private String efectoUsuario;

    @Column(name = "tipo_barrera", length = 150)
    private String tipoBarrera;

    @Column(name = "barrera_propuesta", columnDefinition = "TEXT")
    private String barreraPropuesta;

    @Column(name = "severidad_is", nullable = false)
    private Integer severidadIs; // 1, 4, 7, 10

    @Column(name = "frecuencia_if", nullable = false)
    private Integer frecuenciaIf; // 1, 2, 3, 4

    @Column(name = "deteccion_ipd", nullable = false)
    private Integer deteccionIpd; // 1, 4, 7, 10

    @Column(name = "criticidad_valor")
    private Integer criticidadValor;

    @Column(name = "criticidad_prioridad", length = 30)
    private String criticidadPrioridad; // PRIORIDAD A, PRIORIDAD B, PRIORIDAD C

    @Column(name = "accion_preventiva", columnDefinition = "TEXT")
    private String accionPreventiva;

    @Column(length = 180)
    private String responsable;

    @Column(name = "fecha_accion")
    private LocalDate fechaAccion;

    @Column(name = "monitoreo_indicador", length = 220)
    private String monitoreoIndicador;

    @Column(name = "monitoreo_fecha_medicion")
    private LocalDate monitoreoFechaMedicion;

    @Column(name = "monitoreo_resultado", length = 180)
    private String monitoreoResultado;

    @Column(name = "monitoreo_cual_fecha")
    private LocalDate monitoreoCualFecha;

    @Column(name = "monitoreo_cual_descripcion", columnDefinition = "TEXT")
    private String monitoreoCualDescripcion;

    @Column(name = "fecha_monitoreo_lider")
    private LocalDate fechaMonitoreoLider;

    @Column(name = "riesgo_materializado", length = 20)
    @Builder.Default
    private String riesgoMaterializado = "PENDIENTE"; // PENDIENTE, SI, NO

    @Column(name = "nueva_severidad")
    private Integer nuevaSeveridad;

    @Column(name = "nueva_frecuencia")
    private Integer nuevaFrecuencia;

    @Column(name = "nueva_deteccion")
    private Integer nuevaDeteccion;

    @Column(name = "nueva_criticidad_valor")
    private Integer nuevaCriticidadValor;

    @Column(name = "nueva_prioridad", length = 30)
    private String nuevaPrioridad;

    @Column(name = "creado_por", length = 120)
    private String creadoPor;

    @Column(name = "actualizado_por", length = 120)
    private String actualizadoPor;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    public void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.createdAt == null) this.createdAt = now;
        this.updatedAt = now;
        if (this.anio == null) this.anio = LocalDate.now().getYear();
        if (this.riesgoMaterializado == null || this.riesgoMaterializado.isBlank()) {
            this.riesgoMaterializado = "PENDIENTE";
        }
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
