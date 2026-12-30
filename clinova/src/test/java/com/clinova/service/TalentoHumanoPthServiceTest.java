package com.clinova.service;

import com.clinova.entity.*;
import com.clinova.repository.*;
import com.clinova.util.TextSanitizer;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TalentoHumanoPthServiceTest {

    @Mock private HojaVidaRepository hojaVidaRepository;
    @Mock private ThListadoComplementoRepository complementoRepository;
    @Mock private ThDosisVacunaRepository dosisRepository;
    @Mock private SoporteRepository soporteRepository;
    @Mock private CursoAsignadoRepository cursoAsignadoRepository;
    @Mock private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private TalentoHumanoPthService service;

    @Test
    void testCleanMojibake() {
        assertEquals("AUXILIAR DE ENFERMERÍA", TextSanitizer.cleanMojibake("AUXILIAR DE ENFERMERÃA"));
        assertEquals("AUXILIAR DE ENFERMERÍA", TextSanitizer.cleanMojibake("AUXILIAR DE ENFERMERÃ\u00adA"));
        assertEquals("PPT 1043389", TextSanitizer.normalizarDocumento("PPT  1043389"));
        assertEquals("1093790741", TextSanitizer.normalizarDocumento("1093790741.0"));
    }

    @Test
    void testExportarYReimportarDryRunPthFo08() throws Exception {
        Cargo cAsis = Cargo.builder().id(1L).nombre("AUXILIAR DE ENFERMERÃA").build();
        Cargo cAdm = Cargo.builder().id(2L).nombre("AUXILIAR ADMINISTRATIVO").build();
        Sede sPami = Sede.builder().id(1L).nombre("SEDE PAMI").build();

        HojaVida hvAsis = HojaVida.builder()
                .id(10L).cedula("1093790741").nombres("LISBETH").apellidos("ANGARITA")
                .estado("ACTIVO").tipoContrato("Término fijo")
                .cargos(List.of(cAsis)).sedes(List.of(sPami)).build();

        HojaVida hvAdm = HojaVida.builder()
                .id(11L).cedula("1004877152").nombres("ANGELLKHA").apellidos("RIVEROS")
                .estado("ACTIVO").tipoContrato("Prestación de servicios")
                .cargos(List.of(cAdm)).sedes(List.of(sPami)).build();

        ThListadoComplemento compAsis = ThListadoComplemento.builder()
                .documento("1093790741").hoja("ASISTENCIAL").perfil("AUXILIAR DE ENFERMERIA")
                .ubicacionServicio("CONSULTA EXTERNA").modalidad("INTRAMURAL").horario("8 HORAS")
                .tituloProfesional("SI").rethus("SI").certDuelo("N/A").certBls("SI")
                .observaciones("Soportes validados").covid("3 DOSIS")
                .examenOcupacional(LocalDate.of(2026, 2, 17)).induccion("SI")
                .tipoTetano("MUJERES").contratoExcel("CONTRATISTA").build();

        ThDosisVacuna dInf = ThDosisVacuna.builder()
                .documento("1093790741").nombreVacuna("Influenza").detalleDosis("Refuerzo Anual")
                .fechaAplicacion(LocalDate.now().minusMonths(2)).build();

        ThDosisVacuna dFa = ThDosisVacuna.builder()
                .documento("1093790741").nombreVacuna("Fiebre Amarilla").detalleDosis("1 Dosis")
                .fechaAplicacion(LocalDate.of(2024, 5, 10)).build();

        when(hojaVidaRepository.findAllWithDetails()).thenReturn(List.of(hvAsis, hvAdm));
        when(complementoRepository.findAll()).thenReturn(List.of(compAsis));
        when(dosisRepository.findAllByOrderByDocumentoAscFechaAplicacionAsc()).thenReturn(List.of(dInf, dFa));
        when(soporteRepository.findAllHojaVidaIdAndTipoDocumentoActivos()).thenReturn(List.of());
        when(cursoAsignadoRepository.findAllResumenCursos()).thenReturn(List.of());
        when(jdbcTemplate.queryForMap(anyString())).thenReturn(Map.of("total", 2L, "checksum", "ABC123"));

        byte[] xlsxBytes = service.exportarPthFo08("ACTIVOS");
        assertNotNull(xlsxBytes);
        assertTrue(xlsxBytes.length > 50_000, "El XLSX debe preservar la plantilla y sus logos");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            assertEquals(4, wb.getNumberOfSheets());
            assertNotNull(wb.getSheet("Asistencial"));
            assertNotNull(wb.getSheet("Administrativo"));
            assertNotNull(wb.getSheet("Listas"));
            assertNotNull(wb.getSheet("RegistroDosis"));

            XSSFSheet asis = wb.getSheet("Asistencial");
            assertEquals("Código: PTH-FO-08", asis.getRow(0).getCell(8).getStringCellValue());
            assertEquals("Versión 04", asis.getRow(2).getCell(8).getStringCellValue());
            assertFalse(wb.getAllPictures().isEmpty(), "El workbook debe conservar los logos embebidos");
            assertEquals(2, wb.getAllPictures().size(), "Debe conservar los 2 logos (Asistencial y Administrativo)");
            assertTrue(asis.getSheetConditionalFormatting().getNumConditionalFormattings() >= 4);

            Row r7 = asis.getRow(6);
            assertNotNull(r7);
            assertEquals("LISBETH ANGARITA", r7.getCell(1).getStringCellValue());
            assertEquals(1093790741d, r7.getCell(2).getNumericCellValue());
            // Contrato SIEMPRE desde Clinova (Término fijo -> NOMINA, NO el CONTRATISTA del Excel)
            assertEquals("NOMINA", r7.getCell(21).getStringCellValue());
            // Verificar que no heredó verde neón ni formato Euro
            assertNotEquals(FillPatternType.SOLID_FOREGROUND, r7.getCell(9).getCellStyle().getFillPattern());
            assertFalse(r7.getCell(1).getCellStyle().getDataFormatString().contains("€"));
            // Fórmula de Influenza y valor cacheado
            Cell cInf = r7.getCell(23);
            assertTrue(cInf.getCellFormula().contains("_xlfn.MAXIFS"));
            assertEquals("Vigente", ((XSSFCell) cInf).getCTCell().getV());
            // Tétano Hombres = N/A cuando tipoTetano == MUJERES
            assertEquals("N/A", r7.getCell(29).getStringCellValue());

            XSSFSheet adm = wb.getSheet("Administrativo");
            Row r8 = adm.getRow(7);
            assertEquals("ANGELLKHA RIVEROS", r8.getCell(2).getStringCellValue());
            assertEquals("OPS", r8.getCell(19).getStringCellValue());
            assertEquals("AUXILIAR ADMINISTRATIVO", r8.getCell(4).getStringCellValue());

            XSSFSheet rd = wb.getSheet("RegistroDosis");
            assertEquals(2, rd.getLastRowNum()); // Fila 0 header + 2 dosis
        }

        // Probar importación dryRun sobre el mismo XLSX exportado: debe detectar discrepancia de contrato y NO guardar
        MockMultipartFile mockFile = new MockMultipartFile(
                "file", "PTH-FO-08.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                xlsxBytes
        );
        Map<String, Object> dryRes = service.importarDesdeExcel(mockFile, true);
        assertEquals(true, dryRes.get("dryRun"));
        assertEquals(2, dryRes.get("validosTotal"));
        assertEquals(2, dryRes.get("dosisValidasUnicas"));
        assertEquals(true, dryRes.get("integridadVerificada"));
        verify(complementoRepository, never()).saveAll(any());
        verify(dosisRepository, never()).saveAll(any());
    }
}
