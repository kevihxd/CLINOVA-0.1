package com.clinova.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "sig_riesgo_administrativo",
    indexes = {
        @Index(name = "idx_sig_ra_anio", columnList = "anio"),
        @Index(name = "idx_sig_ra_proceso", columnList = "proceso"),
        @Index(name = "idx_sig_ra_nivel_res", columnList = "nivel_residual")
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SigRiesgoAdministrativo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Integer anio;

    @Column(nullable = false, length = 180)
    private String proceso;

    @Column(name = "factor_riesgo", length = 200)
    private String factorRiesgo;

    @Column(name = "tipo_riesgo", nullable = false, length = 20)
    @Builder.Default
    private String tipoRiesgo = "INTERNO"; // INTERNO, EXTERNO

    @Column(columnDefinition = "TEXT")
    private String causa;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String riesgo;

    @Column(name = "posibles_consecuencias", columnDefinition = "TEXT")
    private String posiblesConsecuencias;

    @Column(name = "prob_inherente", nullable = false)
    private Integer probInherente; // 1..5

    @Column(name = "impacto_inherente", nullable = false)
    private Integer impactoInherente; // 1..5

    @Column(name = "nivel_inherente", length = 5)
    private String nivelInherente; // B, M, A, E

    @Column(name = "descripcion_controles", columnDefinition = "TEXT")
    private String descripcionControles;

    @Column(name = "estado_control", length = 40)
    private String estadoControl; // NO_EXISTE, NO_EFECTIVO, NO_DOCUMENTADO, DOCUMENTADO_EFECTIVO

    @Column(name = "prob_residual")
    private Integer probResidual; // 1..5

    @Column(name = "impacto_residual")
    private Integer impactoResidual; // 1..5

    @Column(name = "nivel_residual", length = 5)
    private String nivelResidual; // B, M, A, E

    @Column(length = 120)
    private String tratamiento;

    @Column(columnDefinition = "TEXT")
    private String acciones;

    @Column(length = 180)
    private String responsable;

    @Column(columnDefinition = "TEXT")
    private String seguimiento;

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
        if (this.tipoRiesgo == null || this.tipoRiesgo.isBlank()) this.tipoRiesgo = "INTERNO";
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
