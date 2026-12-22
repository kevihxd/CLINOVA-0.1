package com.clinova.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "sig_tratamiento_acciones",
    indexes = {
        @Index(name = "idx_sig_ta_tipo_anio", columnList = "tipo_accion, anio"),
        @Index(name = "idx_sig_ta_proceso", columnList = "proceso"),
        @Index(name = "idx_sig_ta_eficaz", columnList = "eficaz")
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SigTratamientoAccion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tipo_accion", nullable = false, length = 20)
    private String tipoAccion; // CORRECTIVA, PREVENTIVA, MEJORA

    @Column(nullable = false)
    private Integer consecutivo;

    @Column(nullable = false)
    private Integer anio;

    @Column(name = "fecha_formulacion", nullable = false)
    private LocalDate fechaFormulacion;

    @Column(nullable = false, length = 180)
    private String proceso;

    @Column(length = 120)
    private String origen;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String descripcion;

    @Column(columnDefinition = "TEXT")
    private String correccion;

    @Column(name = "analisis_causas", columnDefinition = "TEXT")
    private String analisisCausas;

    @Column(name = "plan_accion", columnDefinition = "TEXT")
    private String planAccion;

    @Column(name = "plazo_mes")
    private Integer plazoMes;

    @Column(name = "plazo_anio")
    private Integer plazoAnio;

    @Column(length = 180)
    private String responsable;

    @Column(name = "fecha_cierre")
    private LocalDate fechaCierre;

    @Column(length = 20)
    @Builder.Default
    private String eficaz = "PENDIENTE"; // PENDIENTE, SI, NO

    @Column(name = "verificacion_eficacia", columnDefinition = "TEXT")
    private String verificacionEficacia;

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
        if (this.eficaz == null || this.eficaz.isBlank()) this.eficaz = "PENDIENTE";
        if (this.anio == null && this.fechaFormulacion != null) this.anio = this.fechaFormulacion.getYear();
        if (this.anio == null) this.anio = LocalDate.now().getYear();
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
