#!/usr/bin/env python3
"""
Extrae imagenes base64 incrustadas en actas.contenido_html hacia /opt/clinova/uploads/actas_img/
para adelgazar la tabla actas (de ~4.67 GB a ~80 MB) sin perder ni una sola imagen.

Caracteristicas:
  - Sin dependencias externas (solo biblioteca estandar de Python 3).
  - Procesa 1 acta a la vez (consumo minimo de RAM).
  - Nombres por hash SHA-256 (deduplica automaticamente logos/imagenes repetidas).
  - Verifica que cada archivo exista en disco (>0 bytes) antes de actualizar MySQL.
  - Soporta --dry-run para simular antes de escribir cambios.

Uso en VPS:
  1) Simular primero:
     sudo python3 /opt/clinova/vps_desinflar_actas_base64.py --dry-run
  2) Ejecutar real + compactar tabla:
     sudo python3 /opt/clinova/vps_desinflar_actas_base64.py --optimize
"""

import argparse
import base64
import hashlib
import os
import re
import subprocess
import sys

MYSQL_CONTAINER = "clinova-mysql"
MYSQL_USER = "root"
MYSQL_PASS = "Clinova2026"
MYSQL_DB = "clinova_db"
UPLOADS_IMG_DIR = "/opt/clinova/uploads/actas_img"
PUBLIC_BASE_URL = "https://apiclinovavps.clinicalhouse.co/api/v1/uploads/actas_img"

IMG_REGEX = re.compile(
    r'src=(["\'])data:image/(png|jpeg|jpg|gif|webp);base64,([A-Za-z0-9+/=\r\n\s]+)\1',
    re.IGNORECASE,
)


def decode_tolerant(raw_bytes: bytes) -> str:
    try:
        return raw_bytes.decode("utf-8")
    except UnicodeDecodeError:
        return raw_bytes.decode("latin1")


