package com.clinova.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(
    name = "sig_gestion_cambio_riesgos",
    indexes = {
        @Index(name = "idx_sig_gcr_cambio", columnList = "cambio_id")
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SigGestionCambioRiesgo {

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
    private String riesgo;

    @Column(name = "plan_accion", columnDefinition = "TEXT", nullable = false)
    private String planAccion;
}
