package com.clinova.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(
    name = "sig_indicador_mediciones",
    indexes = {
        @Index(name = "idx_sig_ind_med_ind", columnList = "indicador_id, mes")
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SigIndicadorMedicion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "indicador_id", nullable = false)
    private SigIndicador indicador;

    @Column(nullable = false)
    private Integer mes; // 1..12

    @Column(name = "variable1_valor")
    private Double variable1Valor;

    @Column(name = "variable2_valor")
    private Double variable2Valor;

    @Column(name = "resultado_valor")
    private Double resultadoValor;

    @Column(columnDefinition = "TEXT")
    private String analisis;
}
