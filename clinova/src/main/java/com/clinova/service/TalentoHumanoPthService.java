package com.clinova.service;

import com.clinova.entity.*;
import com.clinova.repository.*;
import com.clinova.util.TextSanitizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.*;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.STCellType;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Servicio integral para el Consolidado Oficial de Talento Humano (PTH-FO-08 v04):
 * - Importación segura con simulación (dryRun=true) y confirmación real (dryRun=false)
 *   Escribiendo EXCLUSIVAMENTE en th_listado_complemento y th_dosis_vacuna.
 *   NUNCA modifica hojas_vida, usuarios, personas, cargos, sedes, soportes ni curso_asignado.
 * - Exportación fiel sobre la plantilla oficial PTH-FO-08_listado_talento_humano.xlsx
 *   preservando logos, encabezados, congelado de paneles, RegistroDosis y fórmulas compatibles.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TalentoHumanoPthService {

    private static final String TEMPLATE_PATH = "templates/th/PTH-FO-08_listado_talento_humano.xlsx";
    private static final String BASE_HV_URL = "https://clinova.clinicalhouse.co/talentoHumano/hoja-de-vida?cedula=";
    private static final int PROXIMO_DIAS = 45;

    private static final Pattern REGEX_COVID = Pattern.compile("^(\\d+)\\s*DOSIS$");
    private static final Pattern REGEX_HORAS = Pattern.compile("^(\\d+)\\s*HORAS$");
    private static final Pattern REGEX_ISO_DATE = Pattern.compile("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$");
    private static final Pattern REGEX_DMY_DATE = Pattern.compile("^(\\d{1,2})/(\\d{1,2})/(\\d{4})$");
    private static final Pattern REGEX_DMY_TYPO = Pattern.compile("^(\\d{2})/(\\d{2})(\\d{4})$");
    private static final Pattern REGEX_DIGITS_ONLY = Pattern.compile("^\\d+$");

    private static final List<String> ADMIN_CARGO_KEYWORDS = List.of(
            "AUXILIAR ADMINISTRATIV", "ADMINISTRADOR", "AUXILIAR DE SISTEMAS", "SISTEMAS",
            "CONTADOR", "CONTABLE", "FACTURAC", "CUENTAS MEDICAS", "COORDINADOR", "COORDINADORA",
            "GERENTE", "GERENCIA", "ASISTENTE DE GERENCIA", "COMPRAS", "ARCHIVO", "CALL CENTER",
            "RECEPCION", "SIAU", "TALENTO HUMANO", "FINANCIER", "TESORER", "CARTERA",
            "COMERCIAL", "MERCADEO", "DISENO", "COMUNICAC", "JURIDIC", "ABOGAD", "CALIDAD",
            "MEJORA CONTINUA", "SEGURIDAD Y SALUD", "SST", "AUDITOR", "DIGITADOR",
            "MENSAJERO", "CONDUCTOR", "SERVICIOS GENERALES", "MANTENIMIENTO", "ALMACEN",
            "LOGISTIC", "APRENDIZ", "PRACTICANTE", "SECRETARIA", "RECEPCIONISTA",
            "ANALISTA", "JEFE DE", "DIRECTOR", "DIRECTORA", "SUBDIRECTOR"
    );

    private static final List<String> ASIST_CARGO_KEYWORDS = List.of(
            "MEDICO", "ENFERMER", "AUXILIAR DE ENFERMER", "FISIOTERAP", "TERAPEUT",
            "FONOAUDIOLOG", "PSICOLOG", "NUTRICION", "TRABAJADOR", "BACTERIOLOG",
            "ODONTOLOG", "FARMACEUT", "REGENTE", "PEDIATRA", "INTERNISTA", "ORTOPED",
            "NEUMOLOG", "PSIQUIATR", "GINECOLOG", "REUMATOLOG", "NEUROLOG", "DERMATOLOG",
            "OFTALMOLOG", "ALERGOLOG", "NEUROCIRUG", "CARDIOLOG", "FISIATR", "INSTRUMENTAD",
            "RADIOLOG", "AUXILIAR DE FARMAC", "CAMILLER", "VACUNAC", "SALUD PUBLICA",
            "HISTORIA CLINICA", "ASISTENCIAL"
    );

    private final HojaVidaRepository hojaVidaRepository;
    private final ThListadoComplementoRepository complementoRepository;
    private final ThDosisVacunaRepository dosisRepository;
    private final SoporteRepository soporteRepository;
    private final CursoAsignadoRepository cursoAsignadoRepository;
    private final JdbcTemplate jdbcTemplate;

    // =========================================================================
    // ESTADO DE INTEGRACIÓN (conteos actuales de las tablas complementarias)
    // =========================================================================

    @Transactional(readOnly = true)
    public Map<String, Object> obtenerEstadoIntegracion() {
        List<ThListadoComplemento> allComp = complementoRepository.findAll();
        long asis = allComp.stream().filter(c -> "ASISTENCIAL".equalsIgnoreCase(c.getHoja())).count();
        long adm = allComp.stream().filter(c -> "ADMINISTRATIVO".equalsIgnoreCase(c.getHoja())).count();
        long totalDosis = dosisRepository.count();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalComplemento", allComp.size());
        out.put("asistencial", asis);
        out.put("administrativo", adm);
        out.put("totalDosis", totalDosis);
        return out;
    }

    // =========================================================================
    // IMPORTACIÓN SEGURA CON SIMULACIÓN (DRY-RUN) Y VERIFICACIÓN MD5
    // =========================================================================

    @Transactional
    public Map<String, Object> importarDesdeExcel(MultipartFile file, boolean dryRun) throws Exception {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Debes seleccionar un archivo Excel (.xlsx) válido.");
        }
        String filename = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";
        if (!filename.endsWith(".xlsx")) {
            throw new IllegalArgumentException("Solo se admiten archivos en formato .xlsx.");
        }

        List<ParsedComplemento> asisRows = new ArrayList<>();
        List<ParsedComplemento> admRows = new ArrayList<>();
        List<ParsedDosis> dosisRaw = new ArrayList<>();
        List<Map<String, Object>> dosisInvalidas = new ArrayList<>();
        int dosisVacias = 0;
        int dosisDuplicadas = 0;
        int dosisFechasReparadas = 0;

        try (InputStream is = file.getInputStream();
             XSSFWorkbook wb = new XSSFWorkbook(is)) {

            XSSFSheet wsAsis = findSheetIgnoreCase(wb, "Asistencial");
            XSSFSheet wsAdm = findSheetIgnoreCase(wb, "Administrativo");
            XSSFSheet wsDosis = findSheetIgnoreCase(wb, "RegistroDosis");

            if (wsAsis == null && wsAdm == null) {
                throw new IllegalArgumentException("El archivo no contiene las hojas 'Asistencial' ni 'Administrativo' del formato PTH-FO-08.");
            }

            DataFormatter formatter = new DataFormatter(Locale.forLanguageTag("es-CO"));

            if (wsAsis != null) {
                for (int r = 6; r <= wsAsis.getLastRowNum(); r++) {
                    Row row = wsAsis.getRow(r);
                    if (row == null) continue;
                    String nombreRaw = readString(row.getCell(1), formatter);
                    String docRaw = readDoc(row.getCell(2), formatter);
                    if (nombreRaw.isEmpty() && docRaw.isEmpty()) continue;

                    ThListadoComplemento c = new ThListadoComplemento();
                    c.setDocumento(docRaw);
                    c.setHoja("ASISTENCIAL");
                    c.setPerfil(normUpper(readString(row.getCell(3), formatter), 200));
                    c.setUbicacionServicio(normUpper(readString(row.getCell(4), formatter), 200));
                    c.setModalidad(normUpper(readString(row.getCell(5), formatter), 100));
                    c.setSedeExcel(normUpper(readString(row.getCell(6), formatter), 150));
                    c.setHorario(normHorario(readString(row.getCell(7), formatter)));

                    Cell hvCell = row.getCell(8);
                    String hvUrl = null;
                    if (hvCell != null && hvCell.getHyperlink() != null && hvCell.getHyperlink().getAddress() != null) {
                        hvUrl = hvCell.getHyperlink().getAddress().trim();
                    } else {
                        String hvTxt = readString(hvCell, formatter);
                        if (!hvTxt.isEmpty() && !"-".equals(hvTxt)) hvUrl = hvTxt;
                    }
                    c.setHojaVidaUrl(hvUrl);

                    c.setTituloProfesional(normFlag(readString(row.getCell(9), formatter)));
                    c.setRethus(normFlag(readString(row.getCell(10), formatter)));
                    c.setCertDuelo(normFlag(readString(row.getCell(11), formatter)));
                    c.setCertDonante(normFlag(readString(row.getCell(12), formatter)));
                    c.setCertDolorPaliativo(normFlag(readString(row.getCell(13), formatter)));
                    c.setCertViolenciaSexual(normFlag(readString(row.getCell(14), formatter)));
                    c.setCertAgentesQuimicos(normFlag(readString(row.getCell(15), formatter)));
                    c.setCertBls(normFlag(readString(row.getCell(16), formatter)));
                    c.setCertAcls(normFlag(readString(row.getCell(17), formatter)));
                    c.setObservaciones(normObservaciones(readString(row.getCell(18), formatter)));
                    c.setCovid(normCovid(readString(row.getCell(19), formatter)));

                    DateParseResult ex = parseDateCell(row.getCell(20), formatter, 1990, 2100);
                    c.setExamenOcupacional(ex.date);
                    c.setExamenOcupacionalTexto(ex.fallbackText);

                    c.setContratoExcel(normUpper(readString(row.getCell(21), formatter), 60));
                    c.setInduccion(normFlag(readString(row.getCell(22), formatter)));

                    boolean acFormula = isFormulaCell(row.getCell(28));
                    boolean adFormula = isFormulaCell(row.getCell(29));
                    if (acFormula && adFormula) c.setTipoTetano("AMBOS");
                    else if (adFormula) c.setTipoTetano("HOMBRES");
                    else if (acFormula) c.setTipoTetano("MUJERES");
                    else c.setTipoTetano("NINGUNO");

                    asisRows.add(new ParsedComplemento(r + 1, "ASISTENCIAL", TextSanitizer.colapsarEspacios(nombreRaw).toUpperCase(), c));
                }
            }

            if (wsAdm != null) {
                for (int r = 7; r <= wsAdm.getLastRowNum(); r++) {
                    Row row = wsAdm.getRow(r);
                    if (row == null) continue;
                    String nombreRaw = readString(row.getCell(2), formatter);
                    String docRaw = readDoc(row.getCell(3), formatter);
                    if (nombreRaw.isEmpty() && docRaw.isEmpty()) continue;

                    ThListadoComplemento c = new ThListadoComplemento();
                    c.setDocumento(docRaw);
                    c.setHoja("ADMINISTRATIVO");
                    c.setPerfil(normUpper(readString(row.getCell(4), formatter), 200));
                    c.setUbicacionServicio(normUpper(readString(row.getCell(5), formatter), 200));
                    c.setModalidad(normUpper(readString(row.getCell(6), formatter), 100));
                    c.setSedeExcel(normUpper(readString(row.getCell(7), formatter), 150));
                    c.setHorario(normHorario(readString(row.getCell(8), formatter)));
                    c.setTituloProfesional(normFlag(readString(row.getCell(9), formatter)));
                    c.setCursoSeguridadPaciente(normFlag(readString(row.getCell(10), formatter)));
                    c.setCursoHumanizacion(normFlag(readString(row.getCell(11), formatter)));
                    c.setCursoVictimasConflicto(normFlag(readString(row.getCell(12), formatter)));
                    c.setCursoPrimeraAyudaPsico(normFlag(readString(row.getCell(13), formatter)));
                    c.setCursoHigieneManos(normFlag(readString(row.getCell(14), formatter)));
                    c.setVacInfluenzaAdm(normFlag(readString(row.getCell(15), formatter)));
                    c.setVacFiebreAmarillaAdm(normFlag(readString(row.getCell(16), formatter)));
                    c.setCovid(normCovid(readString(row.getCell(17), formatter)));

                    DateParseResult ex = parseDateCell(row.getCell(18), formatter, 1990, 2100);
                    c.setExamenOcupacional(ex.date);
                    c.setExamenOcupacionalTexto(ex.fallbackText);

                    c.setContratoExcel(normUpper(readString(row.getCell(19), formatter), 60));
                    c.setInduccion(normFlag(readString(row.getCell(20), formatter)));

                    admRows.add(new ParsedComplemento(r + 1, "ADMINISTRATIVO", TextSanitizer.colapsarEspacios(nombreRaw).toUpperCase(), c));
                }
            }

            if (wsDosis != null) {
                Set<String> seenDosis = new HashSet<>();
                for (int r = 1; r <= wsDosis.getLastRowNum(); r++) {
                    Row row = wsDosis.getRow(r);
                    if (row == null) {
                        dosisVacias++;
                        continue;
                    }
                    String doc = readDoc(row.getCell(0), formatter);
                    String vacuna = TextSanitizer.colapsarEspacios(readString(row.getCell(1), formatter));
                    String detalle = TextSanitizer.colapsarEspacios(readString(row.getCell(2), formatter));
                    Cell fechaCell = row.getCell(3);

                    if (doc.isEmpty() && vacuna.isEmpty() && detalle.isEmpty() && isBlankCell(fechaCell)) {
                        dosisVacias++;
                        continue;
                    }
                    if (doc.isEmpty() || vacuna.isEmpty()) {
                        dosisInvalidas.add(mapOf("fila", r + 1, "documento", doc, "vacuna", vacuna, "motivo", "Documento o vacuna vacíos"));
                        continue;
                    }
                    DateParseResult dt = parseDateCell(fechaCell, formatter, 1950, 2035);
                    if (dt.date == null) {
                        dosisInvalidas.add(mapOf("fila", r + 1, "documento", doc, "vacuna", vacuna, "valorFecha", String.valueOf(dt.rawText), "motivo", "Fecha inválida o fuera de rango (1950-2035)"));
                        continue;
                    }
                    if (dt.repairedTypo) dosisFechasReparadas++;

                    String vacCap = truncate(vacuna, 80);
                    String detCap = truncate(detalle, 80);
                    String docCap = truncate(doc, 40);
                    String key = docCap + "|" + vacCap.toUpperCase() + "|" + detCap.toUpperCase() + "|" + dt.date;
                    if (!seenDosis.add(key)) {
                        dosisDuplicadas++;
                        continue;
                    }
                    dosisRaw.add(new ParsedDosis(docCap, vacCap, detCap, dt.date));
                }
            }
        }

        // Validaciones de calidad sobre Asistencial / Administrativo
        Map<String, Long> countAsis = asisRows.stream()
                .filter(p -> !p.entity.getDocumento().isEmpty())
                .collect(Collectors.groupingBy(p -> p.entity.getDocumento(), Collectors.counting()));
        Map<String, Long> countAdm = admRows.stream()
                .filter(p -> !p.entity.getDocumento().isEmpty())
                .collect(Collectors.groupingBy(p -> p.entity.getDocumento(), Collectors.counting()));

        Set<String> dupsAsis = countAsis.entrySet().stream().filter(e -> e.getValue() > 1).map(Map.Entry::getKey).collect(Collectors.toSet());
        Set<String> dupsAdm = countAdm.entrySet().stream().filter(e -> e.getValue() > 1).map(Map.Entry::getKey).collect(Collectors.toSet());
        Set<String> enAmbas = new HashSet<>(countAsis.keySet());
        enAmbas.retainAll(countAdm.keySet());

        List<Map<String, Object>> sinDocumento = new ArrayList<>();
        List<Map<String, Object>> duplicadosYConflictos = new ArrayList<>();
        List<ParsedComplemento> validos = new ArrayList<>();

        List<ParsedComplemento> allParsed = new ArrayList<>(asisRows);
        allParsed.addAll(admRows);

        for (ParsedComplemento p : allParsed) {
            String doc = p.entity.getDocumento();
            if (doc.isEmpty()) {
                sinDocumento.add(mapOf("hoja", p.hoja, "fila", p.fila, "nombre", p.nombre, "perfil", p.entity.getPerfil()));
                continue;
            }
            List<String> motivos = new ArrayList<>();
            if (dupsAsis.contains(doc)) motivos.add("Duplicado en Asistencial");
            if (dupsAdm.contains(doc)) motivos.add("Duplicado en Administrativo");
            if (enAmbas.contains(doc)) motivos.add("Presente en ambas hojas");
            if (!motivos.isEmpty()) {
                duplicadosYConflictos.add(mapOf(
                        "hoja", p.hoja, "fila", p.fila, "documento", doc,
                        "nombre", p.nombre, "perfil", p.entity.getPerfil(),
                        "motivo", String.join(", ", motivos)
                ));
                continue;
            }
            validos.add(p);
        }

        // Cruce de auditoría SOLO LECTURA contra hojas_vida
        List<HojaVida> todasHv = hojaVidaRepository.findAllWithDetails();
        Map<String, HojaVida> hvByDoc = new HashMap<>();
        for (HojaVida hv : todasHv) {
            String d = TextSanitizer.normalizarDocumento(hv.getCedula());
            if (!d.isEmpty()) hvByDoc.putIfAbsent(d, hv);
        }

        int encontradosEnClinova = 0;
        int noExistenEnClinova = 0;
        int inactivosEnClinova = 0;
        List<Map<String, Object>> discrepanciasContrato = new ArrayList<>();
        List<Map<String, Object>> noEncontradosMuestra = new ArrayList<>();

        for (ParsedComplemento p : validos) {
            HojaVida hv = hvByDoc.get(p.entity.getDocumento());
            if (hv == null) {
                noExistenEnClinova++;
                if (noEncontradosMuestra.size() < 50) {
                    noEncontradosMuestra.add(mapOf("hoja", p.hoja, "documento", p.entity.getDocumento(), "nombre", p.nombre));
                }
                continue;
            }
            encontradosEnClinova++;
            if (!isActivo(hv)) {
                inactivosEnClinova++;
            }
            String contratoExcel = p.entity.getContratoExcel();
            if (contratoExcel != null && !contratoExcel.isBlank()) {
                String contratoClinovaRaw = TextSanitizer.cleanMojibake(hv.getTipoContrato());
                String contratoClinovaNorm = traducirContratoParaHoja(contratoClinovaRaw, p.hoja);
                if (!contratoExcel.equalsIgnoreCase(contratoClinovaNorm)) {
                    discrepanciasContrato.add(mapOf(
                            "documento", p.entity.getDocumento(),
                            "nombre", TextSanitizer.colapsarEspacios((hv.getNombres() != null ? hv.getNombres() : "") + " " + (hv.getApellidos() != null ? hv.getApellidos() : "")).toUpperCase(),
                            "hoja", p.hoja,
                            "estadoClinova", TextSanitizer.cleanMojibake(hv.getEstado()),
                            "contratoClinova", contratoClinovaRaw.isEmpty() ? "(vacío)" : contratoClinovaRaw,
                            "contratoExcel", contratoExcel
                    ));
                }
            }
        }

        Map<String, Object> huellaAntes = calcularHuellaHojaVida();
        int compInsertados = 0;
        int compActualizados = 0;
        int dosisInsertadas = 0;
        int dosisYaExistentes = 0;

        if (!dryRun) {
            Map<String, ThListadoComplemento> existentesComp = complementoRepository.findAll().stream()
                    .collect(Collectors.toMap(c -> TextSanitizer.normalizarDocumento(c.getDocumento()), c -> c, (a, b) -> a));
            LocalDateTime ahora = LocalDateTime.now();
            List<ThListadoComplemento> toSaveComp = new ArrayList<>(validos.size());

            for (ParsedComplemento p : validos) {
                ThListadoComplemento src = p.entity;
                ThListadoComplemento existing = existentesComp.get(src.getDocumento());
                if (existing != null) {
                    src.setId(existing.getId());
                    compActualizados++;
                } else {
                    compInsertados++;
                }
                src.setFechaCarga(ahora);
                toSaveComp.add(src);
            }
            if (!toSaveComp.isEmpty()) {
                complementoRepository.saveAll(toSaveComp);
            }

            Set<String> existentesDosis = new HashSet<>();
            for (ThDosisVacuna d : dosisRepository.findAll()) {
                existentesDosis.add(d.getDocumento() + "|" + d.getNombreVacuna().toUpperCase() + "|"
                        + (d.getDetalleDosis() != null ? d.getDetalleDosis().toUpperCase() : "") + "|" + d.getFechaAplicacion());
            }
            List<ThDosisVacuna> toSaveDosis = new ArrayList<>();
            for (ParsedDosis pd : dosisRaw) {
                String key = pd.documento + "|" + pd.vacuna.toUpperCase() + "|" + pd.detalle.toUpperCase() + "|" + pd.fecha;
                if (existentesDosis.contains(key)) {
                    dosisYaExistentes++;
                    continue;
                }
                existentesDosis.add(key);
                toSaveDosis.add(ThDosisVacuna.builder()
                        .documento(pd.documento)
                        .nombreVacuna(pd.vacuna)
                        .detalleDosis(pd.detalle)
                        .fechaAplicacion(pd.fecha)
                        .origen("EXCEL_PTH_FO_08")
                        .build());
            }
            if (!toSaveDosis.isEmpty()) {
                dosisRepository.saveAll(toSaveDosis);
                dosisInsertadas = toSaveDosis.size();
            }
        }

        Map<String, Object> huellaDespues = calcularHuellaHojaVida();
        boolean integridadVerificada = Objects.equals(huellaAntes.get("total"), huellaDespues.get("total"))
                && Objects.equals(huellaAntes.get("checksum"), huellaDespues.get("checksum"));

        long validosAsis = validos.stream().filter(v -> "ASISTENCIAL".equals(v.hoja)).count();
        long validosAdm = validos.stream().filter(v -> "ADMINISTRATIVO".equals(v.hoja)).count();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("dryRun", dryRun);
        res.put("archivo", file.getOriginalFilename());
        res.put("leidosAsistencial", asisRows.size());
        res.put("leidosAdministrativo", admRows.size());
        res.put("validosAsistencial", validosAsis);
        res.put("validosAdministrativo", validosAdm);
        res.put("validosTotal", validos.size());
        res.put("dosisValidasUnicas", dosisRaw.size());
        res.put("dosisVaciasOmitidas", dosisVacias);
        res.put("dosisDuplicadas", dosisDuplicadas);
        res.put("dosisFechasReparadas", dosisFechasReparadas);
        res.put("dosisInvalidasCount", dosisInvalidas.size());
        res.put("dosisInvalidasMuestra", dosisInvalidas.stream().limit(30).toList());
        res.put("sinDocumento", sinDocumento);
        res.put("duplicadosYConflictos", duplicadosYConflictos);
        res.put("encontradosEnClinova", encontradosEnClinova);
        res.put("noExistenEnClinova", noExistenEnClinova);
        res.put("noEncontradosMuestra", noEncontradosMuestra);
        res.put("inactivosEnClinova", inactivosEnClinova);
        res.put("discrepanciasContratoCount", discrepanciasContrato.size());
        res.put("discrepanciasContrato", discrepanciasContrato);
        res.put("complementoInsertados", compInsertados);
        res.put("complementoActualizados", compActualizados);
        res.put("dosisInsertadas", dosisInsertadas);
        res.put("dosisYaExistentes", dosisYaExistentes);
        res.put("huellaAntes", huellaAntes);
        res.put("huellaDespues", huellaDespues);
        res.put("integridadVerificada", integridadVerificada);
        res.put("mensaje", dryRun
                ? "Simulación completada en modo solo lectura. Ningún dato fue modificado."
                : "Carga completada exclusivamente en th_listado_complemento y th_dosis_vacuna. Integridad de hojas_vida verificada.");
        return res;
    }

    // =========================================================================
    // EXPORTACIÓN FIEL DEL FORMATO OFICIAL PTH-FO-08 v04 (.xlsx)
    // =========================================================================

    @Transactional(readOnly = true)
    public byte[] exportarPthFo08(String alcance) throws Exception {
        String modo = (alcance != null && !alcance.isBlank()) ? alcance.trim().toUpperCase() : "ACTIVOS";

        List<HojaVida> todasHv = hojaVidaRepository.findAllWithDetails();
        List<HojaVida> activas = todasHv.stream()
                .filter(this::isActivo)
                .collect(Collectors.toList());

        Map<String, ThListadoComplemento> compByDoc = new HashMap<>();
        for (ThListadoComplemento c : complementoRepository.findAll()) {
            String key = TextSanitizer.normalizarDocumento(c.getDocumento());
            if (!key.isEmpty()) compByDoc.putIfAbsent(key, c);
        }

        if ("SOLO_EXCEL".equals(modo)) {
            activas = activas.stream()
                    .filter(hv -> compByDoc.containsKey(TextSanitizer.normalizarDocumento(hv.getCedula())))
                    .collect(Collectors.toList());
        }

        // Dosis agrupadas por documento normalizado
        List<ThDosisVacuna> todasDosis = dosisRepository.findAllByOrderByDocumentoAscFechaAplicacionAsc();
        Map<String, List<ThDosisVacuna>> dosisByDoc = new HashMap<>();
        for (ThDosisVacuna d : todasDosis) {
            String key = TextSanitizer.normalizarDocumento(d.getDocumento());
            if (!key.isEmpty()) {
                dosisByDoc.computeIfAbsent(key, k -> new ArrayList<>()).add(d);
            }
        }

        // Soportes activos agrupados por hoja_vida_id
        Map<Long, Set<String>> soportesByHv = new HashMap<>();
        for (Object[] row : soporteRepository.findAllHojaVidaIdAndTipoDocumentoActivos()) {
            if (row[0] instanceof Number idNum && row[1] != null) {
                soportesByHv.computeIfAbsent(idNum.longValue(), k -> new HashSet<>())
                        .add(TextSanitizer.sinTildesMayus(String.valueOf(row[1])));
            }
        }

        // Cursos completados/entregados por hoja_vida_id y usuario_id
        Map<Long, Set<String>> cursosByHv = new HashMap<>();
        Map<Long, Set<String>> cursosByUsuario = new HashMap<>();
        for (Object[] row : cursoAsignadoRepository.findAllResumenCursos()) {
            String nombreCurso = row[2] != null ? TextSanitizer.sinTildesMayus(String.valueOf(row[2])) : "";
            String estadoCurso = row[3] != null ? String.valueOf(row[3]).toUpperCase() : "";
            boolean cumplido = estadoCurso.contains("COMPLET") || estadoCurso.contains("ENTREG") || estadoCurso.contains("APROB") || estadoCurso.contains("FINALIZ");
            if (!cumplido || nombreCurso.isEmpty()) continue;
            if (row[0] instanceof Number hvNum) {
                cursosByHv.computeIfAbsent(hvNum.longValue(), k -> new HashSet<>()).add(nombreCurso);
            }
            if (row[1] instanceof Number uNum) {
                cursosByUsuario.computeIfAbsent(uNum.longValue(), k -> new HashSet<>()).add(nombreCurso);
            }
        }

        // Clasificar en Asistencial vs Administrativo
        List<HojaVida> asistenciales = new ArrayList<>();
        List<HojaVida> administrativos = new ArrayList<>();

        for (HojaVida hv : activas) {
            String doc = TextSanitizer.normalizarDocumento(hv.getCedula());
            ThListadoComplemento comp = compByDoc.get(doc);
            String hoja = clasificarHoja(hv, comp);
            if ("ADMINISTRATIVO".equals(hoja)) administrativos.add(hv);
            else asistenciales.add(hv);
        }

        Comparator<HojaVida> porNombre = Comparator.comparing(
                hv -> TextSanitizer.colapsarEspacios((hv.getNombres() != null ? hv.getNombres() : "") + " " + (hv.getApellidos() != null ? hv.getApellidos() : "")).toUpperCase(),
                String.CASE_INSENSITIVE_ORDER
        );
        asistenciales.sort(porNombre);
        administrativos.sort(porNombre);

        LocalDate hoy = LocalDate.now();

        try (InputStream is = new ClassPathResource(TEMPLATE_PATH).getInputStream();
             XSSFWorkbook wb = new XSSFWorkbook(is);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            PthStyles styles = new PthStyles(wb);

            XSSFSheet wsAsis = wb.getSheet("Asistencial");
            XSSFSheet wsAdm = wb.getSheet("Administrativo");
            XSSFSheet wsDosis = wb.getSheet("RegistroDosis");

            if (wsAsis != null) {
                llenarHojaAsistencial(wb, wsAsis, asistenciales, compByDoc, dosisByDoc, soportesByHv, cursosByHv, cursosByUsuario, styles, hoy);
            }
            if (wsAdm != null) {
                llenarHojaAdministrativo(wb, wsAdm, administrativos, compByDoc, dosisByDoc, soportesByHv, cursosByHv, cursosByUsuario, styles, hoy);
            }
            if (wsDosis != null) {
                llenarHojaRegistroDosis(wsDosis, todasDosis, styles);
            }

            // NO llamar XSSFFormulaEvaluator.evaluateAllFormulaCells(wb): POI no soporta _xlfn.MAXIFS.
            // Los resultados ya están cacheados en el XML y Excel recalculará al abrir.
            wb.setForceFormulaRecalculation(true);
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    private void llenarHojaAsistencial(
            XSSFWorkbook wb,
            XSSFSheet sheet,
            List<HojaVida> personas,
            Map<String, ThListadoComplemento> compByDoc,
            Map<String, List<ThDosisVacuna>> dosisByDoc,
            Map<Long, Set<String>> soportesByHv,
            Map<Long, Set<String>> cursosByHv,
            Map<Long, Set<String>> cursosByUsuario,
            PthStyles styles,
            LocalDate hoy
    ) {
        pruneRowsFrom(sheet, 6); // Eliminar fila 7 y filas fantasma residuales de la plantilla (sin neón verde)
        CreationHelper createHelper = wb.getCreationHelper();
        int startRow = 6; // Excel fila 7

        for (int i = 0; i < personas.size(); i++) {
            HojaVida hv = personas.get(i);
            int rIdx = startRow + i;
            int excelRow = rIdx + 1;
            Row row = getOrCreateRow(sheet, rIdx);
            row.setHeightInPoints(24f);

            String doc = TextSanitizer.normalizarDocumento(hv.getCedula());
            ThListadoComplemento comp = compByDoc.get(doc);
            List<ThDosisVacuna> dosis = dosisByDoc.getOrDefault(doc, Collections.emptyList());
            Set<String> soportes = soportesByHv.getOrDefault(hv.getId(), Collections.emptySet());
            Set<String> cursos = mergeCursos(hv, cursosByHv, cursosByUsuario);

            // A: #
            setStyledNumeric(row, 0, i + 1, styles.numCenter);
            // B: NOMBRES Y APELLIDOS
            setStyledString(row, 1, nombreCompletoMayus(hv), styles.textLeft);
            // C: DOCUMENTO DE IDENTIDAD (numérico si es solo dígitos para match con MAXIFS/COUNTIFS)
            setDocCell(row, 2, doc, styles.docCenter);
            // D: PERFIL
            String perfil = (comp != null && notBlank(comp.getPerfil())) ? comp.getPerfil() : todosLosCargos(hv).toUpperCase();
            setStyledString(row, 3, perfil, styles.textCenter);
            // E: UBICACIÓN DE SERVICIO
            setStyledString(row, 4, comp != null ? nvl(comp.getUbicacionServicio()) : "", styles.textCenter);
            // F: MODALIDAD
            setStyledString(row, 5, comp != null ? nvl(comp.getModalidad()) : "", styles.textCenter);
            // G: SEDE (Clinova manda, Excel fallback)
            String sedeClinova = todasLasSedes(hv).toUpperCase();
            String sede = !sedeClinova.isEmpty() ? sedeClinova : (comp != null ? nvl(comp.getSedeExcel()) : "");
            setStyledString(row, 6, sede, styles.textCenter);
            // H: HORARIO
            setStyledString(row, 7, comp != null ? nvl(comp.getHorario()) : "", styles.textCenter);
            // I: HOJA DE VIDA (Hipervínculo)
            String hvUrl = (comp != null && notBlank(comp.getHojaVidaUrl()) && comp.getHojaVidaUrl().contains("cedula="))
                    ? comp.getHojaVidaUrl()
                    : (BASE_HV_URL + doc.replace(" ", "%20"));
            Cell hvCell = setStyledString(row, 8, hvUrl, styles.linkCenter);
            try {
                Hyperlink link = createHelper.createHyperlink(HyperlinkType.URL);
                link.setAddress(hvUrl);
                hvCell.setHyperlink(link);
            } catch (Exception ignored) {
                // Conservar URL como texto si tiene caracteres no válidos
            }

            // J..R: Título, Rethus, Certificados (N/A en Excel manda; si hay soporte/curso en Clinova -> SI)
            setStyledString(row, 9, resolverCumplimiento(comp != null ? comp.getTituloProfesional() : null, soportes, cursos, "TITULO", "ACTA DE GRADO", "DIPLOMA"), styles.textCenter);
            setStyledString(row, 10, resolverCumplimiento(comp != null ? comp.getRethus() : null, soportes, cursos, "RETHUS"), styles.textCenter);
            setStyledString(row, 11, resolverCumplimiento(comp != null ? comp.getCertDuelo() : null, soportes, cursos, "DUELO"), styles.textCenter);
            setStyledString(row, 12, resolverCumplimiento(comp != null ? comp.getCertDonante() : null, soportes, cursos, "DONANTE"), styles.textCenter);
            setStyledString(row, 13, resolverCumplimiento(comp != null ? comp.getCertDolorPaliativo() : null, soportes, cursos, "DOLOR", "PALIATIVO"), styles.textCenter);
            setStyledString(row, 14, resolverCumplimiento(comp != null ? comp.getCertViolenciaSexual() : null, soportes, cursos, "VIOLENCIA SEXUAL", "VICTIMA"), styles.textCenter);
            setStyledString(row, 15, resolverCumplimiento(comp != null ? comp.getCertAgentesQuimicos() : null, soportes, cursos, "QUIMIC", "AGENTE"), styles.textCenter);
            setStyledString(row, 16, resolverCumplimiento(comp != null ? comp.getCertBls() : null, soportes, cursos, "BLS", "BASICO DE REANIMACION", "SOPORTE VITAL BASICO"), styles.textCenter);
            setStyledString(row, 17, resolverCumplimiento(comp != null ? comp.getCertAcls() : null, soportes, cursos, "ACLS", "AVANZADO"), styles.textCenter);

            // S: OBSERVACIONES
            setStyledString(row, 18, comp != null ? nvl(comp.getObservaciones()) : "", styles.textLeft);
            // T: COVID
            setStyledString(row, 19, comp != null ? nvl(comp.getCovid()) : "", styles.textCenter);
            // U: EXAMEN OCUPACIONAL
            setFechaOTexto(row, 20, comp != null ? comp.getExamenOcupacional() : null, comp != null ? comp.getExamenOcupacionalTexto() : null, styles.dateCenter, styles.textCenter);
            // V: TIPO DE CONTRATO (SIEMPRE DESDE CLINOVA, traducido al vocabulario del formato)
            setStyledString(row, 21, traducirContratoParaHoja(hv.getTipoContrato(), "ASISTENCIAL"), styles.textCenter);
            // W: INDUCCIÓN
            setStyledString(row, 22, comp != null ? nvl(comp.getInduccion()) : "", styles.textCenter);

            // X..AD: Estados de vacunas
            String estInfluenza = calcSimplePeriodVaccine(dosis, "INFLUENZA", 12, hoy);
            String estTripleViral = calcSimplePeriodVaccine(dosis, "TRIPLE VIRAL", 120, hoy);
            String estHepA = calcHepatitisA(dosis, hoy);
            String estHepB = calcHepatitisB(dosis, hoy);
            String estFiebre = calcFiebreAmarilla(dosis);
            String tipoTetano = comp != null && comp.getTipoTetano() != null ? comp.getTipoTetano() : "NINGUNO";
            String estTetMuj = ("HOMBRES".equals(tipoTetano)) ? "N/A" : calcTetanoMujeres(dosis, hoy);
            String estTetHom = ("MUJERES".equals(tipoTetano)) ? "N/A" : calcTetanoHombres(dosis, hoy);

            setVaccineFormulaCell(row, 23, formulaPeriodo("C" + excelRow, "Influenza", 12), estInfluenza, styles);
            setVaccineFormulaCell(row, 24, formulaPeriodo("C" + excelRow, "Triple Viral", 120), estTripleViral, styles);
            setVaccineTextCell(row, 25, estHepA, styles);
            setVaccineTextCell(row, 26, estHepB, styles);
            setVaccineFormulaCell(row, 27, formulaFiebreAmarilla("C" + excelRow), estFiebre, styles);
            setVaccineTextCell(row, 28, estTetMuj, styles);
            setVaccineTextCell(row, 29, estTetHom, styles);
        }

        if (!personas.isEmpty()) {
            int lastExcelRow = startRow + personas.size();
            aplicarFormatoCondicionalVacunas(sheet, "X7:AD" + lastExcelRow, "X7");
        }
    }

    private void llenarHojaAdministrativo(
            XSSFWorkbook wb,
            XSSFSheet sheet,
            List<HojaVida> personas,
            Map<String, ThListadoComplemento> compByDoc,
            Map<String, List<ThDosisVacuna>> dosisByDoc,
            Map<Long, Set<String>> soportesByHv,
            Map<Long, Set<String>> cursosByHv,
            Map<Long, Set<String>> cursosByUsuario,
            PthStyles styles,
            LocalDate hoy
    ) {
        pruneRowsFrom(sheet, 7); // Eliminar fila 8 y filas fantasma residuales de la plantilla (sin amarillo)
        int startRow = 7; // Excel fila 8

        for (int i = 0; i < personas.size(); i++) {
            HojaVida hv = personas.get(i);
            int rIdx = startRow + i;
            int excelRow = rIdx + 1;
            Row row = getOrCreateRow(sheet, rIdx);
            row.setHeightInPoints(24f);

            String doc = TextSanitizer.normalizarDocumento(hv.getCedula());
            ThListadoComplemento comp = compByDoc.get(doc);
            List<ThDosisVacuna> dosis = dosisByDoc.getOrDefault(doc, Collections.emptyList());
            Set<String> soportes = soportesByHv.getOrDefault(hv.getId(), Collections.emptySet());
            Set<String> cursos = mergeCursos(hv, cursosByHv, cursosByUsuario);

            // B: #
            setStyledNumeric(row, 1, i + 1, styles.numCenter);
            // C: NOMBRES Y APELLIDOS
            setStyledString(row, 2, nombreCompletoMayus(hv), styles.textLeft);
            // D: DOCUMENTO DE IDENTIDAD
            setDocCell(row, 3, doc, styles.docCenter);
            // E: PERFIL
            String perfil = (comp != null && notBlank(comp.getPerfil())) ? comp.getPerfil() : todosLosCargos(hv).toUpperCase();
            setStyledString(row, 4, perfil, styles.textCenter);
            // F: UBICACIÓN DE SERVICIO
            setStyledString(row, 5, comp != null ? nvl(comp.getUbicacionServicio()) : "", styles.textCenter);
            // G: MODALIDAD
            setStyledString(row, 6, comp != null ? nvl(comp.getModalidad()) : "", styles.textCenter);
            // H: SEDE (Clinova manda, Excel fallback)
            String sedeClinova = todasLasSedes(hv).toUpperCase();
            String sede = !sedeClinova.isEmpty() ? sedeClinova : (comp != null ? nvl(comp.getSedeExcel()) : "");
            setStyledString(row, 7, sede, styles.textCenter);
            // I: HORARIO
            setStyledString(row, 8, comp != null ? nvl(comp.getHorario()) : "", styles.textCenter);

            // J..O: Título y 5 cursos institucionales
            setStyledString(row, 9, resolverCumplimiento(comp != null ? comp.getTituloProfesional() : null, soportes, cursos, "TITULO", "ACTA DE GRADO", "DIPLOMA"), styles.textCenter);
            setStyledString(row, 10, resolverCumplimiento(comp != null ? comp.getCursoSeguridadPaciente() : null, soportes, cursos, "SEGURIDAD DEL PACIENTE"), styles.textCenter);
            setStyledString(row, 11, resolverCumplimiento(comp != null ? comp.getCursoHumanizacion() : null, soportes, cursos, "HUMANIZACION"), styles.textCenter);
            setStyledString(row, 12, resolverCumplimiento(comp != null ? comp.getCursoVictimasConflicto() : null, soportes, cursos, "VICTIMA", "CONFLICTO"), styles.textCenter);
            setStyledString(row, 13, resolverCumplimiento(comp != null ? comp.getCursoPrimeraAyudaPsico() : null, soportes, cursos, "PRIMERA AYUDA", "PRIMEROS AUXILIOS PSICO"), styles.textCenter);
            setStyledString(row, 14, resolverCumplimiento(comp != null ? comp.getCursoHigieneManos() : null, soportes, cursos, "HIGIENE DE MANOS", "LAVADO DE MANOS"), styles.textCenter);

            // P..R: Influenza adm, Fiebre Amarilla adm, COVID
            setStyledString(row, 15, comp != null ? nvl(comp.getVacInfluenzaAdm()) : "", styles.textCenter);
            setStyledString(row, 16, comp != null ? nvl(comp.getVacFiebreAmarillaAdm()) : "", styles.textCenter);
            setStyledString(row, 17, comp != null ? nvl(comp.getCovid()) : "", styles.textCenter);

            // S: EXAMEN OCUPACIONAL
            setFechaOTexto(row, 18, comp != null ? comp.getExamenOcupacional() : null, comp != null ? comp.getExamenOcupacionalTexto() : null, styles.dateCenter, styles.textCenter);
            // T: TIPO DE CONTRATO (SIEMPRE DESDE CLINOVA, traducido al vocabulario Administrativo)
            setStyledString(row, 19, traducirContratoParaHoja(hv.getTipoContrato(), "ADMINISTRATIVO"), styles.textCenter);
            // U: INDUCCIÓN
            setStyledString(row, 20, comp != null ? nvl(comp.getInduccion()) : "", styles.textCenter);

            // V..W: Estado Influenza y Triple Viral
            String estInfluenza = calcSimplePeriodVaccine(dosis, "INFLUENZA", 12, hoy);
            String estTripleViral = calcSimplePeriodVaccine(dosis, "TRIPLE VIRAL", 120, hoy);
            setVaccineFormulaCell(row, 21, formulaPeriodo("D" + excelRow, "Influenza", 12), estInfluenza, styles);
            setVaccineFormulaCell(row, 22, formulaPeriodo("D" + excelRow, "Triple Viral", 120), estTripleViral, styles);
        }

        if (!personas.isEmpty()) {
            int lastExcelRow = startRow + personas.size();
            aplicarFormatoCondicionalVacunas(sheet, "V8:W" + lastExcelRow, "V8");
        }
    }

    private void llenarHojaRegistroDosis(XSSFSheet sheet, List<ThDosisVacuna> dosis, PthStyles styles) {
        pruneRowsFrom(sheet, 1); // Eliminar filas fantasma residuales (hasta 8214 en la plantilla original)
        int startRow = 1; // Excel fila 2
        for (int i = 0; i < dosis.size(); i++) {
            ThDosisVacuna d = dosis.get(i);
            Row row = getOrCreateRow(sheet, startRow + i);
            setDocCell(row, 0, TextSanitizer.normalizarDocumento(d.getDocumento()), styles.docCenter);
            setStyledString(row, 1, nvl(d.getNombreVacuna()), styles.textLeft);
            setStyledString(row, 2, nvl(d.getDetalleDosis()), styles.textCenter);
            Cell cFecha = row.createCell(3);
            if (d.getFechaAplicacion() != null) {
                cFecha.setCellValue(d.getFechaAplicacion());
            }
            cFecha.setCellStyle(styles.dateCenter);
        }
    }

    // =========================================================================
    // CÁLCULO DE ESTADOS DE VACUNACIÓN Y FÓRMULAS COMPATIBLES
    // =========================================================================

    private String formulaPeriodo(String docCellRef, String nombreVacuna, int mesesVigencia) {
        return String.format(
                "IF(COUNTIFS(RegistroDosis!$A:$A,%s,RegistroDosis!$B:$B,\"%s\")=0,\"Sin Registro\"," +
                "IF(EDATE(_xlfn.MAXIFS(RegistroDosis!$D:$D,RegistroDosis!$A:$A,%s,RegistroDosis!$B:$B,\"%s\"),%d)<TODAY(),\"Vencido\"," +
                "IF(EDATE(_xlfn.MAXIFS(RegistroDosis!$D:$D,RegistroDosis!$A:$A,%s,RegistroDosis!$B:$B,\"%s\"),%d)<=TODAY()+%d,\"Próximo\",\"Vigente\")))",
                docCellRef, nombreVacuna, docCellRef, nombreVacuna, mesesVigencia,
                docCellRef, nombreVacuna, mesesVigencia, PROXIMO_DIAS
        );
    }

    private String formulaFiebreAmarilla(String docCellRef) {
        return String.format(
                "IF(COUNTIFS(RegistroDosis!$A:$A,%s,RegistroDosis!$B:$B,\"Fiebre Amarilla\")>0,\"Vigente (Dosis Única)\",\"Sin Registro\")",
                docCellRef
        );
    }

    private String calcSimplePeriodVaccine(List<ThDosisVacuna> dosis, String vacKeyUpper, int meses, LocalDate hoy) {
        LocalDate ultima = ultimaFecha(dosis, vacKeyUpper);
        if (ultima == null) return "Sin Registro";
        LocalDate proxima = ultima.plusMonths(meses);
        if (proxima.isBefore(hoy)) return "Vencido";
        if (!proxima.isAfter(hoy.plusDays(PROXIMO_DIAS))) return "Próximo";
        return "Vigente";
    }

    private String calcFiebreAmarilla(List<ThDosisVacuna> dosis) {
        return ultimaFecha(dosis, "FIEBRE AMARILLA") != null ? "Vigente (Dosis Única)" : "Sin Registro";
    }

    private String calcHepatitisA(List<ThDosisVacuna> dosis, LocalDate hoy) {
        List<LocalDate> fechas = fechasPorVacuna(dosis, "HEPATITIS A");
        if (fechas.isEmpty()) return "Sin Registro";
        if (fechas.size() >= 2) return "Vigente (Esquema Completo)";
        LocalDate proxima = fechas.get(fechas.size() - 1).plusMonths(6);
        if (proxima.isBefore(hoy)) return "Vencido (Falta Dosis 2)";
        if (!proxima.isAfter(hoy.plusDays(PROXIMO_DIAS))) return "Próximo (Falta Dosis 2)";
        return "Vigente (Pendiente Dosis 2)";
    }

    private String calcHepatitisB(List<ThDosisVacuna> dosis, LocalDate hoy) {
        List<LocalDate> fechas = fechasPorVacuna(dosis, "HEPATITIS B");
        if (fechas.isEmpty()) return "Sin Registro";
        if (fechas.size() >= 3) return "Vigente (Esquema Completo)";
        int siguiente = fechas.size() + 1;
        long mesesEspera = (fechas.size() == 1) ? 1 : 5;
        LocalDate proxima = fechas.get(fechas.size() - 1).plusMonths(mesesEspera);
        if (proxima.isBefore(hoy)) return "Vencido (Falta Dosis " + siguiente + ")";
        if (!proxima.isAfter(hoy.plusDays(PROXIMO_DIAS))) return "Próximo (Falta Dosis " + siguiente + ")";
        return "Vigente (Pendiente Dosis " + siguiente + ")";
    }

    private String calcTetanoMujeres(List<ThDosisVacuna> dosis, LocalDate hoy) {
        return calcTetanoGenerico(fechasPorVacuna(dosis, "TETANO MUJERES"), 5, hoy);
    }

    private String calcTetanoHombres(List<ThDosisVacuna> dosis, LocalDate hoy) {
        return calcTetanoGenerico(fechasPorVacuna(dosis, "TETANO HOMBRES"), 3, hoy);
    }

    private String calcTetanoGenerico(List<LocalDate> fechas, int totalEsquema, LocalDate hoy) {
        if (fechas.isEmpty()) return "Sin Registro";
        LocalDate ultima = fechas.get(fechas.size() - 1);
        if (fechas.size() >= totalEsquema) {
            LocalDate refuerzo = ultima.plusYears(10);
            if (refuerzo.isBefore(hoy)) return "Vencido (Falta Refuerzo)";
            if (!refuerzo.isAfter(hoy.plusDays(PROXIMO_DIAS))) return "Próximo (Refuerzo)";
            return "Vigente (Pendiente Refuerzo)";
        }
        int siguiente = fechas.size() + 1;
        LocalDate proxima = (fechas.size() == 1) ? ultima.plusMonths(1)
                : (fechas.size() == 2) ? ultima.plusMonths(6) : ultima.plusYears(1);
        if (proxima.isBefore(hoy)) return "Vencido (Falta Dosis " + siguiente + ")";
        if (!proxima.isAfter(hoy.plusDays(PROXIMO_DIAS))) return "Próximo (Dosis " + siguiente + ")";
        return "Vigente (Pendiente Dosis " + siguiente + ")";
    }

    private List<LocalDate> fechasPorVacuna(List<ThDosisVacuna> dosis, String vacSinTildesMayus) {
        return dosis.stream()
                .filter(d -> TextSanitizer.sinTildesMayus(d.getNombreVacuna()).equals(vacSinTildesMayus) && d.getFechaAplicacion() != null)
                .map(ThDosisVacuna::getFechaAplicacion)
                .sorted()
                .toList();
    }

    private LocalDate ultimaFecha(List<ThDosisVacuna> dosis, String vacSinTildesMayus) {
        List<LocalDate> f = fechasPorVacuna(dosis, vacSinTildesMayus);
        return f.isEmpty() ? null : f.get(f.size() - 1);
    }

    private void aplicarFormatoCondicionalVacunas(XSSFSheet sheet, String rango, String primeraCelda) {
        SheetConditionalFormatting scf = sheet.getSheetConditionalFormatting();
        CellRangeAddress[] regions = { CellRangeAddress.valueOf(rango) };

        addContainsRule(scf, regions, "ISNUMBER(SEARCH(\"Vigente\"," + primeraCelda + "))", new java.awt.Color(198, 239, 206), new java.awt.Color(0, 97, 0));
        addContainsRule(scf, regions, "ISNUMBER(SEARCH(\"Próximo\"," + primeraCelda + "))", new java.awt.Color(255, 235, 156), new java.awt.Color(156, 101, 0));
        addContainsRule(scf, regions, "ISNUMBER(SEARCH(\"Vencido\"," + primeraCelda + "))", new java.awt.Color(255, 199, 206), new java.awt.Color(156, 0, 6));
        addContainsRule(scf, regions, primeraCelda + "=\"Sin Registro\"", new java.awt.Color(226, 232, 240), new java.awt.Color(71, 85, 105));
    }

    private void addContainsRule(SheetConditionalFormatting scf, CellRangeAddress[] regions, String formula,
                                 java.awt.Color bg, java.awt.Color fg) {
        ConditionalFormattingRule rule = scf.createConditionalFormattingRule(formula);
        PatternFormatting fill = rule.createPatternFormatting();
        fill.setFillBackgroundColor(new XSSFColor(bg, null));
        fill.setFillForegroundColor(new XSSFColor(bg, null));
        fill.setFillPattern(PatternFormatting.SOLID_FOREGROUND);
        FontFormatting font = rule.createFontFormatting();
        font.setFontColor(new XSSFColor(fg, null));
        font.setFontStyle(false, true);
        scf.addConditionalFormatting(regions, rule);
    }

    // =========================================================================
    // REGLAS DE NEGOCIO (CLASIFICACIÓN, CONTRATO, SOPORTES, HUELLA MD5)
    // =========================================================================

    private boolean isActivo(HojaVida hv) {
        if (hv == null) return false;
        if (hv.getFechaRetiro() != null && !hv.getFechaRetiro().isAfter(LocalDate.now())) return false;
        String e = hv.getEstado();
        if (e == null || e.trim().isEmpty()) return false;
        String upper = e.trim().toUpperCase();
        return !upper.contains("INACTIVO") && !upper.contains("RETIR") && !upper.contains("DESCARTA");
    }

    private String clasificarHoja(HojaVida hv, ThListadoComplemento comp) {
        if (comp != null && notBlank(comp.getHoja())) {
            return "ADMINISTRATIVO".equalsIgnoreCase(comp.getHoja()) ? "ADMINISTRATIVO" : "ASISTENCIAL";
        }
        String perfilVac = TextSanitizer.sinTildesMayus(hv.getPerfilVacunacion());
        if (perfilVac.contains("ADMINISTRAT")) return "ADMINISTRATIVO";
        if (perfilVac.contains("ASISTENC")) return "ASISTENCIAL";

        String cargos = TextSanitizer.sinTildesMayus(todosLosCargos(hv));
        for (String kw : ASIST_CARGO_KEYWORDS) {
            if (cargos.contains(kw)) return "ASISTENCIAL";
        }
        for (String kw : ADMIN_CARGO_KEYWORDS) {
            if (cargos.contains(kw)) return "ADMINISTRATIVO";
        }
        return "ASISTENCIAL";
    }

    /**
     * Traduce el tipo de contrato REAL de Clinova (hojas_vida.tipo_contrato) al
     * vocabulario oficial del formato PTH-FO-08 sin modificar nunca la BD.
     */
    private String traducirContratoParaHoja(String contratoClinova, String hoja) {
        String s = TextSanitizer.sinTildesMayus(contratoClinova);
        if (s.isEmpty()) return "";
        if (s.contains("PRESTAC") || s.contains("OPS") || s.contains("HONORARIO")
                || s.contains("CONTRATISTA") || s.contains("PROVEEDOR")) {
            return "ADMINISTRATIVO".equalsIgnoreCase(hoja) ? "OPS" : "CONTRATISTA";
        }
        if (s.contains("NOMINA") || s.contains("FIJO") || s.contains("INDEFINIDO")
                || s.contains("OBRA") || s.contains("LABOR") || s.contains("APRENDIZ")
                || s.contains("TEMPORAL") || s.contains("PLANTA") || s.contains("DIRECTO")) {
            return "NOMINA";
        }
        return contratoClinova.trim().toUpperCase();
    }

    private String resolverCumplimiento(String valorExcel, Set<String> soportesHv, Set<String> cursosCumplidos, String... keywords) {
        if ("N/A".equalsIgnoreCase(valorExcel)) return "N/A";
        if ("SI".equalsIgnoreCase(valorExcel)) return "SI";
        for (String kw : keywords) {
            String k = TextSanitizer.sinTildesMayus(kw);
            for (String s : soportesHv) {
                if (s.contains(k)) return "SI";
            }
            for (String c : cursosCumplidos) {
                if (c.contains(k)) return "SI";
            }
        }
        return valorExcel != null ? valorExcel : "";
    }

    private Set<String> mergeCursos(HojaVida hv, Map<Long, Set<String>> byHv, Map<Long, Set<String>> byUser) {
        Set<String> out = new HashSet<>();
        if (hv.getId() != null) out.addAll(byHv.getOrDefault(hv.getId(), Collections.emptySet()));
        if (hv.getUsuario() != null && hv.getUsuario().getId() != null) {
            out.addAll(byUser.getOrDefault(hv.getUsuario().getId(), Collections.emptySet()));
        }
        return out;
    }

    private Map<String, Object> calcularHuellaHojaVida() {
        try {
            return jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS total,
                       CAST(COALESCE(BIT_XOR(CONV(SUBSTR(MD5(CONCAT_WS('|',
                           id,
                           COALESCE(cedula, ''),
                           COALESCE(nombres, ''),
                           COALESCE(apellidos, ''),
                           COALESCE(tipo_contrato, ''),
                           COALESCE(estado, '')
                       )), 1, 16), 16, 10)), 0) AS CHAR) AS checksum
                FROM hojas_vida
            """);
        } catch (Exception e) {
            // Fallback seguro para entornos no MySQL (p.ej. tests unitarios)
            log.warn("No se pudo calcular huella MD5 SQL en hojas_vida: {}", e.getMessage());
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("total", hojaVidaRepository.count());
            fallback.put("checksum", "NO_MYSQL");
            return fallback;
        }
    }

    // =========================================================================
    // UTILIDADES DE CELDAS, ESTILOS Y NORMALIZACIÓN
    // =========================================================================

    private void setVaccineFormulaCell(Row row, int col, String formula, String cachedResult, PthStyles styles) {
        Cell cell = row.createCell(col);
        cell.setCellFormula(formula);
        cell.setCellStyle(styles.vaccineStyle(cachedResult));
        if (cell instanceof XSSFCell xc && cachedResult != null) {
            xc.getCTCell().setT(STCellType.STR);
            xc.getCTCell().setV(cachedResult);
        }
    }

    private void setVaccineTextCell(Row row, int col, String value, PthStyles styles) {
        Cell cell = row.createCell(col);
        cell.setCellValue(nvl(value));
        cell.setCellStyle(styles.vaccineStyle(value));
    }

    private void setDocCell(Row row, int col, String doc, CellStyle style) {
        Cell cell = row.createCell(col);
        if (doc != null && REGEX_DIGITS_ONLY.matcher(doc).matches() && doc.length() <= 15) {
            cell.setCellValue(Double.parseDouble(doc));
        } else {
            cell.setCellValue(nvl(doc));
        }
        cell.setCellStyle(style);
    }

    private Cell setStyledString(Row row, int col, String val, CellStyle style) {
        Cell cell = row.createCell(col);
        cell.setCellValue(nvl(val));
        cell.setCellStyle(style);
        return cell;
    }

    private Cell setStyledNumeric(Row row, int col, double val, CellStyle style) {
        Cell cell = row.createCell(col);
        cell.setCellValue(val);
        cell.setCellStyle(style);
        return cell;
    }

    private void setFechaOTexto(Row row, int col, LocalDate fecha, String textoFallback, CellStyle dateStyle, CellStyle textStyle) {
        Cell cell = row.createCell(col);
        if (fecha != null) {
            cell.setCellValue(fecha);
            cell.setCellStyle(dateStyle);
        } else {
            cell.setCellValue(nvl(textoFallback));
            cell.setCellStyle(textStyle);
        }
    }

    private Row getOrCreateRow(Sheet sheet, int idx) {
        Row r = sheet.getRow(idx);
        return r != null ? r : sheet.createRow(idx);
    }

    private void pruneRowsFrom(Sheet sheet, int startRowIdx) {
        int last = sheet.getLastRowNum();
        for (int r = last; r >= startRowIdx; r--) {
            Row row = sheet.getRow(r);
            if (row != null) {
                sheet.removeRow(row);
            }
        }
    }

    private XSSFSheet findSheetIgnoreCase(XSSFWorkbook wb, String expected) {
        for (int i = 0; i < wb.getNumberOfSheets(); i++) {
            if (wb.getSheetName(i).trim().equalsIgnoreCase(expected)) {
                return wb.getSheetAt(i);
            }
        }
        return null;
    }

    private boolean isBlankCell(Cell cell) {
        return cell == null || cell.getCellType() == CellType.BLANK;
    }

    private boolean isFormulaCell(Cell cell) {
        return cell != null && cell.getCellType() == CellType.FORMULA;
    }

    private String readString(Cell cell, DataFormatter formatter) {
        if (cell == null) return "";
        return switch (cell.getCellType()) {
            case BLANK -> "";
            case STRING -> TextSanitizer.cleanMojibake(cell.getStringCellValue());
            case NUMERIC -> {
                if (DateUtil.isCellDateFormatted(cell)) {
                    yield formatter.formatCellValue(cell).trim();
                }
                double v = cell.getNumericCellValue();
                if (v == Math.floor(v) && !Double.isInfinite(v) && Math.abs(v) < 1e15) {
                    yield String.valueOf((long) v);
                }
                yield formatter.formatCellValue(cell).trim();
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> "";
            default -> TextSanitizer.cleanMojibake(formatter.formatCellValue(cell));
        };
    }

    private String readDoc(Cell cell, DataFormatter formatter) {
        if (cell == null) return "";
        if (cell.getCellType() == CellType.NUMERIC) {
            double v = cell.getNumericCellValue();
            if (v == Math.floor(v) && !Double.isInfinite(v) && v > 0) {
                return String.valueOf((long) v);
            }
        }
        return TextSanitizer.normalizarDocumento(readString(cell, formatter));
    }

    private DateParseResult parseDateCell(Cell cell, DataFormatter formatter, int minYear, int maxYear) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return new DateParseResult(null, null, null, false);
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            double num = cell.getNumericCellValue();
            if (DateUtil.isCellDateFormatted(cell) && DateUtil.isValidExcelDate(num)) {
                try {
                    LocalDate d = cell.getLocalDateTimeCellValue().toLocalDate();
                    if (d.getYear() >= minYear && d.getYear() <= maxYear) {
                        return new DateParseResult(d, null, d.toString(), false);
                    }
                    return new DateParseResult(null, d.toString(), d.toString(), false);
                } catch (Exception ignored) {
                    // Continuar como texto fallback
                }
            }
            String numTxt = (num == Math.floor(num) && Math.abs(num) < 1e15)
                    ? String.valueOf((long) num) : String.valueOf(num);
            return new DateParseResult(null, truncate(numTxt, 100), numTxt, false);
        }

        String s = TextSanitizer.colapsarEspacios(readString(cell, formatter));
        if (s.isEmpty() || "-".equals(s) || s.startsWith("#")) {
            return new DateParseResult(null, s.startsWith("#") ? truncate(s, 100) : null, s, false);
        }

        Matcher mIso = REGEX_ISO_DATE.matcher(s);
        if (mIso.matches()) {
            try {
                LocalDate d = LocalDate.of(Integer.parseInt(mIso.group(1)), Integer.parseInt(mIso.group(2)), Integer.parseInt(mIso.group(3)));
                if (d.getYear() >= minYear && d.getYear() <= maxYear) return new DateParseResult(d, null, s, false);
            } catch (Exception ignored) {}
        }
        Matcher mDmy = REGEX_DMY_DATE.matcher(s);
        if (mDmy.matches()) {
            try {
                LocalDate d = LocalDate.of(Integer.parseInt(mDmy.group(3)), Integer.parseInt(mDmy.group(2)), Integer.parseInt(mDmy.group(1)));
                if (d.getYear() >= minYear && d.getYear() <= maxYear) return new DateParseResult(d, null, s, false);
            } catch (Exception ignored) {}
        }
        Matcher mTypo = REGEX_DMY_TYPO.matcher(s);
        if (mTypo.matches()) {
            try {
                LocalDate d = LocalDate.of(Integer.parseInt(mTypo.group(3)), Integer.parseInt(mTypo.group(2)), Integer.parseInt(mTypo.group(1)));
                if (d.getYear() >= minYear && d.getYear() <= maxYear) return new DateParseResult(d, null, s, true);
            } catch (Exception ignored) {}
        }

        return new DateParseResult(null, truncate(s, 100), s, false);
    }

    private String normFlag(String raw) {
        String s = TextSanitizer.sinTildesMayus(raw);
        if (s.isEmpty() || "-".equals(s)) return null;
        if ("SI".equals(s)) return "SI";
        if ("NO".equals(s)) return "NO";
        if ("N/A".equals(s) || "NA".equals(s) || "N.A".equals(s) || "N.A.".equals(s)) return "N/A";
        return truncate(s, 20);
    }

    private String normObservaciones(String raw) {
        String s = TextSanitizer.colapsarEspacios(raw);
        if (s.isEmpty() || "-".equals(s)) return null;
        String low = TextSanitizer.sinTildesMayus(s);
        if ("SOPORTES VALIDADOS".equals(low) || "SOPORTES VALIDOS".equals(low) || "SPORTES VALIDADOS".equals(low)) {
            return "Soportes validados";
        }
        return s;
    }

    private String normCovid(String raw) {
        String s = TextSanitizer.colapsarEspacios(raw).toUpperCase();
        if (s.isEmpty() || "-".equals(s)) return null;
        Matcher m = REGEX_COVID.matcher(s);
        if (m.matches()) s = m.group(1) + " DOSIS";
        return truncate(s, 60);
    }

    private String normHorario(String raw) {
        String s = TextSanitizer.colapsarEspacios(raw).toUpperCase();
        if (s.isEmpty() || "-".equals(s)) return null;
        Matcher m = REGEX_HORAS.matcher(s);
        if (m.matches()) return m.group(1) + " HORAS";
        s = s.replaceAll("\\bA\\s+M\\b", "AM")
             .replaceAll("\\bP\\.\\s*M\\.?\\b", "PM")
             .replaceAll("\\bP\\s+M\\b", "PM")
             .replaceAll("\\s*-\\s*", " - ");
        return truncate(TextSanitizer.colapsarEspacios(s), 150);
    }

    private String normUpper(String raw, int maxLen) {
        String s = TextSanitizer.colapsarEspacios(raw).toUpperCase();
        if (s.isEmpty() || "-".equals(s)) return null;
        return truncate(s, maxLen);
    }

    private String nombreCompletoMayus(HojaVida hv) {
        String n = TextSanitizer.cleanMojibake(hv.getNombres());
        String a = TextSanitizer.cleanMojibake(hv.getApellidos());
        return TextSanitizer.colapsarEspacios(n + " " + a).toUpperCase();
    }

    private String todosLosCargos(HojaVida hv) {
        LinkedHashMap<Long, String> ordenados = new LinkedHashMap<>();
        if (hv.getUsuario() != null && hv.getUsuario().getCargo() != null && hv.getUsuario().getCargo().getId() != null) {
            ordenados.put(hv.getUsuario().getCargo().getId(), TextSanitizer.cleanMojibake(hv.getUsuario().getCargo().getNombre()));
        }
        if (hv.getCargos() != null) {
            for (Cargo c : hv.getCargos()) {
                if (c != null && c.getId() != null) {
                    ordenados.putIfAbsent(c.getId(), TextSanitizer.cleanMojibake(c.getNombre()));
                }
            }
        }
        return String.join(", ", ordenados.values());
    }

    private String todasLasSedes(HojaVida hv) {
        if (hv.getSedes() == null || hv.getSedes().isEmpty()) return "";
        return hv.getSedes().stream()
                .map(s -> TextSanitizer.cleanMojibake(s.getNombre()))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.joining(", "));
    }

    private boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private String nvl(String s) {
        return s != null ? s : "";
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    private Map<String, Object> mapOf(Object... kvs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kvs.length; i += 2) {
            m.put(String.valueOf(kvs[i]), kvs[i + 1]);
        }
        return m;
    }

    private record ParsedComplemento(int fila, String hoja, String nombre, ThListadoComplemento entity) {}
    private record ParsedDosis(String documento, String vacuna, String detalle, LocalDate fecha) {}
    private record DateParseResult(LocalDate date, String fallbackText, String rawText, boolean repairedTypo) {}

    private static final class PthStyles {
        final CellStyle numCenter;
        final CellStyle docCenter;
        final CellStyle textLeft;
        final CellStyle textCenter;
        final CellStyle linkCenter;
        final CellStyle dateCenter;
        final CellStyle vacVigente;
        final CellStyle vacProximo;
        final CellStyle vacVencido;
        final CellStyle vacSinRegistro;
        final CellStyle vacNa;

        PthStyles(XSSFWorkbook wb) {
            DataFormat df = wb.createDataFormat();
            short textFmt = df.getFormat("@");
            short dateFmt = df.getFormat("dd/mm/yyyy");
            short intFmt = df.getFormat("0");

            numCenter = baseStyle(wb, HorizontalAlignment.CENTER, false, null, null);
            numCenter.setDataFormat(intFmt);

            docCenter = baseStyle(wb, HorizontalAlignment.CENTER, false, null, null);
            docCenter.setDataFormat(intFmt);

            textLeft = baseStyle(wb, HorizontalAlignment.LEFT, false, null, null);
            textLeft.setDataFormat(textFmt);

            textCenter = baseStyle(wb, HorizontalAlignment.CENTER, false, null, null);
            textCenter.setDataFormat(textFmt);

            linkCenter = baseStyle(wb, HorizontalAlignment.CENTER, false, null, new java.awt.Color(2, 132, 199));
            XSSFFont linkFont = wb.createFont();
            linkFont.setFontName("Calibri");
            linkFont.setFontHeightInPoints((short) 10);
            linkFont.setUnderline(Font.U_SINGLE);
            linkFont.setColor(new XSSFColor(new java.awt.Color(2, 132, 199), null));
            linkCenter.setFont(linkFont);

            dateCenter = baseStyle(wb, HorizontalAlignment.CENTER, false, null, null);
            dateCenter.setDataFormat(dateFmt);

            vacVigente = baseStyle(wb, HorizontalAlignment.CENTER, true, new java.awt.Color(198, 239, 206), new java.awt.Color(0, 97, 0));
            vacProximo = baseStyle(wb, HorizontalAlignment.CENTER, true, new java.awt.Color(255, 235, 156), new java.awt.Color(156, 101, 0));
            vacVencido = baseStyle(wb, HorizontalAlignment.CENTER, true, new java.awt.Color(255, 199, 206), new java.awt.Color(156, 0, 6));
            vacSinRegistro = baseStyle(wb, HorizontalAlignment.CENTER, false, new java.awt.Color(226, 232, 240), new java.awt.Color(71, 85, 105));
            vacNa = baseStyle(wb, HorizontalAlignment.CENTER, false, new java.awt.Color(248, 250, 252), new java.awt.Color(100, 116, 139));
        }

        private XSSFCellStyle baseStyle(XSSFWorkbook wb, HorizontalAlignment align, boolean bold, java.awt.Color bg, java.awt.Color fg) {
            XSSFCellStyle st = wb.createCellStyle();
            st.setAlignment(align);
            st.setVerticalAlignment(VerticalAlignment.CENTER);
            st.setWrapText(true);
            st.setBorderTop(BorderStyle.THIN);
            st.setBorderBottom(BorderStyle.THIN);
            st.setBorderLeft(BorderStyle.THIN);
            st.setBorderRight(BorderStyle.THIN);
            if (bg != null) {
                st.setFillForegroundColor(new XSSFColor(bg, null));
                st.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            XSSFFont f = wb.createFont();
            f.setFontName("Calibri");
            f.setFontHeightInPoints((short) 10);
            f.setBold(bold);
            if (fg != null) {
                f.setColor(new XSSFColor(fg, null));
            }
            st.setFont(f);
            return st;
        }

        CellStyle vaccineStyle(String estado) {
            if (estado == null || estado.isBlank()) return vacSinRegistro;
            String u = estado.toUpperCase();
            if ("N/A".equals(u)) return vacNa;
            if (u.contains("VENCIDO")) return vacVencido;
            if (u.contains("PRÓXIMO") || u.contains("PROXIMO")) return vacProximo;
            if (u.contains("VIGENTE")) return vacVigente;
            return vacSinRegistro;
        }
    }
}
