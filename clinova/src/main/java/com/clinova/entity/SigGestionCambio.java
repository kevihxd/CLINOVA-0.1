package com.clinova.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
    name = "sig_gestion_cambio",
    indexes = {
        @Index(name = "idx_sig_gc_fecha", columnList = "fecha_elaboracion"),
        @Index(name = "idx_sig_gc_proceso", columnList = "proceso"),
        @Index(name = "idx_sig_gc_estado", columnList = "estado")
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SigGestionCambio {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 220)
    private String titulo;

    @Column(length = 180)
    private String proceso;

    @Column(name = "fecha_elaboracion", nullable = false)
    private LocalDate fechaElaboracion;

    @Column(length = 30)
    @Builder.Default
    private String estado = "PLANEACION"; // PLANEACION, EJECUCION, SEGUIMIENTO, CERRADO

    @Column(name = "descripcion_cambio", columnDefinition = "TEXT", nullable = false)
    private String descripcionCambio;

    @Column(columnDefinition = "TEXT")
    private String proposito;

    @Column(columnDefinition = "TEXT")
    private String consecuencias;

    @Column(name = "requisito_legal", columnDefinition = "TEXT")
    private String requisitoLegal;

    @Column(name = "impactos_generales", columnDefinition = "TEXT")
    private String impactosGenerales;

    @Column(name = "ext_impacto_financiero", columnDefinition = "TEXT")
    private String extImpactoFinanciero;

    @Column(name = "ext_impacto_imagen", columnDefinition = "TEXT")
    private String extImpactoImagen;

    @Column(name = "ext_impacto_comunidad", columnDefinition = "TEXT")
    private String extImpactoComunidad;

    @Column(name = "int_personal", columnDefinition = "TEXT")
    private String intPersonal;

    @Column(name = "int_impacto_financiero", columnDefinition = "TEXT")
    private String intImpactoFinanciero;

    @Column(name = "int_impacto_estrategia", columnDefinition = "TEXT")
    private String intImpactoEstrategia;

    @Column(name = "int_impacto_procesos", columnDefinition = "TEXT")
    private String intImpactoProcesos;

    @OneToMany(mappedBy = "cambio", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("orden ASC")
    @Builder.Default
    private List<SigGestionCambioRiesgo> riesgos = new ArrayList<>();

    @OneToMany(mappedBy = "cambio", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("orden ASC")
    @Builder.Default
    private List<SigGestionCambioActividad> actividades = new ArrayList<>();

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
        if (this.fechaElaboracion == null) this.fechaElaboracion = LocalDate.now();
        if (this.estado == null || this.estado.isBlank()) this.estado = "PLANEACION";
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
