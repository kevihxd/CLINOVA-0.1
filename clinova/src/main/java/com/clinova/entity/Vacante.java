package com.clinova.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "vacantes")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Vacante {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String codigo;

    @Column(nullable = false, length = 180)
    private String titulo;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "cargo_id")
    @JsonIgnoreProperties({"hibernateLazyInitializer", "handler", "permisos", "reportaA", "areaSemaforizacion"})
    private Cargo cargo;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "sede_id")
    @JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
    private Sede sede;

    @Column(name = "tipo_contrato", length = 80)
    private String tipoContrato;

    @Column(length = 40)
    private String modalidad; // PRESENCIAL, HIBRIDO, VIRTUAL

    @Column(name = "numero_cupos", nullable = false)
    @Builder.Default
    private Integer numeroCupos = 1;

    @Column(columnDefinition = "TEXT")
    private String descripcion;

    @Column(columnDefinition = "TEXT")
    private String requisitos;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String estado = "ABIERTA"; // ABIERTA, PAUSADA, CERRADA

    @Column(name = "fecha_apertura")
    private LocalDate fechaApertura;

    @Column(name = "fecha_cierre_estimada")
    private LocalDate fechaCierreEstimada;

    @Column(name = "fecha_cierre_real")
    private LocalDateTime fechaCierreReal;

    @Column(name = "creado_por", length = 120)
    private String creadoPor;

    @Column(name = "fecha_creacion", nullable = false)
    private LocalDateTime fechaCreacion;

    @Column(name = "fecha_actualizacion")
    private LocalDateTime fechaActualizacion;

    @PrePersist
    public void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.fechaCreacion == null) this.fechaCreacion = now;
        if (this.fechaApertura == null) this.fechaApertura = LocalDate.now();
        if (this.estado == null || this.estado.isBlank()) this.estado = "ABIERTA";
        if (this.numeroCupos == null || this.numeroCupos < 1) this.numeroCupos = 1;
        this.fechaActualizacion = now;
    }

    @PreUpdate
    public void onUpdate() {
        this.fechaActualizacion = LocalDateTime.now();
    }
}
