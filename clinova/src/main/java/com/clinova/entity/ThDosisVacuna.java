package com.clinova.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Table(
        name = "th_dosis_vacuna",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_th_dosis_unica",
                columnNames = {"documento", "nombre_vacuna", "detalle_dosis", "fecha_aplicacion"}
        ),
        indexes = @Index(name = "idx_th_dosis_doc", columnList = "documento")
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ThDosisVacuna {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String documento;

    @Column(name = "nombre_vacuna", nullable = false, length = 80)
    private String nombreVacuna;

    @Column(name = "detalle_dosis", length = 80)
    private String detalleDosis;

    @Column(name = "fecha_aplicacion", nullable = false)
    private LocalDate fechaAplicacion;

    @Column(length = 30)
    private String origen;
}
