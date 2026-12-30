"""
Genera SQL idempotente (th_listado_complemento y th_dosis_vacuna) y reporte de
calidad a partir del Excel oficial PTH-FO-08 Listado de Talento Humano.

NO modifica ninguna tabla existente de Clinova (hojas_vida, usuarios, personas, etc.).
Las filas sin documento, duplicadas o presentes en ambas hojas se EXCLUYEN de la
carga automática y se reportan en reporte_calidad_excel_th.md para revisión manual.
"""

from __future__ import annotations

import collections
import datetime
import os
import re
import sys
import warnings

import openpyxl

warnings.filterwarnings("ignore")

DEFAULT_EXCEL_SRC = r"C:\Users\HP\.gemini\antigravity\brain\599b8697-753a-4e94-aea3-bcb3a0537816\.user_uploaded\media_1798607132929_d921cd31.xlsx"
EXCEL_SRC = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_EXCEL_SRC
OUT_DIR = r"C:\Users\HP\Desktop\Clinova\clinova\scripts"
OUT_SQL = os.path.join(OUT_DIR, "vps_carga_th_pth_fo_08.sql")
OUT_REPORT = os.path.join(OUT_DIR, "reporte_calidad_excel_th.md")


def collapse_spaces(value: str | None) -> str:
    if value is None:
        return ""
    return re.sub(r"\s+", " ", str(value).replace("\t", " ").replace("\r", " ").replace("\n", " ")).strip()


def norm_doc(value) -> str:
    if value is None:
        return ""
    if isinstance(value, float):
        if value.is_integer():
            return str(int(value))
        return collapse_spaces(str(value))
    if isinstance(value, int):
        return str(value)
    s = collapse_spaces(str(value)).upper()
    s = re.sub(r"^(\d+)\.0+$", r"\1", s)
    # Normalizar separadores en documentos con tipo (e.g. "PPT  1043389" -> "PPT 1043389")
    s = re.sub(r"^([A-Z]+)\s*[-:]?\s*(\d+)$", r"\1 \2", s)
    return s


def norm_flag(value) -> str | None:
    s = collapse_spaces(value).upper()
    if not s or s == "-":
        return None
    if s == "SI" or s == "SÍ":
        return "SI"
    if s == "NO":
        return "NO"
    if s in ("N/A", "NA", "N.A", "N.A."):
        return "N/A"
    return s[:20]


def norm_obs(value) -> str | None:
    s = collapse_spaces(value)
    if not s or s == "-":
        return None
    low = s.lower()
    if low in ("soportes validados", "soportes validos", "sportes validados", "soportes válidos"):
        return "Soportes validados"
    return s


def norm_covid(value) -> str | None:
    s = collapse_spaces(value).upper()
    if not s or s == "-":
        return None
    s = re.sub(r"^(\d+)\s*DOSIS$", r"\1 DOSIS", s)
    return s[:60]


def norm_horario(value) -> str | None:
    s = collapse_spaces(value).upper()
    if not s or s == "-":
        return None
    s = re.sub(r"^(\d+)\s*HORAS$", r"\1 HORAS", s)
    s = re.sub(r"\bA\s+M\b", "AM", s)
    s = re.sub(r"\bP\.\s*M\.?\b", "PM", s)
    s = re.sub(r"\bP\s+M\b", "PM", s)
    s = re.sub(r"\s*-\s*", " - ", s)
    s = collapse_spaces(s)
    return s[:150]


def norm_upper_text(value, max_len: int) -> str | None:
    s = collapse_spaces(value).upper()
    if not s or s == "-":
        return None
    return s[:max_len]


def norm_url(value) -> str | None:
    s = collapse_spaces(value)
    if not s or s == "-":
        return None
    return s


