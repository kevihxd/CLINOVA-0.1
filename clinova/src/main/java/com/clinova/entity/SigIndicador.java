package com.clinova.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
    name = "sig_indicadores",
    indexes = {
        @Index(name = "idx_sig_ind_anio", columnList = "anio"),
        @Index(name = "idx_sig_ind_proceso", columnList = "proceso"),
        @Index(name = "idx_sig_ind_codigo", columnList = "codigo")
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SigIndicador {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 60)
    private String codigo;

    @Column(nullable = false, length = 180)
    private String proceso;

    @Column(name = "fecha_aprobacion")
    private LocalDate fechaAprobacion;

    @Column(length = 20)
    @Builder.Default
    private String version = "01";

    @Column(nullable = false)
    private Integer anio;

    @Column(name = "objetivo_estrategico", columnDefinition = "TEXT")
    private String objetivoEstrategico;

    @Column(name = "tipo_eje", length = 30)
    @Builder.Default
    private String tipoEje = "CALIDAD"; // CALIDAD, SST, PROCESO

    @Column(name = "nombre_indicador", nullable = false, length = 250)
    private String nombreIndicador;

    @Column(name = "indice_formula", length = 250)
    private String indiceFormula;

    private Double meta;

    @Column(length = 30)
    @Builder.Default
    private String unidad = "PORCENTAJE"; // PORCENTAJE, NUMERO, TASA

    @Column(length = 30)
    @Builder.Default
    private String sentido = "MAYOR_MEJOR"; // MAYOR_MEJOR, MENOR_MEJOR

    @Column(name = "rango_excelente", length = 80)
    @Builder.Default
    private String rangoExcelente = "90% - 100%";

    @Column(name = "rango_bueno", length = 80)
    @Builder.Default
    private String rangoBueno = "80% - 89%";

    @Column(name = "rango_aceptable", length = 80)
    @Builder.Default
    private String rangoAceptable = "70% - 79%";

    @Column(name = "rango_critico", length = 80)
    @Builder.Default
    private String rangoCritico = "Menos de 70%";

    @Column(name = "variable1_nombre", columnDefinition = "TEXT")
    private String variable1Nombre;

    @Column(name = "variable2_nombre", columnDefinition = "TEXT")
    private String variable2Nombre;

    @Column(name = "fuente_informacion", length = 220)
    private String fuenteInformacion;

    @Column(name = "frecuencia_medicion", length = 80)
    @Builder.Default
    private String frecuenciaMedicion = "Mensual";

    @Column(name = "responsable_medicion", length = 180)
    private String responsableMedicion;

    @OneToMany(mappedBy = "indicador", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("mes ASC")
    @Builder.Default
    private List<SigIndicadorMedicion> mediciones = new ArrayList<>();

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
        if (this.version == null || this.version.isBlank()) this.version = "01";
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