def run_mysql(sql: str, raw: bool = False) -> str:
    cmd = [
        "docker", "exec", "-i", MYSQL_CONTAINER,
        "mysql", f"-u{MYSQL_USER}", f"-p{MYSQL_PASS}",
        "--default-character-set=utf8mb4",
        "--max_allowed_packet=512M",
        "-N",
    ]
    if raw:
        cmd.append("-r")
    cmd.append(MYSQL_DB)
    proc = subprocess.run(cmd, input=sql.encode("utf-8"), stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if proc.returncode != 0:
        err = decode_tolerant(proc.stderr)
        raise RuntimeError(f"MySQL error ({proc.returncode}): {err.strip()}")
    return decode_tolerant(proc.stdout)


def sql_escape(s: str) -> str:
    return (
        s.replace("\\", "\\\\")
        .replace("'", "\\'")
        .replace("\0", "")
    )


def main():
    parser = argparse.ArgumentParser(description="Extraer imagenes base64 de actas.contenido_html a disco.")
    parser.add_argument("--dry-run", action="store_true", help="Solo calcula ahorro sin escribir archivos ni modificar BD.")
    parser.add_argument("--optimize", action="store_true", help="Al finalizar convierte collation y ejecuta OPTIMIZE TABLE actas.")
    parser.add_argument("--limit", type=int, default=0, help="Procesar maximo N actas (0 = todas).")
    args = parser.parse_args()

    if not args.dry_run:
        os.makedirs(UPLOADS_IMG_DIR, exist_ok=True)

    # Asegurar max_allowed_packet amplio para leer actas gigantes con decenas de fotos base64
    try:
        run_mysql("SET GLOBAL max_allowed_packet = 536870912;")
    except Exception:
        pass

    print("Consultando actas con imagenes base64 incrustadas...")
    ids_out = run_mysql("SELECT id FROM actas WHERE contenido_html LIKE '%data:image/%' ORDER BY id ASC;")
    ids = [int(line.strip()) for line in ids_out.splitlines() if line.strip().isdigit()]

    if args.limit > 0:
        ids = ids[: args.limit]

    print(f"Total de actas con base64 detectadas: {len(ids)}")
    if not ids:
        print("Nada que migrar.")
        return

    total_imgs = 0
    unique_files = set()
    total_bytes_saved = 0
    updated_actas = 0
    errors = 0

    for idx, acta_id in enumerate(ids, 1):
        try:
            # Leer contenido_html en HEX (solo caracteres 0-9A-F, 100% inmune a escapes \n del CLI mysql; soporta hasta 256MB con 512M packet)
            hex_row = run_mysql(f"SELECT HEX(contenido_html) FROM actas WHERE id = {acta_id};").strip()
            if not hex_row:
                continue
            html = decode_tolerant(bytes.fromhex(hex_row))
            orig_len = len(html)

            acta_imgs = 0

            def replacer(match):
                nonlocal acta_imgs, total_imgs
                quote = match.group(1)
                raw_ext = match.group(2).lower()
                ext = "jpg" if raw_ext == "jpeg" else raw_ext
                b64_clean = re.sub(r"\s+", "", match.group(3))

                try:
                    data = base64.b64decode(b64_clean, validate=False)
                except Exception:
                    return match.group(0)

                if not data:
                    return match.group(0)

                digest = hashlib.sha256(data).hexdigest()[:24]
                filename = f"acta_{digest}.{ext}"
                target_path = os.path.join(UPLOADS_IMG_DIR, filename)

                if not args.dry_run:
                    if not os.path.exists(target_path) or os.path.getsize(target_path) == 0:
                        tmp_path = target_path + ".tmp"
                        with open(tmp_path, "wb") as fh:
                            fh.write(data)
                        os.replace(tmp_path, target_path)
                    if not os.path.exists(target_path) or os.path.getsize(target_path) == 0:
                        return match.group(0)

                unique_files.add(filename)
                acta_imgs += 1
                total_imgs += 1
                return f"src={quote}{PUBLIC_BASE_URL}/{filename}{quote}"

            new_html = IMG_REGEX.sub(replacer, html)

            if acta_imgs > 0 and new_html != html:
                saved = max(0, orig_len - len(new_html))
                total_bytes_saved += saved
                if not args.dry_run:
                    escaped = sql_escape(new_html)
                    run_mysql(f"SET NAMES utf8mb4; UPDATE actas SET contenido_html = '{escaped}' WHERE id = {acta_id};")
                updated_actas += 1

            if idx % 50 == 0 or idx == len(ids):
                print(
                    f"[{idx}/{len(ids)}] actas actualizadas={updated_actas}, "
                    f"imagenes={total_imgs} (unicas={len(unique_files)}), "
                    f"ahorro_html={total_bytes_saved / (1024*1024):.1f} MB"
                )
        except Exception as exc:
            errors += 1
            print(f"[ERROR] Acta id={acta_id}: {exc}", file=sys.stderr)

    print("=" * 72)
    print(f"MODO: {'DRY-RUN (simulacion)' if args.dry_run else 'EJECUCION REAL'}")
    print(f"Actas procesadas/actualizadas : {updated_actas}")
    print(f"Imagenes base64 extraidas     : {total_imgs} (archivos unicos en disco: {len(unique_files)})")
    print(f"Reduccion directa en HTML     : {total_bytes_saved / (1024*1024):.2f} MB")
    print(f"Errores                       : {errors}")

    if not args.dry_run and args.optimize and errors == 0:
        print("Unificando collation de tabla actas y ejecutando OPTIMIZE TABLE actas (puede tardar 30-90s)...")
        run_mysql("ALTER TABLE actas CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;")
        run_mysql("OPTIMIZE TABLE actas;")
        size_out = run_mysql(
            "SELECT TABLE_NAME, TABLE_ROWS, ROUND((DATA_LENGTH + INDEX_LENGTH)/1024/1024, 2) AS size_mb, TABLE_COLLATION "
            "FROM information_schema.TABLES WHERE TABLE_SCHEMA='clinova_db' AND TABLE_NAME='actas';"
        )
        print("Estado final tabla actas:")
        print(size_out.strip())


if __name__ == "__main__":
    main()