def parse_date_value(val, min_year=1990, max_year=2100) -> tuple[datetime.date | None, str | None]:
    """Devuelve (fecha_iso, texto_fallback)."""
    if val is None:
        return None, None
    if isinstance(val, datetime.datetime):
        d = val.date()
        if min_year <= d.year <= max_year:
            return d, None
        return None, d.isoformat()
    if isinstance(val, datetime.date):
        if min_year <= val.year <= max_year:
            return val, None
        return None, val.isoformat()

    # Evitar interpretar números de cédula como fechas
    if isinstance(val, (int, float)):
        return None, collapse_spaces(str(int(val) if isinstance(val, float) and val.is_integer() else val))

    s = collapse_spaces(str(val))
    if not s or s == "-" or s.upper() in ("#VALUE!", "#REF!", "#N/A", "#NAME?"):
        return None, None if s in ("", "-") else s

    # YYYY-MM-DD
    m = re.match(r"^(\d{4})-(\d{1,2})-(\d{1,2})$", s)
    if m:
        try:
            d = datetime.date(int(m.group(1)), int(m.group(2)), int(m.group(3)))
            if min_year <= d.year <= max_year:
                return d, None
        except ValueError:
            return None, s

    # DD/MM/YYYY
    m = re.match(r"^(\d{1,2})/(\d{1,2})/(\d{4})$", s)
    if m:
        try:
            d = datetime.date(int(m.group(3)), int(m.group(2)), int(m.group(1)))
            if min_year <= d.year <= max_year:
                return d, None
        except ValueError:
            return None, s

    # DD/MMYYYY (ej: 25/112023)
    m = re.match(r"^(\d{2})/(\d{2})(\d{4})$", s)
    if m:
        try:
            d = datetime.date(int(m.group(3)), int(m.group(2)), int(m.group(1)))
            if min_year <= d.year <= max_year:
                return d, None
        except ValueError:
            return None, s

    return None, s[:100]


def sql_str(value) -> str:
    if value is None:
        return "NULL"
    if isinstance(value, datetime.date):
        return f"'{value.isoformat()}'"
    s = str(value)
    s = s.replace("\\", "\\\\").replace("'", "\\'").replace("\r", "").replace("\n", "\\n")
    return f"'{s}'"


def is_formula(val) -> bool:
    return isinstance(val, str) and val.strip().startswith("=")


