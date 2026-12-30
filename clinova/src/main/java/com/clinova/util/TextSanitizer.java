package com.clinova.util;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utilidad centralizada para reparar mojibake (UTF-8 leído como Latin-1/Windows-1252)
 * y normalizar textos/documentos antes de comparar, eliminar diacríticos o exportar.
 */
public final class TextSanitizer {

    private static final Pattern MOJIBAKE_INDICATOR = Pattern.compile("[ÃÂâ]");
    private static final Pattern NUMERIC_DOT_ZERO = Pattern.compile("^(\\d+)\\.0+$");
    private static final Pattern DOC_PREFIX_NUM = Pattern.compile("^([A-Z]+)\\s*[-:]?\\s*(\\d+)$");

    private TextSanitizer() {
    }

    public static String cleanMojibake(String input) {
        if (input == null) {
            return "";
        }
        String s = input;
        if (s.isBlank()) {
            return s.trim();
        }

        // 1. Correcciones directas para casos truncados o alterados por .toUpperCase()
        s = s
                .replace("ENFERMERÃ\u00adA", "ENFERMERÍA")
                .replace("ENFERMERÃ\u008dA", "ENFERMERÍA")
                .replace("ENFERMERÃA", "ENFERMERÍA")
                .replace("ENFERMERÃ\u00ada", "ENFERMERÍA")
                .replace("enfermerÃ\u00ada", "enfermería")
                .replace("enfermerÃa", "enfermería")
                .replace("ODONTOLOGÃ\u00adA", "ODONTOLOGÍA")
                .replace("ODONTOLOGÃA", "ODONTOLOGÍA")
                .replace("PSICOLOGÃ\u00adA", "PSICOLOGÍA")
                .replace("PSICOLOGÃA", "PSICOLOGÍA")
                .replace("FONOAUDIOLOGÃ\u00adA", "FONOAUDIOLOGÍA")
                .replace("FONOAUDIOLOGÃA", "FONOAUDIOLOGÍA")
                .replace("AUDITORÃ\u00adA", "AUDITORÍA")
                .replace("AUDITORÃA", "AUDITORÍA")
                .replace("TECNOLOGÃ\u00adA", "TECNOLOGÍA")
                .replace("TECNOLOGÃA", "TECNOLOGÍA")
                .replace("EPIDEMIOLOGÃ\u00adA", "EPIDEMIOLOGÍA")
                .replace("EPIDEMIOLOGÃA", "EPIDEMIOLOGÍA")
                .replace("BACTERIOLOGÃ\u00adA", "BACTERIOLOGÍA")
                .replace("BACTERIOLOGÃA", "BACTERIOLOGÍA")
                .replace("RADIOLOGÃ\u00adA", "RADIOLOGÍA")
                .replace("RADIOLOGÃA", "RADIOLOGÍA")
                .replace("POLÃ\u00adTICA", "POLÍTICA")
                .replace("POLÃTICA", "POLÍTICA")
                .replace("CLÃ\u00adNIC", "CLÍNIC")
                .replace("CLÃNIC", "CLÍNIC")
                .replace("MÃ\u0089DIC", "MÉDIC")
                .replace("TÃ\u0089CNIC", "TÉCNIC")
                .replace("FÃ\u008dSIC", "FÍSIC")
                .replace("GESTIÃ\u0093N", "GESTIÓN")
                .replace("ATENCIÃ\u0093N", "ATENCIÓN")
                .replace("DIRECCIÃ\u0093N", "DIRECCIÓN")
                .replace("INFORMACIÃ\u0093N", "INFORMACIÓN")
                .replace("REVISIÃ\u0093N", "REVISIÓN")
                .replace("EDUCACIÃ\u0093N", "EDUCACIÓN")
                .replace("FACTURACIÃ\u0093N", "FACTURACIÓN")
                .replace("VACUNACIÃ\u0093N", "VACUNACIÓN")
                .replace("ADMINISTRACIÃ\u0093N", "ADMINISTRACIÓN")
                .replace("NUTRICIÃ\u0093N", "NUTRICIÓN")
                .replace("PREVENCIÃ\u0093N", "PREVENCIÓN")
                .replace("VALORACIÃ\u0093N", "VALORACIÓN")
                .replace("EVALUACIÃ\u0093N", "EVALUACIÓN")
                .replace("COMUNICACIÃ\u0093N", "COMUNICACIÓN")
                .replace("ASIGNACIÃ\u0093N", "ASIGNACIÓN")
                .replace("INVESTIGACIÃ\u0093N", "INVESTIGACIÓN")
                .replace("CAPACITACIÃ\u0093N", "CAPACITACIÓN")
                .replace("REHABILITACIÃ\u0093N", "REHABILITACIÓN")
                .replace("COORDINACIÃ\u0093N", "COORDINACIÓN")
                .replace("ESPECIALIZACIÃ\u0093N", "ESPECIALIZACIÓN");

        // 2. Reemplazos explícitos multi-paso (triple -> doble -> simple)
        for (int pass = 0; pass < 3; pass++) {
            if (!MOJIBAKE_INDICATOR.matcher(s).find()) {
                break;
            }
            s = s
                    .replace("ÃƒÂ¡", "á").replace("ÃƒÂ©", "é").replace("ÃƒÂ\u00ad", "í")
                    .replace("ÃƒÂ³", "ó").replace("ÃƒÂº", "ú").replace("ÃƒÂ±", "ñ")
                    .replace("ÃƒÂ\u0081", "Á").replace("ÃƒÂ‰", "É").replace("ÃƒÂ\u008d", "Í")
                    .replace("ÃƒÂ“", "Ó").replace("ÃƒÂš", "Ú").replace("ÃƒÂ‘", "Ñ")
                    .replace("Ã¡", "á").replace("Ã©", "é").replace("Ã\u00ad", "í")
                    .replace("Ã³", "ó").replace("Ãº", "ú").replace("Ã±", "ñ")
                    .replace("Ã\u0081", "Á").replace("Ã\u0089", "É").replace("Ã\u008d", "Í")
                    .replace("Ã\u0093", "Ó").replace("Ã\u009a", "Ú").replace("Ã\u0091", "Ñ")
                    .replace("Ã‰", "É").replace("Ã“", "Ó").replace("Ãš", "Ú").replace("Ã‘", "Ñ")
                    .replace("Ã¼", "ü").replace("Ãœ", "Ü")
                    .replace("â€“", "–").replace("â€”", "—")
                    .replace("â€œ", "\"").replace("â€\u009d", "\"").replace("â€™", "'")
                    .replace("Â°", "°").replace("Âº", "º").replace("Âª", "ª")
                    .replace("Â·", "·").replace("Â", "");
        }

        // 3. Fallback seguro ISO-8859-1 -> UTF-8 solo si persisten bytes mojibake
        if (s.indexOf('Ã') >= 0) {
            try {
                byte[] latin1 = s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
                String decoded = new String(latin1, java.nio.charset.StandardCharsets.UTF_8);
                if (!decoded.contains("\uFFFD")) {
                    s = decoded;
                }
            } catch (Exception ignored) {
                // Mantener texto actual si no es recodificable
            }
        }

        return s.trim();
    }

    public static String normalizarDocumento(String raw) {
        if (raw == null) {
            return "";
        }
        String s = cleanMojibake(raw).replaceAll("\\s+", " ").trim().toUpperCase();
        Matcher dotZero = NUMERIC_DOT_ZERO.matcher(s);
        if (dotZero.matches()) {
            return dotZero.group(1);
        }
        Matcher prefixNum = DOC_PREFIX_NUM.matcher(s);
        if (prefixNum.matches()) {
            return prefixNum.group(1) + " " + prefixNum.group(2);
        }
        return s;
    }

    /**
     * Aplica cleanMojibake PRIMERO y luego remueve diacríticos (NFD) en MAYÚSCULAS.
     */
    public static String sinTildesMayus(String input) {
        String limpio = cleanMojibake(input);
        if (limpio.isEmpty()) {
            return "";
        }
        String nfd = Normalizer.normalize(limpio, Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{M}+", "").replaceAll("\\s+", " ").trim().toUpperCase();
    }

    public static String colapsarEspacios(String input) {
        String limpio = cleanMojibake(input);
        return limpio.replaceAll("\\s+", " ").trim();
    }
}
