package com.clinova.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "vacantes_auditoria")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VacanteAuditoria {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "vacante_id")
    private Long vacanteId;

    @Column(name = "postulacion_id")
    private Long postulacionId;

    @Column(nullable = false, length = 60)
    private String accion;

    @Column(columnDefinition = "TEXT")
    private String detalle;

    @Column(length = 120)
    private String usuario;

    @Column(nullable = false)
    private LocalDateTime fecha;

    @PrePersist
    public void onCreate() {
        if (this.fecha == null) this.fecha = LocalDateTime.now();
    }
}