def main() -> None:
    if not os.path.exists(EXCEL_SRC):
        print(f"ERROR: No se encontró el archivo Excel: {EXCEL_SRC}")
        print('Uso: python generar_sql_carga_th_pth_fo_08.py "C:\\ruta\\Listado_Talento_Humano_3100.xlsx"')
        sys.exit(1)
    os.makedirs(OUT_DIR, exist_ok=True)
    wb = openpyxl.load_workbook(EXCEL_SRC, data_only=False)

    # =========================================================================
    # 1. Leer filas de Asistencial y Administrativo
    # =========================================================================
    asis_rows = []
    ws_asis = wb["Asistencial"]
    for r in range(7, ws_asis.max_row + 1):
        nombre_raw = ws_asis.cell(r, 2).value
        doc_raw = ws_asis.cell(r, 3).value
        if (nombre_raw is None or not collapse_spaces(nombre_raw)) and (doc_raw is None or not norm_doc(doc_raw)):
            continue
        doc = norm_doc(doc_raw)
        nombre = collapse_spaces(nombre_raw).upper()

        ac_val = ws_asis.cell(r, 29).value
        ad_val = ws_asis.cell(r, 30).value
        ac_f = is_formula(ac_val)
        ad_f = is_formula(ad_val)
        if ac_f and ad_f:
            tipo_tetano = "AMBOS"
        elif ad_f and not ac_f:
            tipo_tetano = "HOMBRES"
        elif ac_f and not ad_f:
            tipo_tetano = "MUJERES"
        else:
            tipo_tetano = "NINGUNO"

        ex_date, ex_txt = parse_date_value(ws_asis.cell(r, 21).value, 1990, 2100)

        hv_cell = ws_asis.cell(r, 9)
        hv_url = None
        if hv_cell.hyperlink and hv_cell.hyperlink.target:
            hv_url = collapse_spaces(hv_cell.hyperlink.target)
        elif hv_cell.value:
            hv_url = norm_url(hv_cell.value)

        asis_rows.append({
            "fila": r,
            "hoja": "ASISTENCIAL",
            "nombre": nombre,
            "documento": doc,
            "perfil": norm_upper_text(ws_asis.cell(r, 4).value, 200),
            "ubicacion_servicio": norm_upper_text(ws_asis.cell(r, 5).value, 200),
            "modalidad": norm_upper_text(ws_asis.cell(r, 6).value, 100),
            "sede_excel": norm_upper_text(ws_asis.cell(r, 7).value, 150),
            "horario": norm_horario(ws_asis.cell(r, 8).value),
            "hoja_vida_url": hv_url,
            "titulo_profesional": norm_flag(ws_asis.cell(r, 10).value),
            "rethus": norm_flag(ws_asis.cell(r, 11).value),
            "cert_duelo": norm_flag(ws_asis.cell(r, 12).value),
            "cert_donante": norm_flag(ws_asis.cell(r, 13).value),
            "cert_dolor_paliativo": norm_flag(ws_asis.cell(r, 14).value),
            "cert_violencia_sexual": norm_flag(ws_asis.cell(r, 15).value),
            "cert_agentes_quimicos": norm_flag(ws_asis.cell(r, 16).value),
            "cert_bls": norm_flag(ws_asis.cell(r, 17).value),
            "cert_acls": norm_flag(ws_asis.cell(r, 18).value),
            "curso_seguridad_paciente": None,
            "curso_humanizacion": None,
            "curso_victimas_conflicto": None,
            "curso_primera_ayuda_psico": None,
            "curso_higiene_manos": None,
            "vac_influenza_adm": None,
            "vac_fiebre_amarilla_adm": None,
            "observaciones": norm_obs(ws_asis.cell(r, 19).value),
            "covid": norm_covid(ws_asis.cell(r, 20).value),
            "examen_ocupacional": ex_date,
            "examen_ocupacional_texto": ex_txt,
            "contrato_excel": norm_upper_text(ws_asis.cell(r, 22).value, 60),
            "induccion": norm_flag(ws_asis.cell(r, 23).value),
            "tipo_tetano": tipo_tetano,
        })

    adm_rows = []
    ws_adm = wb["Administrativo"]
    for r in range(8, ws_adm.max_row + 1):
        nombre_raw = ws_adm.cell(r, 3).value
        doc_raw = ws_adm.cell(r, 4).value
        if (nombre_raw is None or not collapse_spaces(nombre_raw)) and (doc_raw is None or not norm_doc(doc_raw)):
            continue
        doc = norm_doc(doc_raw)
        nombre = collapse_spaces(nombre_raw).upper()
        ex_date, ex_txt = parse_date_value(ws_adm.cell(r, 19).value, 1990, 2100)

        adm_rows.append({
            "fila": r,
            "hoja": "ADMINISTRATIVO",
            "nombre": nombre,
            "documento": doc,
            "perfil": norm_upper_text(ws_adm.cell(r, 5).value, 200),
            "ubicacion_servicio": norm_upper_text(ws_adm.cell(r, 6).value, 200),
            "modalidad": norm_upper_text(ws_adm.cell(r, 7).value, 100),
            "sede_excel": norm_upper_text(ws_adm.cell(r, 8).value, 150),
            "horario": norm_horario(ws_adm.cell(r, 9).value),
            "hoja_vida_url": None,
            "titulo_profesional": norm_flag(ws_adm.cell(r, 10).value),
            "rethus": None,
            "cert_duelo": None,
            "cert_donante": None,
            "cert_dolor_paliativo": None,
            "cert_violencia_sexual": None,
            "cert_agentes_quimicos": None,
            "cert_bls": None,
            "cert_acls": None,
            "curso_seguridad_paciente": norm_flag(ws_adm.cell(r, 11).value),
            "curso_humanizacion": norm_flag(ws_adm.cell(r, 12).value),
            "curso_victimas_conflicto": norm_flag(ws_adm.cell(r, 13).value),
            "curso_primera_ayuda_psico": norm_flag(ws_adm.cell(r, 14).value),
            "curso_higiene_manos": norm_flag(ws_adm.cell(r, 15).value),
            "vac_influenza_adm": norm_flag(ws_adm.cell(r, 16).value),
            "vac_fiebre_amarilla_adm": norm_flag(ws_adm.cell(r, 17).value),
            "observaciones": None,
            "covid": norm_covid(ws_adm.cell(r, 18).value),
            "examen_ocupacional": ex_date,
            "examen_ocupacional_texto": ex_txt,
            "contrato_excel": norm_upper_text(ws_adm.cell(r, 20).value, 60),
            "induccion": norm_flag(ws_adm.cell(r, 21).value),
            "tipo_tetano": None,
        })

    # =========================================================================
    # 2. Detectar vacíos, duplicados y cruces entre hojas (EXCLUIR ESTRICTAMENTE)
    # =========================================================================
    asis_docs = collections.Counter(row["documento"] for row in asis_rows if row["documento"])
    adm_docs = collections.Counter(row["documento"] for row in adm_rows if row["documento"])
    dups_asis = {d for d, c in asis_docs.items() if c > 1}
    dups_adm = {d for d, c in adm_docs.items() if c > 1}
    en_ambas = set(asis_docs.keys()) & set(adm_docs.keys())
    conflictivos = dups_asis | dups_adm | en_ambas

    sin_doc = []
    excluidos_conflicto = []
    complemento_limpio = []
    contratos_vacios = []
    examenes_texto = []

    for row in asis_rows + adm_rows:
        if not row["documento"]:
            sin_doc.append(row)
            continue
        if row["documento"] in conflictivos:
            motivos = []
            if row["documento"] in dups_asis:
                motivos.append("Duplicado en Asistencial")
            if row["documento"] in dups_adm:
                motivos.append("Duplicado en Administrativo")
            if row["documento"] in en_ambas:
                motivos.append("Presente en ambas hojas")
            excluidos_conflicto.append((row, ", ".join(motivos)))
            continue
        complemento_limpio.append(row)
        if not row["contrato_excel"]:
            contratos_vacios.append(row)
        if row["examen_ocupacional_texto"]:
            examenes_texto.append(row)

    docs_no_numericos = [r for r in complemento_limpio if not re.match(r"^\d+$", r["documento"])]

    # =========================================================================
    # 3. Leer y normalizar RegistroDosis
    # =========================================================================
    ws_rd = wb["RegistroDosis"]
    dosis_limpias = []
    dosis_seen = set()
    dosis_empty = 0
    dosis_dup = 0
    dosis_bad_doc = []
    dosis_bad_vac = []
    dosis_bad_date = []
    dosis_corregidas_regex = []

    for r in range(2, ws_rd.max_row + 1):
        doc_raw = ws_rd.cell(r, 1).value
        vac_raw = ws_rd.cell(r, 2).value
        det_raw = ws_rd.cell(r, 3).value
        dt_raw = ws_rd.cell(r, 4).value

        if doc_raw is None and vac_raw is None and det_raw is None and dt_raw is None:
            dosis_empty += 1
            continue

        doc = norm_doc(doc_raw)
        if not doc:
            dosis_bad_doc.append((r, doc_raw, vac_raw, det_raw, dt_raw))
            continue

        vac = collapse_spaces(vac_raw)
        if not vac:
            dosis_bad_vac.append((r, doc, vac_raw, det_raw, dt_raw))
            continue

        det = collapse_spaces(det_raw)
        dt, bad_txt = parse_date_value(dt_raw, 1950, 2035)
        if dt is None:
            dosis_bad_date.append((r, doc, vac, det, repr(dt_raw), bad_txt))
            continue

        if isinstance(dt_raw, str) and re.match(r"^\d{2}/\d{2}\d{4}$", collapse_spaces(dt_raw)):
            dosis_corregidas_regex.append((r, doc, vac, dt_raw, dt.isoformat()))

        key = (doc, vac, det, dt)
        if key in dosis_seen:
            dosis_dup += 1
            continue
        dosis_seen.add(key)
        dosis_limpias.append({
            "documento": doc[:40],
            "nombre_vacuna": vac[:80],
            "detalle_dosis": det[:80],
            "fecha_aplicacion": dt,
        })

    # =========================================================================
    # 4. Escribir SQL idempotente
    # =========================================================================
    cols_comp = [
        "documento", "hoja", "perfil", "ubicacion_servicio", "modalidad",
        "sede_excel", "horario", "hoja_vida_url",
        "titulo_profesional", "rethus", "cert_duelo", "cert_donante",
        "cert_dolor_paliativo", "cert_violencia_sexual", "cert_agentes_quimicos",
        "cert_bls", "cert_acls",
        "curso_seguridad_paciente", "curso_humanizacion", "curso_victimas_conflicto",
        "curso_primera_ayuda_psico", "curso_higiene_manos",
        "vac_influenza_adm", "vac_fiebre_amarilla_adm",
        "observaciones", "covid", "examen_ocupacional", "examen_ocupacional_texto",
        "induccion", "tipo_tetano", "contrato_excel", "fecha_carga",
    ]

    with open(OUT_SQL, "w", encoding="utf-8") as f:
        f.write("-- ============================================================================\n")
        f.write("-- Carga idempotente PTH-FO-08 (Tablas NUEVAS: th_listado_complemento y th_dosis_vacuna)\n")
        f.write(f"-- Generado: {datetime.datetime.now().strftime('%Y-%m-%d %H:%M:%S')}\n")
        f.write("-- REGLA DE ORO: CERO UPDATE/DELETE/INSERT sobre tablas existentes de Clinova.\n")
        f.write("-- ============================================================================\n\n")
        f.write("SET NAMES utf8mb4;\n\n")

        f.write("""CREATE TABLE IF NOT EXISTS th_listado_complemento (
    id BIGINT NOT NULL AUTO_INCREMENT,
    documento VARCHAR(40) NOT NULL,
    hoja VARCHAR(20) NOT NULL,
    perfil VARCHAR(200) NULL,
    ubicacion_servicio VARCHAR(200) NULL,
    modalidad VARCHAR(100) NULL,
    sede_excel VARCHAR(150) NULL,
    horario VARCHAR(150) NULL,
    hoja_vida_url TEXT NULL,
    titulo_profesional VARCHAR(20) NULL,
    rethus VARCHAR(20) NULL,
    cert_duelo VARCHAR(20) NULL,
    cert_donante VARCHAR(20) NULL,
    cert_dolor_paliativo VARCHAR(20) NULL,
    cert_violencia_sexual VARCHAR(20) NULL,
    cert_agentes_quimicos VARCHAR(20) NULL,
    cert_bls VARCHAR(20) NULL,
    cert_acls VARCHAR(20) NULL,
    curso_seguridad_paciente VARCHAR(20) NULL,
    curso_humanizacion VARCHAR(20) NULL,
    curso_victimas_conflicto VARCHAR(20) NULL,
    curso_primera_ayuda_psico VARCHAR(20) NULL,
    curso_higiene_manos VARCHAR(20) NULL,
    vac_influenza_adm VARCHAR(20) NULL,
    vac_fiebre_amarilla_adm VARCHAR(20) NULL,
    observaciones TEXT NULL,
    covid VARCHAR(60) NULL,
    examen_ocupacional DATE NULL,
    examen_ocupacional_texto VARCHAR(100) NULL,
    induccion VARCHAR(20) NULL,
    tipo_tetano VARCHAR(20) NULL,
    contrato_excel VARCHAR(60) NULL,
    fecha_carga DATETIME NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_th_listado_complemento_doc (documento)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS th_dosis_vacuna (
    id BIGINT NOT NULL AUTO_INCREMENT,
    documento VARCHAR(40) NOT NULL,
    nombre_vacuna VARCHAR(80) NOT NULL,
    detalle_dosis VARCHAR(80) NULL,
    fecha_aplicacion DATE NOT NULL,
    origen VARCHAR(30) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_th_dosis_unica (documento, nombre_vacuna, detalle_dosis, fecha_aplicacion),
    KEY idx_th_dosis_doc (documento)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ----------------------------------------------------------------------------
-- HUELLA DE INTEGRIDAD ANTES (hojas_vida NO debe cambiar)
-- ----------------------------------------------------------------------------
SELECT
    'HUELLA_ANTES' AS verificacion,
    COUNT(*) AS total_hojas_vida,
    BIT_XOR(CONV(SUBSTR(MD5(CONCAT_WS('|',
        id,
        COALESCE(cedula, ''),
        COALESCE(nombres, ''),
        COALESCE(apellidos, ''),
        COALESCE(tipo_contrato, ''),
        COALESCE(estado, '')
    )), 1, 16), 16, 10)) AS huella_md5_xor
FROM hojas_vida;

""")

        # Insertar th_listado_complemento en lotes de 100
        batch_size = 100
        for i in range(0, len(complemento_limpio), batch_size):
            batch = complemento_limpio[i : i + batch_size]
            f.write(f"INSERT IGNORE INTO th_listado_complemento ({', '.join(cols_comp)}) VALUES\n")
            lines = []
            for row in batch:
                vals = []
                for c in cols_comp:
                    if c == "fecha_carga":
                        vals.append("NOW()")
                    else:
                        vals.append(sql_str(row[c]))
                lines.append("(" + ", ".join(vals) + ")")
            f.write(",\n".join(lines) + ";\n\n")

        # Insertar th_dosis_vacuna en lotes de 500
        dosis_batch = 500
        for i in range(0, len(dosis_limpias), dosis_batch):
            batch = dosis_limpias[i : i + dosis_batch]
            f.write("INSERT IGNORE INTO th_dosis_vacuna (documento, nombre_vacuna, detalle_dosis, fecha_aplicacion, origen) VALUES\n")
            lines = []
            for d in batch:
                lines.append(
                    f"({sql_str(d['documento'])}, {sql_str(d['nombre_vacuna'])}, "
                    f"{sql_str(d['detalle_dosis'])}, {sql_str(d['fecha_aplicacion'])}, 'EXCEL_PTH_FO_08')"
                )
            f.write(",\n".join(lines) + ";\n\n")

        f.write("""-- ----------------------------------------------------------------------------
-- HUELLA DE INTEGRIDAD DESPUÉS (debe ser IDÉNTICA a HUELLA_ANTES)
-- ----------------------------------------------------------------------------
SELECT
    'HUELLA_DESPUES' AS verificacion,
    COUNT(*) AS total_hojas_vida,
    BIT_XOR(CONV(SUBSTR(MD5(CONCAT_WS('|',
        id,
        COALESCE(cedula, ''),
        COALESCE(nombres, ''),
        COALESCE(apellidos, ''),
        COALESCE(tipo_contrato, ''),
        COALESCE(estado, '')
    )), 1, 16), 16, 10)) AS huella_md5_xor
FROM hojas_vida;

-- ----------------------------------------------------------------------------
-- CONTEOS FINALES DE CARGA
-- ----------------------------------------------------------------------------
SELECT hoja, COUNT(*) AS total FROM th_listado_complemento GROUP BY hoja ORDER BY hoja;
SELECT COUNT(*) AS total_complemento FROM th_listado_complemento;
SELECT nombre_vacuna, COUNT(*) AS total FROM th_dosis_vacuna GROUP BY nombre_vacuna ORDER BY nombre_vacuna;
SELECT COUNT(*) AS total_dosis FROM th_dosis_vacuna;

-- ----------------------------------------------------------------------------
-- AUDITORÍA SOLO LECTURA: Discrepancias de tipo_contrato (NO se modifica nada)
-- ----------------------------------------------------------------------------
SELECT
    hv.cedula,
    CONCAT(hv.nombres, ' ', hv.apellidos) AS nombre_clinova,
    hv.estado AS estado_clinova,
    hv.tipo_contrato AS contrato_clinova,
    c.contrato_excel,
    c.hoja
FROM th_listado_complemento c
INNER JOIN hojas_vida hv ON UPPER(TRIM(hv.cedula)) = c.documento
WHERE c.contrato_excel IS NOT NULL
  AND UPPER(TRIM(COALESCE(hv.tipo_contrato, ''))) <> c.contrato_excel
ORDER BY c.hoja, nombre_clinova;
""")

    # =========================================================================
    # 5. Escribir Reporte de Calidad Markdown
    # =========================================================================
    asis_limpios = sum(1 for r in complemento_limpio if r["hoja"] == "ASISTENCIAL")
    adm_limpios = sum(1 for r in complemento_limpio if r["hoja"] == "ADMINISTRATIVO")

    with open(OUT_REPORT, "w", encoding="utf-8") as rpt:
        rpt.write("# Reporte de Calidad — Excel Oficial PTH-FO-08 v04\n\n")
        rpt.write(f"Generado: `{datetime.datetime.now().strftime('%Y-%m-%d %H:%M:%S')}`\n\n")
        rpt.write("## Resumen de procesamiento\n\n")
        rpt.write("| Métrica | Cantidad |\n| :--- | :-: |\n")
        rpt.write(f"| Filas leídas en `Asistencial` | {len(asis_rows)} |\n")
        rpt.write(f"| Filas leídas en `Administrativo` | {len(adm_rows)} |\n")
        rpt.write(f"| **Incluidas en `th_listado_complemento` (Asistencial)** | **{asis_limpios}** |\n")
        rpt.write(f"| **Incluidas en `th_listado_complemento` (Administrativo)** | **{adm_limpios}** |\n")
        rpt.write(f"| Excluidas por documento vacío | {len(sin_doc)} |\n")
        rpt.write(f"| Excluidas por duplicado / cruce entre hojas | {len(excluidos_conflicto)} |\n")
        rpt.write(f"| Documentos no numéricos conservados (PPT/CE) | {len(docs_no_numericos)} |\n")
        rpt.write(f"| Contratos en blanco (solo auditoría; Clinova manda) | {len(contratos_vacios)} |\n")
        rpt.write(f"| **Dosis válidas únicas en `th_dosis_vacuna`** | **{len(dosis_limpias)}** |\n")
        rpt.write(f"| Filas vacías omitidas en `RegistroDosis` | {dosis_empty} |\n")
        rpt.write(f"| Dosis duplicadas deduplicadas | {dosis_dup} |\n")
        rpt.write(f"| Fechas `dd/MMyyyy` reparadas automáticamente | {len(dosis_corregidas_regex)} |\n")
        rpt.write(f"| Dosis omitidas por fecha inválida | {len(dosis_bad_date)} |\n\n")

        rpt.write("## 1. Filas sin documento (excluidas de la carga automática)\n\n")
        rpt.write("| Hoja | Fila | Nombre | Perfil | Contrato Excel |\n| :--- | :-: | :--- | :--- | :--- |\n")
        for row in sin_doc:
            rpt.write(f"| {row['hoja']} | {row['fila']} | {row['nombre']} | {row['perfil'] or ''} | {row['contrato_excel'] or ''} |\n")
        rpt.write("\n")

        rpt.write("## 2. Cédulas duplicadas o en ambas hojas (NO se movieron ni insertaron)\n\n")
        rpt.write("| Hoja | Fila | Documento | Nombre | Perfil | Contrato Excel | Motivo |\n| :--- | :-: | :--- | :--- | :--- | :--- | :--- |\n")
        for row, motivo in sorted(excluidos_conflicto, key=lambda x: (x[0]["documento"], x[0]["hoja"], x[0]["fila"])):
            rpt.write(f"| {row['hoja']} | {row['fila']} | `{row['documento']}` | {row['nombre']} | {row['perfil'] or ''} | {row['contrato_excel'] or ''} | {motivo} |\n")
        rpt.write("\n")

        rpt.write("## 3. Documentos no numéricos (conservados con su tipo)\n\n")
        rpt.write("| Hoja | Fila | Documento | Nombre |\n| :--- | :-: | :--- | :--- |\n")
        for row in docs_no_numericos:
            rpt.write(f"| {row['hoja']} | {row['fila']} | `{row['documento']}` | {row['nombre']} |\n")
        rpt.write("\n")

        if examenes_texto:
            rpt.write("## 4. Exámenes ocupacionales con texto no fecha (guardados en `examen_ocupacional_texto`)\n\n")
            rpt.write("| Hoja | Fila | Documento | Nombre | Valor |\n| :--- | :-: | :--- | :--- | :--- |\n")
            for row in examenes_texto:
                rpt.write(f"| {row['hoja']} | {row['fila']} | `{row['documento']}` | {row['nombre']} | `{row['examen_ocupacional_texto']}` |\n")
            rpt.write("\n")

        if dosis_corregidas_regex:
            rpt.write("## 5. Fechas de dosis reparadas automáticamente (`dd/MMyyyy`)\n\n")
            rpt.write("| Fila | Documento | Vacuna | Valor original | Fecha reparada |\n| :-: | :--- | :--- | :--- | :--- |\n")
            for r, doc, vac, orig, fixed in dosis_corregidas_regex:
                rpt.write(f"| {r} | `{doc}` | {vac} | `{orig}` | `{fixed}` |\n")
            rpt.write("\n")

        rpt.write("## 6. Dosis omitidas por fecha inválida (revisión manual)\n\n")
        rpt.write("| Fila | Documento | Vacuna | Detalle | Valor original |\n| :-: | :--- | :--- | :--- | :--- |\n")
        for r, doc, vac, det, orig, _ in dosis_bad_date:
            rpt.write(f"| {r} | `{doc}` | {vac} | {det} | `{orig}` |\n")

    print("SQL generado:", OUT_SQL, os.path.getsize(OUT_SQL), "bytes")
    print("Reporte generado:", OUT_REPORT, os.path.getsize(OUT_REPORT), "bytes")
    print(f"Complemento: {len(complemento_limpio)} (ASIS={asis_limpios}, ADM={adm_limpios})")
    print(f"Excluidos sin doc: {len(sin_doc)}, excluidos conflicto: {len(excluidos_conflicto)}")
    print(f"Dosis limpias unicas: {len(dosis_limpias)}, dup: {dosis_dup}, bad_date: {len(dosis_bad_date)}, fixed_regex: {len(dosis_corregidas_regex)}")


if __name__ == "__main__":
    main()
