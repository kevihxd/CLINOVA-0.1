package com.clinova.service;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class FileLocatorService {

    private static final Set<String> IGNORED_DIRS = Set.of(
        "actas_img",
        ".reclutamiento_privado",
        "backups",
        ".git"
    );

    @Value("${uploads.root-path:uploads}")
    private String uploadsRootPath;

    private Path rootUploads;
    private final Map<String, Path> fileIndex = new ConcurrentHashMap<>();

    @PostConstruct
    public void initIndex() {
        // Deduplicar raíces canónicas para no escanear el mismo árbol de disco varias veces
        Set<Path> uniqueRoots = new LinkedHashSet<>();
        List<Path> candidateRoots = List.of(
            Paths.get(uploadsRootPath).toAbsolutePath().normalize(),
            Paths.get("/app/uploads").toAbsolutePath().normalize(),
            Paths.get("/opt/clinova/uploads").toAbsolutePath().normalize(),
            Paths.get("uploads").toAbsolutePath().normalize(),
            Paths.get("..", "uploads").toAbsolutePath().normalize(),
            Paths.get(System.getProperty("user.home"), "Desktop", "Clinova", "uploads")
        );
        for (Path p : candidateRoots) {
            if (Files.exists(p) && Files.isDirectory(p)) {
                try {
                    uniqueRoots.add(p.toRealPath());
                } catch (IOException e) {
                    uniqueRoots.add(p);
                }
            }
        }

        for (Path root : uniqueRoots) {
            log.info("Indexando archivos desde directorio raíz: {}", root);
            if (rootUploads == null) rootUploads = root;
            try {
                Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        Path dirName = dir.getFileName();
                        if (dirName != null && IGNORED_DIRS.contains(dirName.toString().toLowerCase())) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!Files.isDirectory(file)) {
                            String fileName = file.getFileName().toString().toLowerCase();
                            fileIndex.putIfAbsent(fileName, file);

                            try {
                                Path relativeToUploads = root.relativize(file);
                                String relativePath = relativeToUploads.toString().replace("\\", "/").toLowerCase();
                                fileIndex.putIfAbsent(relativePath, file);

                                if (relativePath.startsWith("data/")) {
                                    fileIndex.putIfAbsent(relativePath.substring(5), file);
                                }
                                if (relativePath.startsWith("uploads/")) {
                                    fileIndex.putIfAbsent(relativePath.substring(8), file);
                                }
                                if (relativePath.startsWith("uploads/data/")) {
                                    fileIndex.putIfAbsent(relativePath.substring(13), file);
                                }
                            } catch (Exception ignored) {}
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                log.error("Error indexando directorio {}: {}", root, e.getMessage());
            }
        }
        log.info("Escaneo masivo de documentos completado. Total archivos indexados en memoria: {}", fileIndex.size());
    }

    /**
     * Busca un archivo por nombre exacto o ruta relativa.
     * Busca en todo el índice sin importar en qué subcarpeta esté.
     */
    public Path buscarArchivo(String nombreUbicacion) {
        if (nombreUbicacion == null || nombreUbicacion.isBlank()) return null;

        String key = nombreUbicacion.toLowerCase().replace("\\", "/").trim();
        if (key.startsWith("/")) key = key.substring(1);
        String strippedKey = key.startsWith("data/") ? key.substring(5) : key;

        // 1. Búsqueda exacta (nombre o ruta relativa)
        if (fileIndex.containsKey(key)) {
            return fileIndex.get(key);
        }
        if (fileIndex.containsKey(strippedKey)) {
            return fileIndex.get(strippedKey);
        }
        if (fileIndex.containsKey("data/" + strippedKey)) {
            return fileIndex.get("data/" + strippedKey);
        }

        // 2. Extraer sólo el nombre del archivo
        int lastSlash = key.lastIndexOf("/");
        String justName = (lastSlash >= 0) ? key.substring(lastSlash + 1) : key;
        if (fileIndex.containsKey(justName)) {
            return fileIndex.get(justName);
        }

        // 3. Probar variaciones de extensiones (.pdf <-> .docx <-> .xlsx)
        int dot = justName.lastIndexOf('.');
        String nameWithoutExt = (dot > 0) ? justName.substring(0, dot) : justName;
        for (String ext : List.of(".pdf", ".docx", ".xlsx", ".xls", ".doc")) {
            String candName = (nameWithoutExt + ext).toLowerCase();
            if (fileIndex.containsKey(candName)) {
                return fileIndex.get(candName);
            }
        }

        // Todas las búsquedas son estrictamente O(1) en HashMap (evita escaneos lineales O(N) que bloquean CPU)
        log.debug("Archivo no encontrado en índice: '{}'", nombreUbicacion);
        return null;
    }

    /**
     * Registra un archivo recién subido para que esté disponible sin reiniciar.
     */
    public void registrarNuevoArchivo(Path archivoFisico) {
        if (archivoFisico == null || !Files.exists(archivoFisico)) return;
        String fileName = archivoFisico.getFileName().toString().toLowerCase();
        fileIndex.put(fileName, archivoFisico);
        log.info("Nuevo archivo registrado en índice: {}", archivoFisico);
    }

    public int getIndexSize() {
        return fileIndex.size();
    }

    public String getRootUploads() {
        return rootUploads != null ? rootUploads.toString() : "null";
    }

    public List<String> findMatchingKeys(String query) {
        if (query == null || query.isBlank()) return List.of();
        String q = query.toLowerCase().trim();
        List<String> results = new ArrayList<>();
        for (Map.Entry<String, Path> entry : fileIndex.entrySet()) {
            if (entry.getKey().contains(q) || entry.getValue().toString().toLowerCase().contains(q)) {
                results.add(entry.getKey() + " -> " + entry.getValue().toString());
                if (results.size() >= 50) break;
            }
        }
        return results;
    }
}
