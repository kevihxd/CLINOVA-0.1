package com.clinova.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "th_listado_complemento")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ThListadoComplemento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String documento;

    /**
     * ASISTENCIAL o ADMINISTRATIVO
     */
    @Column(nullable = false, length = 20)
    private String hoja;

    @Column(length = 200)
    private String perfil;

    @Column(name = "ubicacion_servicio", length = 200)
    private String ubicacionServicio;

    @Column(length = 100)
    private String modalidad;

    @Column(name = "sede_excel", length = 150)
    private String sedeExcel;

    @Column(length = 150)
    private String horario;

    @Column(name = "hoja_vida_url", columnDefinition = "TEXT")
    private String hojaVidaUrl;

    // --- Campos Asistencial ---
    @Column(name = "titulo_profesional", length = 20)
    private String tituloProfesional;

    @Column(length = 20)
    private String rethus;

    @Column(name = "cert_duelo", length = 20)
    private String certDuelo;

    @Column(name = "cert_donante", length = 20)
    private String certDonante;

    @Column(name = "cert_dolor_paliativo", length = 20)
    private String certDolorPaliativo;

    @Column(name = "cert_violencia_sexual", length = 20)
    private String certViolenciaSexual;

    @Column(name = "cert_agentes_quimicos", length = 20)
    private String certAgentesQuimicos;

    @Column(name = "cert_bls", length = 20)
    private String certBls;

    @Column(name = "cert_acls", length = 20)
    private String certAcls;

    // --- Campos Administrativo ---
    @Column(name = "curso_seguridad_paciente", length = 20)
    private String cursoSeguridadPaciente;

    @Column(name = "curso_humanizacion", length = 20)
    private String cursoHumanizacion;

    @Column(name = "curso_victimas_conflicto", length = 20)
    private String cursoVictimasConflicto;

    @Column(name = "curso_primera_ayuda_psico", length = 20)
    private String cursoPrimeraAyudaPsico;

    @Column(name = "curso_higiene_manos", length = 20)
    private String cursoHigieneManos;

    @Column(name = "vac_influenza_adm", length = 20)
    private String vacInfluenzaAdm;

    @Column(name = "vac_fiebre_amarilla_adm", length = 20)
    private String vacFiebreAmarillaAdm;

    // --- Campos comunes ---
    @Column(columnDefinition = "TEXT")
    private String observaciones;

    @Column(length = 60)
    private String covid;

    @Column(name = "examen_ocupacional")
    private LocalDate examenOcupacional;

    @Column(name = "examen_ocupacional_texto", length = 100)
    private String examenOcupacionalTexto;

    @Column(length = 20)
    private String induccion;

    /**
     * MUJERES, HOMBRES, AMBOS o NINGUNO
     */
    @Column(name = "tipo_tetano", length = 20)
    private String tipoTetano;

    /**
     * Solo referencia de auditoría; nunca sobrescribe hojas_vida.tipo_contrato
     */
    @Column(name = "contrato_excel", length = 60)
    private String contratoExcel;

    @Column(name = "fecha_carga")
    private LocalDateTime fechaCarga;
}
