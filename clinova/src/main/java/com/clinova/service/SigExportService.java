package com.clinova.service;

import com.clinova.entity.*;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRow;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Motor de autorelleno fiel sobre las 5 plantillas oficiales de Gestión de Procesos SIG:
 *   1. PGC-FO-04 (Tratamiento de Acciones: AC, AP, AM) -> .xlsx
 *   2. PGC-FO-11 (Matriz de Riesgo Administrativo + datos) -> .xlsx
 *   3. PGSP-FO-55 (Matriz de Riesgo AMFE + CRITERIOS.) -> .xlsx
 *   4. PXXX-IND-01 (Ficha Técnica Indicador + gráfico nativo) -> .xlsx
 *   5. PGC-FO-14 (Gestión del Cambio SIG) -> .docx
 */
@Slf4j
@Service
public class SigExportService {

    private static final DateTimeFormatter FMT_DDMMYYYY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // =========================================================================
    // 1. PGC-FO-04 — TRATAMIENTO DE ACCIONES (3 HOJAS: AC, AP, AM)
    // =========================================================================

    public byte[] exportarTratamientoAcciones(List<SigTratamientoAccion> acciones) throws Exception {
        try (InputStream is = new ClassPathResource("templates/sig/PGC-FO-04_tratamiento_acciones.xlsx").getInputStream();
             XSSFWorkbook wb = new XSSFWorkbook(is);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            List<SigTratamientoAccion> acList = acciones.stream().filter(a -> "CORRECTIVA".equalsIgnoreCase(a.getTipoAccion())).toList();
            List<SigTratamientoAccion> apList = acciones.stream().filter(a -> "PREVENTIVA".equalsIgnoreCase(a.getTipoAccion())).toList();
            List<SigTratamientoAccion> amList = acciones.stream().filter(a -> "MEJORA".equalsIgnoreCase(a.getTipoAccion())).toList();

            String hoy = LocalDate.now().format(FMT_DDMMYYYY);

            // AC: start row index 9 (Excel 10), footer row index 25 (Excel 26), date cell M6 (row 5, col 12)
            fillPgcFo04Sheet(wb.getSheet("AC"), acList, "AC", 9, 25, 12, hoy);
            // AP: start row index 9 (Excel 10), footer row index 33 (Excel 34), date cell L6 (row 5, col 11)
            fillPgcFo04Sheet(wb.getSheet("AP"), apList, "AP", 9, 33, 11, hoy);
            // AM: start row index 9 (Excel 10), footer row index 41 (Excel 42), date cell K6 (row 5, col 10)
            fillPgcFo04Sheet(wb.getSheet("AM"), amList, "AM", 9, 41, 10, hoy);

            wb.setForceFormulaRecalculation(true);
            XSSFFormulaEvaluator.evaluateAllFormulaCells(wb);
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    private void fillPgcFo04Sheet(XSSFSheet sheet, List<SigTratamientoAccion> rows, String kind,
                                  int startRowIdx, int footerRowIdx, int dateColIdx, String hoy) {
        if (sheet == null) return;

        // Fecha de Actualización
        Row rDate = getOrCreateRow(sheet, 5);
        setString(rDate, dateColIdx, "Fecha de Actualización: " + hoy);

        int maxCols = switch (kind) {
            case "AC" -> 21; // B..U (1..20)
            case "AP" -> 20; // B..T (1..19)
            default -> 19;   // B..S (1..18)
        };

        // Limpiar filas plantilla entre startRowIdx y footerRowIdx - 1
        for (int r = startRowIdx; r < footerRowIdx; r++) {
            Row row = sheet.getRow(r);
            if (row != null) {
                for (int c = 1; c < maxCols; c++) {
                    Cell cell = row.getCell(c);
                    if (cell != null) cell.setBlank();
                }
            }
        }

        int capacity = footerRowIdx - startRowIdx;
        int actualFooterIdx = footerRowIdx;
        if (rows.size() > capacity) {
            int extra = rows.size() - capacity;
            sheet.shiftRows(footerRowIdx, sheet.getLastRowNum(), extra, true, false);
            actualFooterIdx = footerRowIdx + extra;
        }

        Row styleTemplateRow = sheet.getRow(startRowIdx);

        for (int i = 0; i < rows.size(); i++) {
            SigTratamientoAccion a = rows.get(i);
            int rIdx = startRowIdx + i;
            Row row = getOrCreateRow(sheet, rIdx);
            if (i >= capacity && styleTemplateRow != null) {
                copyRowStyle(styleTemplateRow, row, 1, maxCols - 1);
            }

            if (a.getConsecutivo() != null) setNumeric(row, 1, a.getConsecutivo());
            if (a.getFechaFormulacion() != null) {
                setNumeric(row, 2, a.getFechaFormulacion().getDayOfMonth());
                setNumeric(row, 3, a.getFechaFormulacion().getMonthValue());
                setNumeric(row, 4, a.getFechaFormulacion().getYear());
            }
            setString(row, 5, a.getProceso());
            setString(row, 6, a.getOrigen());
            setString(row, 7, a.getDescripcion());
            setString(row, 8, a.getCorreccion());

            if ("AC".equals(kind)) {
                // Col J (idx 9) es la columna duplicada en plantilla AC; se deja vacía para preservar el formato oficial
                setString(row, 10, a.getAnalisisCausas());
                setString(row, 11, a.getPlanAccion());
                if (a.getPlazoMes() != null) setNumeric(row, 12, a.getPlazoMes());
                if (a.getPlazoAnio() != null) setNumeric(row, 13, a.getPlazoAnio());
                setString(row, 14, a.getResponsable());
                writeFechaTriple(row, 15, a.getFechaCierre());
                writeEficazMarks(row, 18, 19, a.getEficaz());
                setString(row, 20, a.getVerificacionEficacia());
            } else if ("AP".equals(kind)) {
                setString(row, 9, a.getAnalisisCausas());
                setString(row, 10, a.getPlanAccion());
                if (a.getPlazoMes() != null) setNumeric(row, 11, a.getPlazoMes());
                if (a.getPlazoAnio() != null) setNumeric(row, 12, a.getPlazoAnio());
                setString(row, 13, a.getResponsable());
                writeFechaTriple(row, 14, a.getFechaCierre());
                writeEficazMarks(row, 17, 18, a.getEficaz());
                setString(row, 19, a.getVerificacionEficacia());
            } else { // AM (sin columna de análisis de causas)
                setString(row, 9, a.getPlanAccion());
                if (a.getPlazoMes() != null) setNumeric(row, 10, a.getPlazoMes());
                if (a.getPlazoAnio() != null) setNumeric(row, 11, a.getPlazoAnio());
                setString(row, 12, a.getResponsable());
                writeFechaTriple(row, 13, a.getFechaCierre());
                writeEficazMarks(row, 16, 17, a.getEficaz());
                setString(row, 18, a.getVerificacionEficacia());
            }
        }

        // Recalcular fórmula de promedio eficaz con IFERROR cubriendo exactamente hasta actualFooterIdx
        int excelStart = startRowIdx + 1; // 10
        int excelEnd = Math.max(excelStart, actualFooterIdx); // fila anterior al footer
        Row footerRow = sheet.getRow(actualFooterIdx);
        if (footerRow != null) {
            if ("AC".equals(kind)) {
                setFormula(footerRow, 17, String.format("IFERROR(COUNTA(S%d:S%d)/COUNTA(O%d:O%d),0)", excelStart, excelEnd, excelStart, excelEnd));
            } else if ("AP".equals(kind)) {
                setFormula(footerRow, 16, String.format("IFERROR(COUNTA(R%d:R%d)/COUNTA(N%d:N%d),0)", excelStart, excelEnd, excelStart, excelEnd));
            } else {
                setFormula(footerRow, 15, String.format("IFERROR(COUNTA(Q%d:Q%d)/COUNTA(M%d:M%d),0)", excelStart, excelEnd, excelStart, excelEnd));
            }
        }
    }

    private void writeFechaTriple(Row row, int startCol, LocalDate d) {
        if (d == null) return;
        setNumeric(row, startCol, d.getDayOfMonth());
        setNumeric(row, startCol + 1, d.getMonthValue());
        setNumeric(row, startCol + 2, d.getYear());
    }

    private void writeEficazMarks(Row row, int colSi, int colNo, String eficaz) {
        if ("SI".equalsIgnoreCase(eficaz)) setString(row, colSi, "X");
        else if ("NO".equalsIgnoreCase(eficaz)) setString(row, colNo, "X");
    }

    // =========================================================================
    // 2. PGC-FO-11 — MATRIZ DE RIESGO ADMINISTRATIVO
    // =========================================================================

    public byte[] exportarRiesgoAdministrativo(List<SigRiesgoAdministrativo> riesgos) throws Exception {
        try (InputStream is = new ClassPathResource("templates/sig/PGC-FO-11_riesgo_administrativo.xlsx").getInputStream();
             XSSFWorkbook wb = new XSSFWorkbook(is);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            XSSFSheet sheet = wb.getSheet("Matriz de Riesgo");
            if (sheet != null) {
                // Limpiar texto residual AF4 ("Versión: 04")
                Row r4 = sheet.getRow(3);
                if (r4 != null && r4.getCell(31) != null) r4.getCell(31).setBlank();

                // Si todos los riesgos pertenecen a un mismo proceso, actualizar C4 ("PROCESO: ...")
                if (r4 != null && !riesgos.isEmpty()) {
                    Set<String> procesosUnicos = new LinkedHashSet<>();
                    for (SigRiesgoAdministrativo r : riesgos) {
                        if (r.getProceso() != null && !r.getProceso().isBlank()) {
                            procesosUnicos.add(r.getProceso().trim().toUpperCase());
                        }
                    }
                    if (procesosUnicos.size() == 1) {
                        setString(r4, 2, "PROCESO:  " + procesosUnicos.iterator().next());
                    }
                }

                // B6 conserva la etiqueta "Fecha de Actualización"; la fecha real va en C6 (row 5, col 2)
                Row r6 = getOrCreateRow(sheet, 5);
                setString(r6, 1, "Fecha de Actualización");
                setString(r6, 2, LocalDate.now().format(FMT_DDMMYYYY));

                int startRowIdx = 10; // Fila 11 en Excel
                Row templateRow = sheet.getRow(startRowIdx);
                int lastClear = Math.max(sheet.getLastRowNum(), startRowIdx + 20);
                for (int r = startRowIdx; r <= lastClear; r++) {
                    Row row = sheet.getRow(r);
                    if (row != null) {
                        for (int c = 1; c <= 30; c++) {
                            Cell cell = row.getCell(c);
                            if (cell != null) cell.setBlank();
                        }
                    }
                }

                Map<String, XSSFCellStyle> badgeStyles = buildRiskZoneStyles(wb);

                for (int i = 0; i < riesgos.size(); i++) {
                    SigRiesgoAdministrativo r = riesgos.get(i);
                    Row row = getOrCreateRow(sheet, startRowIdx + i);
                    if (i > 0 && templateRow != null) {
                        copyRowStyle(templateRow, row, 1, 30);
                    }

                    setString(row, 1, r.getProceso());               // B
                    setString(row, 2, r.getFactorRiesgo());          // C
                    if ("EXTERNO".equalsIgnoreCase(r.getTipoRiesgo())) {
                        setString(row, 4, "x");                      // E Externo
                    } else {
                        setString(row, 3, "x");                      // D Interno
                    }
                    setString(row, 5, r.getCausa());                 // F
                    setString(row, 6, r.getRiesgo());                // G
                    setString(row, 7, r.getPosiblesConsecuencias()); // H

                    // Probabilidad Inherente 1..5 -> cols I(8)..M(12)
                    if (r.getProbInherente() != null && r.getProbInherente() >= 1 && r.getProbInherente() <= 5) {
                        setString(row, 7 + r.getProbInherente(), "x");
                    }
                    // Impacto Inherente 1..5 -> cols N(13)..R(17)
                    if (r.getImpactoInherente() != null && r.getImpactoInherente() >= 1 && r.getImpactoInherente() <= 5) {
                        setString(row, 12 + r.getImpactoInherente(), "x");
                    }
                    // Calificación Nivel Riesgo Inherente -> col S(18) con texto institucional completo
                    String nInh = r.getNivelInherente() != null ? r.getNivelInherente().toUpperCase() : "";
                    Cell cInh = setString(row, 18, formatRiskZoneLabel(nInh));
                    if (badgeStyles.containsKey(nInh)) cInh.setCellStyle(badgeStyles.get(nInh));

                    setString(row, 19, r.getDescripcionControles()); // T

                    // Estado de los controles -> U(20), V(21), W(22), X(23)
                    String est = r.getEstadoControl() != null ? r.getEstadoControl().toUpperCase() : "";
                    if ("NO_EXISTE".equals(est)) setString(row, 20, "x");
                    else if ("NO_EFECTIVO".equals(est)) setString(row, 21, "x");
                    else if ("NO_DOCUMENTADO".equals(est)) setString(row, 22, "x");
                    else if ("DOCUMENTADO_EFECTIVO".equals(est)) setString(row, 23, "x");

                    // Riesgo Residual -> Y(24), Z(25), AA(26)
                    if (r.getProbResidual() != null) setNumeric(row, 24, r.getProbResidual());
                    if (r.getImpactoResidual() != null) setNumeric(row, 25, r.getImpactoResidual());
                    String nRes = r.getNivelResidual() != null ? r.getNivelResidual().toUpperCase() : "";
                    Cell cRes = setString(row, 26, formatRiskZoneLabel(nRes));
                    if (badgeStyles.containsKey(nRes)) cRes.setCellStyle(badgeStyles.get(nRes));

                    setString(row, 27, r.getTratamiento());          // AB
                    setString(row, 28, r.getAcciones());             // AC
                    setString(row, 29, r.getResponsable());          // AD
                    setString(row, 30, r.getSeguimiento());          // AE
                }
            }

            wb.setForceFormulaRecalculation(true);
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    // =========================================================================
    // 3. PGSP-FO-55 — MATRIZ DE RIESGO ASISTENCIAL AMFE
    // =========================================================================

    public byte[] exportarRiesgoAmfe(List<SigRiesgoAmfe> registros) throws Exception {
        try (InputStream is = new ClassPathResource("templates/sig/PGSP-FO-55_riesgo_amfe.xlsx").getInputStream();
             XSSFWorkbook wb = new XSSFWorkbook(is);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            XSSFSheet sheet = wb.getSheet("MATRIZ DE RIESGO");
            if (sheet != null) {
                int startRowIdx = 7; // Fila 8 en Excel (encabezados ocupan 5..7)
                Row templateRow = sheet.getRow(startRowIdx);
                int lastClear = Math.max(sheet.getLastRowNum(), startRowIdx + 25);
                for (int r = startRowIdx; r <= lastClear; r++) {
                    Row row = sheet.getRow(r);
                    if (row != null) {
                        for (int c = 0; c <= 26; c++) {
                            Cell cell = row.getCell(c);
                            if (cell != null) cell.setBlank();
                        }
                    }
                }

                Map<String, XSSFCellStyle> prioStyles = buildAmfePriorityStyles(wb);

                for (int i = 0; i < registros.size(); i++) {
                    SigRiesgoAmfe a = registros.get(i);
                    Row row = getOrCreateRow(sheet, startRowIdx + i);
                    if (i > 0 && templateRow != null) {
                        copyRowStyle(templateRow, row, 0, 26);
                    }

                    setString(row, 0, a.getProceso());
                    setString(row, 1, a.getActividadComponente());
                    setString(row, 2, a.getModoFalla());
                    setString(row, 3, a.getFactorContributivo());
                    setString(row, 4, a.getCausasFalla());
                    setString(row, 5, a.getEfectoUsuario());
                    setString(row, 6, a.getTipoBarrera());
                    setString(row, 7, a.getBarreraPropuesta());
                    if (a.getSeveridadIs() != null) setNumeric(row, 8, a.getSeveridadIs());
                    if (a.getFrecuenciaIf() != null) setNumeric(row, 9, a.getFrecuenciaIf());
                    if (a.getDeteccionIpd() != null) setNumeric(row, 10, a.getDeteccionIpd());

                    String critTxt = (a.getCriticidadValor() != null ? a.getCriticidadValor() : "")
                            + (a.getCriticidadPrioridad() != null ? " - " + a.getCriticidadPrioridad() : "");
                    Cell cCrit = setString(row, 11, critTxt.trim());
                    if (a.getCriticidadPrioridad() != null && prioStyles.containsKey(a.getCriticidadPrioridad())) {
                        cCrit.setCellStyle(prioStyles.get(a.getCriticidadPrioridad()));
                    }

                    setString(row, 12, a.getAccionPreventiva());
                    setString(row, 13, a.getResponsable());
                    setString(row, 14, formatDate(a.getFechaAccion()));
                    setString(row, 15, a.getMonitoreoIndicador());
                    setString(row, 16, formatDate(a.getMonitoreoFechaMedicion()));
                    setString(row, 17, a.getMonitoreoResultado());
                    setString(row, 18, formatDate(a.getMonitoreoCualFecha()));
                    setString(row, 19, a.getMonitoreoCualDescripcion());
                    setString(row, 20, formatDate(a.getFechaMonitoreoLider()));

                    if ("SI".equalsIgnoreCase(a.getRiesgoMaterializado())) setString(row, 21, "X");
                    else if ("NO".equalsIgnoreCase(a.getRiesgoMaterializado())) setString(row, 22, "X");

                    if (a.getNuevaSeveridad() != null) setNumeric(row, 23, a.getNuevaSeveridad());
                    if (a.getNuevaFrecuencia() != null) setNumeric(row, 24, a.getNuevaFrecuencia());
                    if (a.getNuevaDeteccion() != null) setNumeric(row, 25, a.getNuevaDeteccion());

                    if (a.getNuevaCriticidadValor() != null || a.getNuevaPrioridad() != null) {
                        String nCritTxt = (a.getNuevaCriticidadValor() != null ? a.getNuevaCriticidadValor() : "")
                                + (a.getNuevaPrioridad() != null ? " - " + a.getNuevaPrioridad() : "");
                        Cell cNCrit = setString(row, 26, nCritTxt.trim());
                        if (a.getNuevaPrioridad() != null && prioStyles.containsKey(a.getNuevaPrioridad())) {
                            cNCrit.setCellStyle(prioStyles.get(a.getNuevaPrioridad()));
                        }
                    }
                }
            }

            wb.setForceFormulaRecalculation(true);
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    // =========================================================================
    // 4. PXXX-IND-01 — FICHA TÉCNICA DE INDICADOR (+ GRÁFICO NATIVO EXCEL)
    // =========================================================================

    public byte[] exportarFichaIndicador(SigIndicador ind) throws Exception {
        try (InputStream is = new ClassPathResource("templates/sig/PXXX-IND-01_ficha_indicador.xlsx").getInputStream();
             XSSFWorkbook wb = new XSSFWorkbook(is);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            XSSFSheet sheet = wb.getSheet("Consolidado");
            if (sheet != null) {
                // Encabezado oficial
                setString(getOrCreateRow(sheet, 2), 8, "Código: " + safe(ind.getCodigo()));
                setString(getOrCreateRow(sheet, 3), 2, "PROCESO: " + safe(ind.getProceso()).toUpperCase());
                setString(getOrCreateRow(sheet, 3), 8, "Fecha de Aprobación:\n" + formatDate(ind.getFechaAprobacion()));
                setString(getOrCreateRow(sheet, 4), 8, "Versión: " + safe(ind.getVersion()));

                // Ficha técnica (B8:E21)
                setString(getOrCreateRow(sheet, 8), 2, safe(ind.getObjetivoEstrategico()));
                String eje = safe(ind.getTipoEje()).toUpperCase();
                setString(getOrCreateRow(sheet, 9), 1, "CALIDAD".equals(eje) ? "Calidad (X)" : "Calidad");
                setString(getOrCreateRow(sheet, 9), 2, "SST".equals(eje) ? "SST (X)" : "SST");
                setString(getOrCreateRow(sheet, 9), 3, "PROCESO".equals(eje) ? "Proceso (X)" : "Proceso");

                setString(getOrCreateRow(sheet, 10), 2, safe(ind.getNombreIndicador()));
                setString(getOrCreateRow(sheet, 11), 2, safe(ind.getIndiceFormula()));
                String metaTxt = ind.getMeta() != null
                        ? ("PORCENTAJE".equalsIgnoreCase(ind.getUnidad()) ? (ind.getMeta() + "%") : String.valueOf(ind.getMeta()))
                        : "";
                setString(getOrCreateRow(sheet, 12), 2, metaTxt);

                setString(getOrCreateRow(sheet, 13), 3, safe(ind.getRangoExcelente()));
                setString(getOrCreateRow(sheet, 14), 3, safe(ind.getRangoBueno()));
                setString(getOrCreateRow(sheet, 15), 3, safe(ind.getRangoAceptable()));
                setString(getOrCreateRow(sheet, 16), 3, safe(ind.getRangoCritico()));

                String vars = "Variable 1: " + safe(ind.getVariable1Nombre()) + "\nVariable 2: " + safe(ind.getVariable2Nombre());
                setString(getOrCreateRow(sheet, 17), 2, vars);
                setString(getOrCreateRow(sheet, 18), 2, safe(ind.getFuenteInformacion()));
                setString(getOrCreateRow(sheet, 19), 2, safe(ind.getFrecuenciaMedicion()));
                setString(getOrCreateRow(sheet, 20), 2, safe(ind.getResponsableMedicion()));

                // Tabla mensual Enero..Diciembre (filas Excel 25..36 -> 0-based 24..35)
                Map<Integer, SigIndicadorMedicion> byMes = new HashMap<>();
                if (ind.getMediciones() != null) {
                    for (SigIndicadorMedicion m : ind.getMediciones()) {
                        if (m.getMes() != null) byMes.put(m.getMes(), m);
                    }
                }

                for (int mes = 1; mes <= 12; mes++) {
                    int rowIdx = 23 + mes; // mes 1 -> idx 24 (Excel 25)
                    int excelRow = rowIdx + 1;
                    Row r = getOrCreateRow(sheet, rowIdx);
                    SigIndicadorMedicion m = byMes.get(mes);

                    if (m != null && m.getVariable1Valor() != null) {
                        setNumeric(r, 2, m.getVariable1Valor());
                    } else {
                        clearCell(r, 2);
                    }
                    if (m != null && m.getVariable2Valor() != null) {
                        setNumeric(r, 3, m.getVariable2Valor());
                    } else {
                        clearCell(r, 3);
                    }
                    // Fórmula limpia (corrige #REF! y #DIV/0! de la plantilla original para refrescar el gráfico nativo)
                    setFormula(r, 4, String.format("IFERROR(C%d/D%d,0)", excelRow, excelRow));

                    // Análisis mensual en columna F (fusionada F:K)
                    setString(r, 5, m != null ? safe(m.getAnalisis()) : "");
                }

                // Fila Total (Excel 37 -> idx 36)
                Row rTotal = getOrCreateRow(sheet, 36);
                setFormula(rTotal, 2, "SUM(C25:C36)");
                setFormula(rTotal, 3, "SUM(D25:D36)");
                setFormula(rTotal, 4, "IFERROR(C37/D37,0)");
            }

            wb.setForceFormulaRecalculation(true);
            XSSFFormulaEvaluator.evaluateAllFormulaCells(wb);
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    // =========================================================================
    // 5. PGC-FO-14 — GESTIÓN DEL CAMBIO (.DOCX OFICIAL)
    // =========================================================================

    public byte[] exportarGestionCambio(SigGestionCambio cambio) throws Exception {
        try (InputStream is = new ClassPathResource("templates/sig/PGC-FO-14_gestion_cambio.docx").getInputStream();
             XWPFDocument doc = new XWPFDocument(is);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            List<XWPFTable> tables = doc.getTables();
            if (!tables.isEmpty()) {
                XWPFTable main = tables.get(0);

                // R00: FECHA DE ELABORACIÓN
                if (main.getNumberOfRows() > 0 && main.getRow(0).getTableCells().size() > 1) {
                    setCellLines(main.getRow(0).getCell(1), formatDate(cambio.getFechaElaboracion()), false);
                }

                // R02: DESCRIPCIÓN DEL CAMBIO
                if (main.getNumberOfRows() > 2) {
                    setCellLines(main.getRow(2).getCell(0), safe(cambio.getDescripcionCambio()), false);
                }

                // R04: Propósito + Consecuencias + tabla anidada RIESGOS / PLAN DE ACCION
                if (main.getNumberOfRows() > 4) {
                    XWPFTableCell c4 = main.getRow(4).getCell(0);
                    List<XWPFParagraph> paras = c4.getParagraphs();
                    if (!paras.isEmpty()) {
                        clearParagraph(paras.get(0));
                        addRun(paras.get(0), "Propósito: ", true);
                        addRun(paras.get(0), safe(cambio.getProposito()), false);

                        XWPFParagraph pCons = paras.size() > 1 ? paras.get(1) : c4.addParagraph();
                        clearParagraph(pCons);
                        addRun(pCons, "Consecuencias: ", true);
                        addRun(pCons, safe(cambio.getConsecuencias()), false);
                        for (int k = 2; k < paras.size(); k++) {
                            clearParagraph(paras.get(k));
                        }
                    }

                    if (!c4.getTables().isEmpty()) {
                        XWPFTable riskTbl = c4.getTables().get(0);
                        List<SigGestionCambioRiesgo> riesgos = cambio.getRiesgos() != null ? cambio.getRiesgos() : List.of();
                        fillDynamicDocxTable(riskTbl, 1, Math.max(1, riesgos.size()), (row, idx) -> {
                            if (idx < riesgos.size()) {
                                SigGestionCambioRiesgo rg = riesgos.get(idx);
                                setCellLines(row.getCell(0), safe(rg.getRiesgo()), false);
                                if (row.getTableCells().size() > 1) {
                                    setCellLines(row.getCell(1), safe(rg.getPlanAccion()), false);
                                }
                            } else {
                                setCellLines(row.getCell(0), "", false);
                                if (row.getTableCells().size() > 1) setCellLines(row.getCell(1), "", false);
                            }
                        });
                    }
                }

                // R05: REQUISITO LEGAL APLICABLE
                if (main.getNumberOfRows() > 5 && main.getRow(5).getTableCells().size() > 1) {
                    setCellLines(main.getRow(5).getCell(1), safe(cambio.getRequisitoLegal()), false);
                }

                // R08..R18: PLANEACIÓN Y EJECUCIÓN DEL CAMBIO / SEGUIMIENTO (11 filas plantilla)
                List<SigGestionCambioActividad> acts = cambio.getActividades() != null ? cambio.getActividades() : List.of();
                int templateSlots = 11; // R08..R18
                int extraRowsNeeded = Math.max(0, acts.size() - templateSlots);
                // Insertar filas extra antes de R19 (EVALUACION DEL IMPACTO) clonando estilo de R18
                for (int ex = 0; ex < extraRowsNeeded; ex++) {
                    XWPFTableRow tpl = main.getRow(18);
                    CTRow clonedCt = (CTRow) tpl.getCtRow().copy();
                    XWPFTableRow newRow = new XWPFTableRow(clonedCt, main);
                    main.addRow(newRow, 19 + ex);
                }
                int totalSlots = templateSlots + extraRowsNeeded;
                for (int i = 0; i < totalSlots; i++) {
                    XWPFTableRow row = main.getRow(8 + i);
                    if (row == null) continue;
                    if (i < acts.size()) {
                        SigGestionCambioActividad act = acts.get(i);
                        setCellLines(row.getCell(0), safe(act.getActividad()), false);
                        if (row.getTableCells().size() > 1) setCellLines(row.getCell(1), safe(act.getResponsable()), false);
                        if (row.getTableCells().size() > 2) setCellLines(row.getCell(2), safe(act.getRecursos()), false);
                        if (row.getTableCells().size() > 3) setCellLines(row.getCell(3), safe(act.getFechaLimite()), false);
                        if (row.getTableCells().size() > 4) setCellLines(row.getCell(4), safe(act.getFechaSeguimiento()), false);
                        if (row.getTableCells().size() > 5) setCellLines(row.getCell(5), safe(act.getResultados()), false);
                    } else {
                        for (XWPFTableCell cell : row.getTableCells()) {
                            setCellLines(cell, "", false);
                        }
                    }
                }

                // Última fila: EVALUACIÓN DEL IMPACTO DEL CAMBIO (R20 + extraRowsNeeded)
                int impactRowIdx = 20 + extraRowsNeeded;
                if (main.getNumberOfRows() > impactRowIdx) {
                    XWPFTableCell cImp = main.getRow(impactRowIdx).getCell(0);
                    while (cImp.getParagraphs().size() > 1) {
                        cImp.removeParagraph(cImp.getParagraphs().size() - 1);
                    }
                    XWPFParagraph p0 = cImp.getParagraphs().get(0);
                    clearParagraph(p0);
                    addRun(p0, "IMPACTOS GENERALES DEL CAMBIO", true);

                    addTextParagraph(cImp, safe(cambio.getImpactosGenerales()), false);
                    addTextParagraph(cImp, "", false);

                    addTextParagraph(cImp, "FACTORES EXTERNOS", true);
                    addLabeledBullet(cImp, "Impacto financiero: ", safe(cambio.getExtImpactoFinanciero()));
                    addLabeledBullet(cImp, "Impacto estratégico de imagen: ", safe(cambio.getExtImpactoImagen()));
                    addLabeledBullet(cImp, "Impacto comunidad del entorno: ", safe(cambio.getExtImpactoComunidad()));
                    addTextParagraph(cImp, "", false);

                    addTextParagraph(cImp, "FACTORES INTERNOS", true);
                    addLabeledBullet(cImp, "Personal: ", safe(cambio.getIntPersonal()));
                    addLabeledBullet(cImp, "Impacto financiero: ", safe(cambio.getIntImpactoFinanciero()));
                    addLabeledBullet(cImp, "Impacto estrategia: ", safe(cambio.getIntImpactoEstrategia()));
                    addLabeledBullet(cImp, "Impacto a procesos: ", safe(cambio.getIntImpactoProcesos()));
                }
            }

            doc.write(bos);
            return bos.toByteArray();
        }
    }

    // =========================================================================
    // HELPERS APACHE POI (EXCEL & WORD)
    // =========================================================================

    @FunctionalInterface
    private interface RowFiller {
        void fill(XWPFTableRow row, int index);
    }

    private void fillDynamicDocxTable(XWPFTable tbl, int startRow, int neededRows, RowFiller filler) {
        int existingDataRows = Math.max(0, tbl.getNumberOfRows() - startRow);
        if (existingDataRows == 0) {
            for (int i = 0; i < neededRows; i++) tbl.createRow();
        } else {
            XWPFTableRow template = tbl.getRow(startRow);
            while (tbl.getNumberOfRows() - startRow < neededRows) {
                CTRow cloned = (CTRow) template.getCtRow().copy();
                tbl.addRow(new XWPFTableRow(cloned, tbl));
            }
            while (tbl.getNumberOfRows() - startRow > neededRows && tbl.getNumberOfRows() > startRow + 1) {
                tbl.removeRow(tbl.getNumberOfRows() - 1);
            }
        }
        int total = tbl.getNumberOfRows() - startRow;
        for (int i = 0; i < total; i++) {
            filler.fill(tbl.getRow(startRow + i), i);
        }
    }

    private void clearParagraph(XWPFParagraph p) {
        for (int i = p.getRuns().size() - 1; i >= 0; i--) {
            p.removeRun(i);
        }
    }

    private void addRun(XWPFParagraph p, String text, boolean bold) {
        XWPFRun run = p.createRun();
        run.setFontFamily("Arial");
        run.setFontSize(10);
        run.setBold(bold);
        String[] lines = (text != null ? text : "").split("\\r?\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) run.addBreak();
            run.setText(lines[i]);
        }
    }

    private void setCellLines(XWPFTableCell cell, String text, boolean bold) {
        if (cell == null) return;
        while (cell.getParagraphs().size() > 1) {
            cell.removeParagraph(cell.getParagraphs().size() - 1);
        }
        XWPFParagraph p = cell.getParagraphs().isEmpty() ? cell.addParagraph() : cell.getParagraphs().get(0);
        clearParagraph(p);
        addRun(p, text != null ? text : "", bold);
    }

    private void addTextParagraph(XWPFTableCell cell, String text, boolean bold) {
        XWPFParagraph p = cell.addParagraph();
        p.setSpacingAfter(60);
        addRun(p, text, bold);
    }

    private void addLabeledBullet(XWPFTableCell cell, String label, String value) {
        XWPFParagraph p = cell.addParagraph();
        p.setSpacingAfter(40);
        addRun(p, "• " + label, true);
        addRun(p, value.isBlank() ? "N/A" : value, false);
    }

    private Row getOrCreateRow(XSSFSheet sheet, int idx) {
        Row r = sheet.getRow(idx);
        return r != null ? r : sheet.createRow(idx);
    }

    private Cell setString(Row row, int col, String val) {
        Cell cell = row.getCell(col);
        if (cell == null) cell = row.createCell(col);
        cell.setCellValue(val != null ? val : "");
        return cell;
    }

    private Cell setNumeric(Row row, int col, double val) {
        Cell cell = row.getCell(col);
        if (cell == null) cell = row.createCell(col);
        cell.setCellValue(val);
        return cell;
    }

    private void clearCell(Row row, int col) {
        Cell cell = row.getCell(col);
        if (cell != null) cell.setBlank();
    }

    private void setFormula(Row row, int col, String formula) {
        Cell cell = row.getCell(col);
        if (cell == null) cell = row.createCell(col);
        cell.setCellFormula(formula);
    }

    private void copyRowStyle(Row src, Row dst, int colFrom, int colTo) {
        dst.setHeight(src.getHeight());
        for (int c = colFrom; c <= colTo; c++) {
            Cell sc = src.getCell(c);
            if (sc != null) {
                Cell dc = dst.getCell(c);
                if (dc == null) dc = dst.createCell(c);
                dc.setCellStyle(sc.getCellStyle());
            }
        }
    }

    private String formatRiskZoneLabel(String code) {
        if (code == null) return "";
        return switch (code.trim().toUpperCase()) {
            case "B" -> "Zona de riesgo Baja";
            case "M" -> "Zona de riesgo Moderada";
            case "A" -> "Zona de riesgo alta";
            case "E" -> "Zona de riesgo Extrema";
            default -> code;
        };
    }

    private Map<String, XSSFCellStyle> buildRiskZoneStyles(XSSFWorkbook wb) {
        Map<String, XSSFCellStyle> map = new HashMap<>();
        map.put("B", makeColoredBadge(wb, new java.awt.Color(0, 176, 240), new java.awt.Color(15, 23, 42)));
        map.put("M", makeColoredBadge(wb, new java.awt.Color(255, 255, 0), new java.awt.Color(15, 23, 42)));
        map.put("A", makeColoredBadge(wb, new java.awt.Color(255, 204, 0), new java.awt.Color(15, 23, 42)));
        map.put("E", makeColoredBadge(wb, new java.awt.Color(255, 51, 0), new java.awt.Color(255, 255, 255)));
        return map;
    }

    private Map<String, XSSFCellStyle> buildAmfePriorityStyles(XSSFWorkbook wb) {
        Map<String, XSSFCellStyle> map = new HashMap<>();
        map.put("PRIORIDAD A", makeColoredBadge(wb, new java.awt.Color(220, 38, 38), new java.awt.Color(255, 255, 255)));
        map.put("PRIORIDAD B", makeColoredBadge(wb, new java.awt.Color(250, 204, 21), new java.awt.Color(15, 23, 42)));
        map.put("PRIORIDAD C", makeColoredBadge(wb, new java.awt.Color(34, 197, 94), new java.awt.Color(255, 255, 255)));
        return map;
    }

    private XSSFCellStyle makeColoredBadge(XSSFWorkbook wb, java.awt.Color bg, java.awt.Color fg) {
        XSSFCellStyle style = wb.createCellStyle();
        style.setFillForegroundColor(new XSSFColor(bg, null));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setWrapText(true);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        XSSFFont font = wb.createFont();
        font.setBold(true);
        font.setColor(new XSSFColor(fg, null));
        style.setFont(font);
        return style;
    }

    private String formatDate(LocalDate d) {
        return d != null ? d.format(FMT_DDMMYYYY) : "";
    }

    private String safe(String s) {
        return s != null ? s.trim() : "";
    }
}
