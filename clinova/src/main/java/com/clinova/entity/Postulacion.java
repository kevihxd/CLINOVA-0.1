package com.clinova.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "postulaciones",
    indexes = {
        @Index(name = "idx_postulaciones_vacante", columnList = "vacante_id"),
        @Index(name = "idx_postulaciones_estado", columnList = "estado"),
        @Index(name = "idx_postulaciones_doc_vacante", columnList = "vacante_id, numero_documento")
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Postulacion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vacante_id", nullable = false)
    @JsonIgnore
    private Vacante vacante;

    @Column(name = "codigo_radicado", nullable = false, unique = true, length = 40)
    private String codigoRadicado;

    @Column(name = "tipo_documento", nullable = false, length = 20)
    @Builder.Default
    private String tipoDocumento = "CC";

    @Column(name = "numero_documento", nullable = false, length = 30)
    private String numeroDocumento;

    @Column(nullable = false, length = 120)
    private String nombres;

    @Column(nullable = false, length = 120)
    private String apellidos;

    @Column(nullable = false, length = 160)
    private String correo;

    @Column(nullable = false, length = 40)
    private String telefono;

    @Column(length = 100)
    private String ciudad;

    @Column(name = "profesion_perfil", length = 150)
    private String profesionPerfil;

    @Column(name = "url_linkedin", columnDefinition = "TEXT")
    private String urlLinkedin;

    @Column(name = "nombre_archivo_hv", nullable = false, length = 255)
    private String nombreArchivoHv;

    @JsonIgnore
    @Column(name = "ruta_archivo_privado", nullable = false, columnDefinition = "TEXT")
    private String rutaArchivoPrivado;

    @Column(name = "tamano_archivo")
    private Long tamanoArchivo;

    @Column(name = "sha256_archivo", length = 64)
    private String sha256Archivo;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String estado = "POSTULADO"; // POSTULADO, APTO, CONTRATADO, EN_BANCO

    @Column(name = "fecha_entrevista")
    private LocalDateTime fechaEntrevista;

    @Column(name = "modalidad_entrevista", length = 40)
    private String modalidadEntrevista; // PRESENCIAL, VIRTUAL

    @Column(name = "lugar_o_enlace_entrevista", columnDefinition = "TEXT")
    private String lugarOEnlaceEntrevista;

    @Column(name = "notas_evaluacion", columnDefinition = "TEXT")
    private String notasEvaluacion;

    @Column(name = "correo_entrevista_enviado", nullable = false)
    @Builder.Default
    private Boolean correoEntrevistaEnviado = false;

    @Column(name = "fecha_envio_correo")
    private LocalDateTime fechaEnvioCorreo;

    @Column(name = "autorizacion_datos", nullable = false)
    @Builder.Default
    private Boolean autorizacionDatos = false;

    @Column(name = "version_politica_datos", length = 40)
    private String versionPoliticaDatos;

    @Column(name = "ip_postulacion", length = 64)
    private String ipPostulacion;

    @Column(name = "fecha_postulacion", nullable = false)
    private LocalDateTime fechaPostulacion;

    @Column(name = "fecha_actualizacion")
    private LocalDateTime fechaActualizacion;

    @Column(name = "actualizado_por", length = 120)
    private String actualizadoPor;

    @PrePersist
    public void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.fechaPostulacion == null) this.fechaPostulacion = now;
        if (this.estado == null || this.estado.isBlank()) this.estado = "POSTULADO";
        if (this.tipoDocumento == null || this.tipoDocumento.isBlank()) this.tipoDocumento = "CC";
        if (this.correoEntrevistaEnviado == null) this.correoEntrevistaEnviado = false;
        if (this.autorizacionDatos == null) this.autorizacionDatos = false;
        this.fechaActualizacion = now;
    }

    @PreUpdate
    public void onUpdate() {
        this.fechaActualizacion = LocalDateTime.now();
    }
}
