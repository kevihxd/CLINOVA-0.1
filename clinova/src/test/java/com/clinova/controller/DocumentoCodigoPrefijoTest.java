package com.clinova.controller;

import com.clinova.config.TipoDocumentoSeeder;
import com.clinova.entity.TipoDocumento;
import com.clinova.repository.DocumentoRepository;
import com.clinova.repository.TipoDocumentoRepository;
import com.clinova.service.DocumentoHistorialService;
import com.clinova.service.DocumentoPermissionEvaluator;
import com.clinova.service.FileLocatorService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentoCodigoPrefijoTest {

    @Mock
    private DocumentoRepository documentoRepository;
    @Mock
    private TipoDocumentoRepository tipoDocumentoRepository;
    @Mock
    private DocumentoHistorialService historialService;
    @Mock
    private FileLocatorService fileLocator;
    @Mock
    private DocumentoPermissionEvaluator permissionEvaluator;

    private static final Map<String, String> ESPERADOS_KAWAK = Map.ofEntries(
            Map.entry("FORMATO", "PGC-FO-01"),
            Map.entry("REGISTRO", "PGC-RE-01"),
            Map.entry("AFICHE", "PGC-AF-01"),
            Map.entry("ANEXO", "PGC-ANEXO-01"),
            Map.entry("CARACTERIZACION", "PGC-CAR-01"),
            Map.entry("CARACTERIZACIÓN", "PGC-CAR-01"),
            Map.entry("FOLLETO", "PGC-FLL-01"),
            Map.entry("GUIA", "PGC-GU-01"),
            Map.entry("GUÍA", "PGC-GU-01"),
            Map.entry("INDICADOR", "PGC-IND-01"),
            Map.entry("INSTRUCTIVO", "PGC-INS-01"),
            Map.entry("MANUAL", "PGC-MA-01"),
            Map.entry("PLAN", "PGC-PL-01"),
            Map.entry("POLITICA", "PGC-PO-01"),
            Map.entry("POLÍTICA", "PGC-PO-01"),
            Map.entry("PROCEDIMIENTO", "PGC-PR-01"),
            Map.entry("PROGRAMA", "PGC-PG-01"),
            Map.entry("PROTOCOLO", "PGC-PT-01"),
            Map.entry("REGLAMENTO", "PGC-RG-01"),
            Map.entry("TEST", "PGC-TS-01"),
            Map.entry("ESCALA", "PGC-ES-01"),
            Map.entry("TABLA MEDICA", "PGC-TA-01"),
            Map.entry("TABLA MÉDICA", "PGC-TA-01"),
            Map.entry("CARTILLA", "PGC-CART-01")
    );

    @Test
    void previewCodigo_sinDatosEnBD_retornaPrefijosOficialesKawak() {
        when(tipoDocumentoRepository.findAll()).thenReturn(List.of());
        when(documentoRepository.findCodigosByPrefix(anyString())).thenReturn(List.of());

        DocumentoController controller = new DocumentoController(
                documentoRepository, tipoDocumentoRepository, historialService, fileLocator, permissionEvaluator);

        for (Map.Entry<String, String> entry : ESPERADOS_KAWAK.entrySet()) {
            String codigo = controller.previewCodigo("GESTIÓN DE CALIDAD", entry.getKey()).getBody().get("codigo");
            assertEquals(entry.getValue(), codigo, "Prefijo incorrecto para tipo: " + entry.getKey());
        }
    }

    @Test
    void previewCodigo_conDatosEnBD_usaPrefijoDeBD() {
        TipoDocumento matriz = TipoDocumento.builder().id(99L).nombre("MATRIZ").prefijo("MTZ").orden(21).build();
        TipoDocumento plan = TipoDocumento.builder().id(20L).nombre("PLAN").prefijo("PL").orden(11).build();
        when(tipoDocumentoRepository.findAll()).thenReturn(List.of(matriz, plan));
        when(documentoRepository.findCodigosByPrefix(anyString())).thenReturn(List.of());

        DocumentoController controller = new DocumentoController(
                documentoRepository, tipoDocumentoRepository, historialService, fileLocator, permissionEvaluator);

        assertEquals("PGC-MTZ-01", controller.previewCodigo("GESTIÓN DE CALIDAD", "MATRIZ").getBody().get("codigo"));
        assertEquals("PGC-PL-01", controller.previewCodigo("GESTIÓN DE CALIDAD", "PLAN").getBody().get("codigo"));
    }

    @Test
    void seeder_actualizaPrefijosLegacy_respetaDocumentoYPersonalizaciones() {
        List<TipoDocumento> db = new ArrayList<>(List.of(
                TipoDocumento.builder().id(1L).nombre("FORMATO").prefijo("FMTO").orden(1).esFormato("Sí").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(8L).nombre("MANUAL").prefijo("MNL").orden(2).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(10L).nombre("POLÍTICA").prefijo("POL").orden(3).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(15L).nombre("CARACTERIZACIÓN").prefijo("CARACTERIZ").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(16L).nombre("INDICADOR").prefijo("INDICADOR").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(17L).nombre("PROCEDIMIENTO").prefijo("PROCEDIMIE").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(18L).nombre("PROGRAMA").prefijo("PROGRAMA").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(19L).nombre("REGLAMENTO").prefijo("REGLAMENTO").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(20L).nombre("PLAN").prefijo("PLAN").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(21L).nombre("GUÍA").prefijo("GUIA").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(22L).nombre("PROTOCOLO").prefijo("PROTOCOLO").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(23L).nombre("AFICHE").prefijo("AFICHE").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(24L).nombre("CARTILLA").prefijo("CARTILLA").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(25L).nombre("FOLLETO").prefijo("FOLLETO").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(26L).nombre("TEST").prefijo("TEST").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(27L).nombre("INSTRUCTIVO").prefijo("INSTRUCTIV").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(28L).nombre("Documento").prefijo("Documento").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(29L).nombre("ANEXO").prefijo("ANEXO").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(30L).nombre("REGISTRO").prefijo("REGISTRO").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(31L).nombre("ESCALA").prefijo("ESCALA").orden(99).esFormato("No").esCaracterizacion("No").build(),
                TipoDocumento.builder().id(32L).nombre("TABLA MEDICA").prefijo("TABLA MEDI").orden(99).esFormato("No").esCaracterizacion("No").build()
        ));

        when(tipoDocumentoRepository.findAll()).thenAnswer(inv -> new ArrayList<>(db));
        when(tipoDocumentoRepository.save(any(TipoDocumento.class))).thenAnswer(inv -> inv.getArgument(0));

        TipoDocumentoSeeder seeder = new TipoDocumentoSeeder(tipoDocumentoRepository);
        seeder.run();

        assertEquals("FO", find(db, "FORMATO").getPrefijo());
        assertEquals("RE", find(db, "REGISTRO").getPrefijo());
        assertEquals("AF", find(db, "AFICHE").getPrefijo());
        assertEquals("ANEXO", find(db, "ANEXO").getPrefijo());
        assertEquals(4, find(db, "ANEXO").getOrden());
        assertEquals("CAR", find(db, "CARACTERIZACIÓN").getPrefijo());
        assertEquals("FLL", find(db, "FOLLETO").getPrefijo());
        assertEquals("GU", find(db, "GUÍA").getPrefijo());
        assertEquals("IND", find(db, "INDICADOR").getPrefijo());
        assertEquals("INS", find(db, "INSTRUCTIVO").getPrefijo());
        assertEquals("MA", find(db, "MANUAL").getPrefijo());
        assertEquals("PL", find(db, "PLAN").getPrefijo());
        assertEquals("PO", find(db, "POLÍTICA").getPrefijo());
        assertEquals("PR", find(db, "PROCEDIMIENTO").getPrefijo());
        assertEquals("PG", find(db, "PROGRAMA").getPrefijo());
        assertEquals("PT", find(db, "PROTOCOLO").getPrefijo());
        assertEquals("RG", find(db, "REGLAMENTO").getPrefijo());
        assertEquals("TS", find(db, "TEST").getPrefijo());
        assertEquals("ES", find(db, "ESCALA").getPrefijo());
        assertEquals("TA", find(db, "TABLA MEDICA").getPrefijo());
        assertEquals("CART", find(db, "CARTILLA").getPrefijo());
        // Respeta fila Documento (ID 28)
        assertEquals("Documento", find(db, "Documento").getPrefijo());
        assertEquals(99, find(db, "Documento").getOrden());

        // Simula personalización manual por admin y segunda ejecución del seeder (idempotente)
        find(db, "PLAN").setPrefijo("PLX");
        seeder.run();
        assertEquals("PLX", find(db, "PLAN").getPrefijo());
        assertTrue(find(db, "FORMATO").getOrden() == 1);
        assertFalse(db.size() != 21);
    }

    private TipoDocumento find(List<TipoDocumento> list, String nombre) {
        return list.stream()
                .filter(td -> td.getNombre().equalsIgnoreCase(nombre))
                .findFirst()
                .orElseThrow();
    }
}
