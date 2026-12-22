package com.clinova.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(
    name = "sig_gestion_cambio_actividades",
    indexes = {
        @Index(name = "idx_sig_gca_cambio", columnList = "cambio_id")
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SigGestionCambioActividad {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cambio_id", nullable = false)
    private SigGestionCambio cambio;

    @Column(nullable = false)
    @Builder.Default
    private Integer orden = 1;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String actividad;

    @Column(length = 180)
    private String responsable;

    @Column(length = 180)
    private String recursos;

    @Column(name = "fecha_limite", length = 80)
    private String fechaLimite;

    @Column(name = "fecha_seguimiento", length = 80)
    private String fechaSeguimiento;

    @Column(columnDefinition = "TEXT")
    private String resultados;
}
