package com.clinova.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "documentos")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Documento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "kawak_id", unique = true)
    private Long kawakId;

    private String alcance;
    private String codigo;
    private String confidencialidad;
    @Column(name = "control_cambios", columnDefinition = "LONGTEXT")
    private String controlCambios;
    @Column(columnDefinition = "LONGTEXT")
    private String descripcion;
    private String estado;

    @Column(name = "meses_revision")
    private Integer mesesRevision;

    @Column(name = "metodo_creacion")
    private String metodoCreacion;

    private String nombre;
    private String proceso;
    private String sede;
    private String tipo;
    private String ubicacion;
    
    @Column(name = "ubicacion_pdf")
    private String ubicacionPdf;
    
    private String version;

    @Column(name = "fecha_elaboracion")
    private String fechaElaboracion;

    @Column(name = "fecha_revision")
    private String fechaRevision;

    @Column(name = "fecha_aprobacion")
    private String fechaAprobacion;

    @Column(columnDefinition = "TEXT")
    private String aprueba;

    @Column(name = "descarga_original", columnDefinition = "TEXT")
    private String descargaOriginal;

    @Column(name = "descarga_pdf", columnDefinition = "TEXT")
    private String descargaPdf;

    @Column(columnDefinition = "TEXT")
    private String elabora;

    @Column(columnDefinition = "TEXT")
    private String impresion;

    @Column(columnDefinition = "TEXT")
    private String normas;

    @Column(name = "otros_procesos", columnDefinition = "TEXT")
    private String otrosProcesos;

    private String plantilla;

    @Column(columnDefinition = "TEXT")
    private String revisa;

    @Column(columnDefinition = "TEXT")
    private String visualizacion;

    // --- Campos de Retención Documental (TRD) y Configuración Kawak ---
    @Column(name = "requiere_aprobacion", columnDefinition = "TEXT")
    private String requiereAprobacion;

    @Column(name = "permiso_visualizacion_registros", columnDefinition = "TEXT")
    private String permisoVisualizacionRegistros;

    @Column(name = "edicion_aprobadores", columnDefinition = "TEXT")
    private String edicionAprobadores;

    @Column(name = "edicion_otros", columnDefinition = "TEXT")
    private String edicionOtros;

    @Column(name = "edicion_solicitante", columnDefinition = "TEXT")
    private String edicionSolicitante;

    @Column(name = "reiniciar_ciclo_aprobacion", columnDefinition = "TEXT")
    private String reiniciarCicloAprobacion;

    @Column(name = "requiere_seguimiento", columnDefinition = "TEXT")
    private String requiereSeguimiento;

    @Column(name = "evaluar_gestion", columnDefinition = "TEXT")
    private String evaluarGestion;

    @Column(name = "retencion_donde", columnDefinition = "TEXT")
    private String retencionDonde;

    @Column(name = "retencion_como", columnDefinition = "TEXT")
    private String retencionComo;

    @Column(name = "retencion_recuperacion", columnDefinition = "TEXT")
    private String retencionRecuperacion;

    @Column(name = "retencion_tiempo", columnDefinition = "TEXT")
    private String retencionTiempo;

    @Column(name = "disposicion_final", columnDefinition = "TEXT")
    private String disposicionFinal;

    @Column(name = "quien_diligencia", columnDefinition = "TEXT")
    private String quienDiligencia;

    @Column(name = "quien_protege", columnDefinition = "TEXT")
    private String quienProtege;

    @Column(name = "quien_disposicion", columnDefinition = "TEXT")
    private String quienDisposicion;

    @Column(name = "logo", columnDefinition = "TEXT")
    private String logo;

    @Column(name = "contenido_html", columnDefinition = "LONGTEXT")
    private String contenidoHtml;

    @Column(name = "observaciones", columnDefinition = "TEXT")
    private String observaciones;

    // --- Archivo Físico Kawak Backup ---
    @Column(name = "ruta_archivo_local", columnDefinition = "TEXT")
    private String rutaArchivoLocal;

    @Column(name = "extension_archivo", length = 10)
    private String extensionArchivo;

    // --- Campos de Estado y Cálculo ---
    @jakarta.persistence.Transient
    @com.fasterxml.jackson.annotation.JsonProperty("diasFaltantes")
    private Integer diasFaltantes;

    @PostLoad
    private void calcularDiasFaltantes() {
        String rawTipo = (tipo != null) ? tipo.trim().toUpperCase() : "";
        if (rawTipo.equals("REGISTRO") || rawTipo.contains("EXTERNO") || rawTipo.equals("FOLLETO")
                || rawTipo.equals("AFICHE") || rawTipo.equals("CARTELERA") || rawTipo.equals("VOLANTE")
                || rawTipo.equals("PLEGABLE") || rawTipo.equals("ANEXO")) {
            this.diasFaltantes = null;
            return;
        }

        String fechaBase = (fechaAprobacion != null && !fechaAprobacion.trim().isEmpty()) ? fechaAprobacion
                : (fechaRevision != null && !fechaRevision.trim().isEmpty()) ? fechaRevision
                : fechaElaboracion;
        int meses = (mesesRevision != null && mesesRevision > 0) ? mesesRevision : 36;

        if (fechaBase != null && !fechaBase.trim().isEmpty() && !"N/A".equalsIgnoreCase(fechaBase.trim())) {
            try {
                String clean = fechaBase.trim();
                int spaceIdx = clean.indexOf(' ');
                if (spaceIdx > 0) clean = clean.substring(0, spaceIdx);
                int tIdx = clean.indexOf('T');
                if (tIdx > 0) clean = clean.substring(0, tIdx);

                java.time.LocalDate fecha = null;
                String[] parts = clean.split("[/-]");
                if (parts.length == 3) {
                    int p0 = Integer.parseInt(parts[0]);
                    int p1 = Integer.parseInt(parts[1]);
                    int p2 = Integer.parseInt(parts[2]);

                    int year, month, day;
                    if (p0 > 1000) {
                        year = p0;
                        if (p1 > 12) { day = p1; month = p2; }
                        else { month = p1; day = p2; }
                    } else if (p2 > 1000) {
                        year = p2;
                        if (p0 > 12) { day = p0; month = p1; }
                        else if (p1 > 12) { day = p1; month = p0; }
                        else { day = p0; month = p1; }
                    } else {
                        year = 0; month = 0; day = 0;
                    }

                    if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                        fecha = java.time.LocalDate.of(year, month, day);
                    }
                }

                if (fecha != null) {
                    // En Kawak la vigencia se calcula con intervalo en días: (meses * 30 días)
                    java.time.LocalDate vencimiento = fecha.plusDays((long) meses * 30);
                    this.diasFaltantes = (int) java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(), vencimiento);
                } else {
                    this.diasFaltantes = null;
                }
            } catch (Exception e) {
                this.diasFaltantes = null;
            }
        }
    }
}