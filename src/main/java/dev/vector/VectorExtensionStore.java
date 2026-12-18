package dev.vector;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Persistent metadata and directory layout for VECTOR extensions.
 *
 * This class deliberately does NOT load or execute extension code. A later
 * installation pipeline must validate generated code, obtain user approval,
 * and use the restricted VECTOR capability API before activating anything.
 */
public final class VectorExtensionStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
    private static final int EXTENSION_API_VERSION = VectorExtensionSdk.API_VERSION;

    private static Path root;
    private static Path extensionsDirectory;
    private static Path registryFile;
    private static JsonObject registry;

    private VectorExtensionStore() {}

    public static synchronized void initialize(Path gameDirectory) {
        root = gameDirectory.resolve("vector-data");
        extensionsDirectory = root.resolve("extensions");
        registryFile = root.resolve("registry").resolve("extensions.json");
        try {
            Files.createDirectories(extensionsDirectory);
            Files.createDirectories(root.resolve("registry"));
            Files.createDirectories(root.resolve("backups"));
            Files.createDirectories(root.resolve("logs"));
            if (Files.exists(registryFile)) {
                try {
                    registry = GSON.fromJson(Files.readString(registryFile, StandardCharsets.UTF_8), JsonObject.class);
                    if (registry == null || !registry.has("extensions") || !registry.get("extensions").isJsonObject()
                            || !registry.has("schemaVersion") || !registry.get("schemaVersion").isJsonPrimitive()
                            || !registry.getAsJsonPrimitive("schemaVersion").isNumber()
                            || !isSchemaVersionOne(registry)) {
                        throw new IOException("Повреждённый или несовместимый формат реестра расширений");
                    }
                } catch (Exception invalid) {
                    Path damaged = registryFile.resolveSibling("extensions.corrupt-" + System.currentTimeMillis() + ".json");
                    Files.move(registryFile, damaged, StandardCopyOption.REPLACE_EXISTING);
                    registry = new JsonObject();
                    registry.add("extensions", new JsonObject());
                    saveRegistry();
                    System.err.println("[VECTOR] Повреждённый реестр сохранён отдельно: " + damaged.getFileName());
                }
            } else {
                registry = new JsonObject();
                registry.addProperty("schemaVersion", 1);
                registry.add("extensions", new JsonObject());
                saveRegistry();
            }
            registry.addProperty("schemaVersion", 1);
            saveRegistry();
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось подготовить хранилище расширений: " + exception.getMessage());
            registry = null;
        }
    }

    /**
     * Creates a pending manifest and records its permissions. New extensions
     * and their permissions are disabled by default until explicit approval.
     */
    public static synchronized boolean registerPendingExtension(
            String id, String displayName, String version, Map<String, String> permissionDescriptions) {
        if (!validId(id) || displayName == null || displayName.isBlank()
                || version == null || version.isBlank() || permissionDescriptions == null
                || registry == null || isRegistered(id)) return false;

        for (Map.Entry<String, String> permission : permissionDescriptions.entrySet()) {
            if (!validId(permission.getKey())) return false;
        }

        Path directory = getExtensionDirectory(id);
        boolean permissionsRegistered = false;
        JsonObject previousRegistry = registry.deepCopy();
        try {
            // Generated IDs are unique. Refuse to overwrite any existing folder,
            // including an orphan left by an interrupted earlier installation.
            if (Files.exists(directory)) return false;
            Files.createDirectories(directory);
            Path manifestPath = directory.resolve("manifest.json");
            JsonObject manifest = new JsonObject();
            manifest.addProperty("schemaVersion", 1);
            manifest.addProperty("apiVersion", EXTENSION_API_VERSION);
            manifest.addProperty("id", id);
            manifest.addProperty("displayName", displayName.trim());
            manifest.addProperty("version", version.trim());
            manifest.addProperty("status", "pending_approval");
            manifest.addProperty("createdAt", System.currentTimeMillis());
            JsonArray permissions = new JsonArray();
            for (Map.Entry<String, String> permission : permissionDescriptions.entrySet()) {
                JsonObject item = new JsonObject();
                item.addProperty("id", permission.getKey());
                item.addProperty("description", permission.getValue() == null ? "" : permission.getValue().trim());
                permissions.add(item);
            }
            manifest.add("permissions", permissions);
            writeAtomic(manifestPath, GSON.toJson(manifest));

            if (!VectorPermissionStore.registerNewExtension(id, permissionDescriptions.keySet())) {
                throw new IOException("Не удалось сохранить разрешения расширения.");
            }
            permissionsRegistered = true;
            if (!VectorPermissionStore.setExtensionEnabled(id, false)) {
                throw new IOException("Не удалось отключить новое расширение по умолчанию.");
            }

            JsonObject entries = registry.getAsJsonObject("extensions");
            JsonObject entry = new JsonObject();
            entry.addProperty("version", version.trim());
            entry.addProperty("status", "pending_approval");
            entry.addProperty("manifest", "extensions/" + id + "/manifest.json");
            entry.addProperty("updatedAt", System.currentTimeMillis());
            entries.add(id, entry);
            if (!saveRegistry()) throw new IOException("Не удалось сохранить реестр расширений.");
            return true;
        } catch (Exception exception) {
            registry = previousRegistry;
            if (permissionsRegistered && !VectorPermissionStore.removeDisabledExtension(id)) {
                System.err.println("[VECTOR] Не удалось откатить разрешения расширения " + id + ".");
            }
            try {
                deleteDirectoryTree(directory);
            } catch (IOException cleanupError) {
                System.err.println("[VECTOR] Не удалось очистить незавершённое расширение " + id
                        + ": " + cleanupError.getMessage());
            }
            System.err.println("[VECTOR] Не удалось зарегистрировать расширение " + id + ": "
                    + (exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()));
            return false;
        }
    }


    /**
     * Updates an existing extension manifest without changing its approval state.
     * Previously granted capabilities are preserved; newly declared capabilities
     * are added disabled by VectorPermissionStore.registerExtension.
     */
    public static synchronized boolean updateExtension(
            String id, String displayName, String version, Map<String, String> permissionDescriptions) {
        if (!validId(id) || !isRegistered(id) || displayName == null || displayName.isBlank()
                || version == null || version.isBlank() || permissionDescriptions == null
                || "pending_approval".equals(getStatus(id))) return false;
        for (Map.Entry<String, String> permission : permissionDescriptions.entrySet()) {
            if (!validId(permission.getKey())) return false;
        }

        Path directory = getExtensionDirectory(id);
        Path manifestPath = directory.resolve("manifest.json");
        String previousManifest = null;
        JsonObject previousRegistry = registry.deepCopy();
        JsonObject previousPermissions = VectorPermissionStore.snapshotExtensionRecord(id);
        boolean manifestChanged = false;
        boolean permissionsChanged = false;
        try {
            if (!Files.isRegularFile(manifestPath)) return false;
            Path realDirectory = directory.toRealPath();
            Path realRoot = extensionsDirectory.toRealPath();
            if (!realDirectory.startsWith(realRoot)) return false;
            Path realManifest = manifestPath.toRealPath();
            if (!realManifest.startsWith(realRoot)) return false;
            previousManifest = Files.readString(realManifest, StandardCharsets.UTF_8);
            JsonObject installedManifest = GSON.fromJson(previousManifest, JsonObject.class);
            if (!isSupportedManifest(installedManifest, id)) {
                throw new IOException("Несовместимый или повреждённый manifest; обновление заблокировано.");
            }
            JsonObject registryEntry = registry.getAsJsonObject("extensions").getAsJsonObject(id);
            if (registryEntry == null || !registryEntry.has("version")
                    || !registryEntry.get("version").isJsonPrimitive()
                    || !registryEntry.get("version").getAsString().equals(installedManifest.get("version").getAsString())) {
                throw new IOException("Версия в реестре не совпадает с manifest; требуется восстановление.");
            }

            JsonObject manifest = new JsonObject();
            manifest.addProperty("schemaVersion", 1);
            manifest.addProperty("apiVersion", EXTENSION_API_VERSION);
            manifest.addProperty("id", id);
            manifest.addProperty("displayName", displayName.trim());
            manifest.addProperty("version", version.trim());
            manifest.addProperty("status", getStatus(id));
            manifest.addProperty("updatedAt", System.currentTimeMillis());
            JsonArray permissions = new JsonArray();
            for (Map.Entry<String, String> permission : permissionDescriptions.entrySet()) {
                JsonObject item = new JsonObject();
                item.addProperty("id", permission.getKey());
                item.addProperty("description", permission.getValue() == null ? "" : permission.getValue().trim());
                permissions.add(item);
            }
            manifest.add("permissions", permissions);
            if (installedManifest.has("files")) {
                manifest.add("files", installedManifest.get("files").deepCopy());
            }

            if (!VectorPermissionStore.updateExtensionPermissions(id, permissionDescriptions.keySet())) {
                return false;
            }
            permissionsChanged = true;

            writeAtomic(realManifest, GSON.toJson(manifest));
            manifestChanged = true;

            JsonObject entry = registry.getAsJsonObject("extensions").getAsJsonObject(id);
            entry.addProperty("version", version.trim());
            entry.addProperty("updatedAt", System.currentTimeMillis());
            if (!saveRegistry()) {
                throw new IOException("Не удалось сохранить реестр расширений.");
            }
            VectorAutomationRuntime.invalidate(id);
            
            return true;
        } catch (Exception exception) {
            registry = previousRegistry;
            String detail = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
            System.err.println("[VECTOR] Не удалось обновить расширение " + id + ": " + detail);
            boolean rollbackOk = true;
            if (manifestChanged && previousManifest != null) {
                try {
                    Path safeManifest = manifestPath.toRealPath();
                    if (!safeManifest.startsWith(extensionsDirectory.toRealPath())) {
                        throw new IOException("Путь манифеста вышел за пределы хранилища.");
                    }
                    writeAtomic(safeManifest, previousManifest);
                } catch (Exception rollbackError) {
                    rollbackOk = false;
                    System.err.println("[VECTOR] Не удалось восстановить manifest расширения " + id
                            + ": " + rollbackError.getMessage());
                }
            }
            if (permissionsChanged && !VectorPermissionStore.restoreExtensionRecord(id, previousPermissions)) {
                rollbackOk = false;
                System.err.println("[VECTOR] Не удалось восстановить разрешения расширения " + id);
            }
            if (!rollbackOk) {
                // A failed rollback must never leave the extension active with uncertain metadata.
                JsonObject entry = registry.getAsJsonObject("extensions").getAsJsonObject(id);
                if (entry != null) entry.addProperty("status", "failed");
                saveRegistry();
            }
            return false;
        }
    }

    /**
     * Records a SHA-256 digest for a supported declarative package file.
     * The file must remain inside this extension's own directory.
     */
    public static synchronized boolean recordPackageFileIntegrity(String id, String fileName) {
        if (!isRegistered(id) || !"automation.json".equals(fileName)) return false;
        Path directory = getExtensionDirectory(id);
        Path file = directory.resolve(fileName);
        Path manifestPath = directory.resolve("manifest.json");
        try {
            Path realDirectory = directory.toRealPath();
            Path realFile = file.toRealPath();
            if (!realFile.startsWith(realDirectory) || !realFile.equals(file.toAbsolutePath().normalize())
                    || !Files.isRegularFile(realFile) || Files.size(realFile) > 8192) return false;
            JsonObject manifest = GSON.fromJson(Files.readString(manifestPath, StandardCharsets.UTF_8), JsonObject.class);
            if (!isSupportedManifest(manifest, id)) return false;
            JsonObject files = manifest.has("files") && manifest.get("files").isJsonObject()
                    ? manifest.getAsJsonObject("files") : new JsonObject();
            files.addProperty(fileName, sha256(realFile));
            manifest.add("files", files);
            writeAtomic(manifestPath, GSON.toJson(manifest));
            return true;
        } catch (Exception exception) {
            VectorExtensionManager.log(id, "Не удалось записать контрольную сумму пакета: " + exception.getMessage());
            return false;
        }
    }

    public static synchronized boolean verifyPackageIntegrity(String id) {
        if (!isRegistered(id)) return false;
        try {
            Path directory = getExtensionDirectory(id);
            Path realRoot = extensionsDirectory.toRealPath();
            Path realDirectory = directory.toRealPath();
            if (!realDirectory.startsWith(realRoot) || !realDirectory.equals(directory.toAbsolutePath().normalize())) {
                return false;
            }
            Path manifestPath = realDirectory.resolve("manifest.json");
            JsonObject manifest = GSON.fromJson(Files.readString(manifestPath, StandardCharsets.UTF_8), JsonObject.class);
            return isSupportedManifest(manifest, id) && hasValidPackageIntegrity(id, manifest, realDirectory);
        } catch (Exception exception) {
            // Callers decide how to report failure; verification may run every client tick.
            return false;
        }
    }

    private static boolean hasValidPackageIntegrity(String id, JsonObject manifest, Path realDirectory) {
        try {
            if (!manifest.has("files")) return true; // Legacy metadata-only package.
            if (!manifest.get("files").isJsonObject()) return false;
            JsonObject digests = manifest.getAsJsonObject("files");
            if (!digests.has("automation.json") || digests.size() != 1
                    || !digests.get("automation.json").isJsonPrimitive()
                    || !digests.getAsJsonPrimitive("automation.json").isString()) return false;
            Path file = realDirectory.resolve("automation.json");
            return Files.isRegularFile(file) && file.toRealPath().equals(file)
                    && sha256(file).equals(digests.get("automation.json").getAsString());
        } catch (Exception exception) {
            return false;
        }
    }

    private static String sha256(Path file) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(file)) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    private static boolean isExactInteger(com.google.gson.JsonElement value, int expected) {
        try {
            return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                    && value.getAsJsonPrimitive().getAsBigDecimal().intValueExact() == expected;
        } catch (ArithmeticException | NumberFormatException exception) {
            return false;
        }
    }

    /**
     * Gson's getAsInt() truncates decimal JSON numbers (for example 1.5 becomes 1).
     * Schema versions are protocol identifiers and must be exact integral values.
     */
    private static boolean isSchemaVersionOne(JsonObject object) {
        try {
            return object != null && object.has("schemaVersion")
                    && object.get("schemaVersion").isJsonPrimitive()
                    && object.getAsJsonPrimitive("schemaVersion").isNumber()
                    && object.getAsJsonPrimitive("schemaVersion").getAsBigDecimal().intValueExact() == 1;
        } catch (ArithmeticException | NumberFormatException exception) {
            return false;
        }
    }

    /**
     * Only schema versions understood by this build may be modified in-place.
     * Unknown future schemas and malformed declarations fail closed.
     */
    private static boolean isSupportedManifest(JsonObject manifest, String expectedId) {
        if (manifest == null || (manifest.has("apiVersion")
                && !isExactInteger(manifest.get("apiVersion"), EXTENSION_API_VERSION))
                || !manifest.has("schemaVersion")
                || !manifest.get("schemaVersion").isJsonPrimitive()
                || !manifest.getAsJsonPrimitive("schemaVersion").isNumber()
                || !isSchemaVersionOne(manifest)
                || !manifest.has("id") || !manifest.get("id").isJsonPrimitive()
                || !manifest.getAsJsonPrimitive("id").isString()
                || !expectedId.equals(manifest.get("id").getAsString())
                || !manifest.has("permissions") || !manifest.get("permissions").isJsonArray()) {
            return false;
        }
        Set<String> seen = new java.util.HashSet<>();
        for (var element : manifest.getAsJsonArray("permissions")) {
            if (!element.isJsonObject()) return false;
            JsonObject permission = element.getAsJsonObject();
            if (!permission.has("id") || !permission.get("id").isJsonPrimitive()
                    || !permission.getAsJsonPrimitive("id").isString()
                    || !validId(permission.get("id").getAsString())
                    || !seen.add(permission.get("id").getAsString())) return false;
            if (permission.has("description")
                    && (!permission.get("description").isJsonPrimitive()
                    || !permission.getAsJsonPrimitive("description").isString())) return false;
        }
        return true;
    }

    private static void deleteDirectoryTree(Path directory) throws IOException {
        if (directory == null || !Files.exists(directory)) return;
        Path rootPath = extensionsDirectory.toRealPath();
        Path target = directory.toAbsolutePath().normalize();
        if (!target.startsWith(extensionsDirectory.toAbsolutePath().normalize())) {
            throw new IOException("Отказ очистки каталога за пределами extensions.");
        }
        Path realTarget = target.toRealPath();
        if (!realTarget.startsWith(rootPath)) throw new IOException("Недопустимый путь очистки расширения.");
        try (var paths = Files.walk(realTarget)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    /** Disables an extension and revokes its master capability without deleting its data. */
    public static synchronized boolean disableExtension(String id) {
        if (!isRegistered(id)) return false;
        JsonObject previousRegistry = registry.deepCopy();
        JsonObject previousPermissions = VectorPermissionStore.snapshotExtensionRecord(id);
        if (!VectorPermissionStore.setExtensionEnabled(id, false)) return false;
        if (!setStatus(id, "disabled")) {
            VectorPermissionStore.restoreExtensionRecord(id, previousPermissions);
            registry = previousRegistry;
            return false;
        }
        VectorAutomationRuntime.invalidate(id);
        VectorExtensionManager.log(id, "Отключено пользователем; индивидуальные разрешения сохранены.");
        return true;
    }

    /** Re-enables a previously installed extension; individual capabilities retain their choices. */
    public static synchronized boolean enableExtension(String id) {
        if (!isRegistered(id) || !"disabled".equals(getStatus(id))) return false;
        if (!VectorPermissionStore.setExtensionEnabled(id, true)) return false;
        if (!setStatus(id, "installed")) {
            VectorPermissionStore.setExtensionEnabled(id, false);
            return false;
        }
        VectorAutomationRuntime.invalidate(id);
        VectorExtensionManager.log(id, "Повторно включено пользователем; прежние разрешения сохранены.");
        return true;
    }

    /**
     * Uninstalls an extension by moving its complete directory into a persistent
     * backup first. The backup is intentionally retained for manual recovery.
     */
    public static synchronized boolean uninstallExtension(String id) {
        if (!isRegistered(id) || registry == null) return false;
        Path directory = getExtensionDirectory(id);
        Path backupRoot = root.resolve("backups").resolve("extensions");
        Path backup = backupRoot.resolve(id + "-" + System.currentTimeMillis()).normalize();
        if (!backup.startsWith(backupRoot.normalize())) return false;

        JsonObject previousRegistry = registry.deepCopy();
        JsonObject previousPermissions = VectorPermissionStore.snapshotExtensionRecord(id);
        boolean moved = false;
        try {
            if (!Files.isDirectory(directory)) return false;
            Path realRoot = extensionsDirectory.toRealPath();
            Path realDirectory = directory.toRealPath();
            if (!realDirectory.startsWith(realRoot) || realDirectory.equals(realRoot)) return false;
            if (!VectorPermissionStore.setExtensionEnabled(id, false)) return false;
            Files.createDirectories(backupRoot);
            try {
                Files.move(realDirectory, backup, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(realDirectory, backup);
            }
            moved = true;

            registry.getAsJsonObject("extensions").remove(id);
            if (!saveRegistry()) throw new IOException("Не удалось удалить запись из реестра.");
            if (!VectorPermissionStore.restoreExtensionRecord(id, null)) {
                throw new IOException("Не удалось удалить запись разрешений.");
            }
            VectorAutomationRuntime.invalidate(id);
            VectorExtensionManager.log(id, "Удалено пользователем; файлы перенесены в " + backup.getFileName());
            return true;
        } catch (Exception exception) {
            registry = previousRegistry;
            boolean rollbackComplete = true;
            if (moved) {
                try {
                    Files.createDirectories(directory.getParent());
                    Files.move(backup, directory, StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception rollbackError) {
                    rollbackComplete = false;
                    System.err.println("[VECTOR] Не удалось вернуть файлы расширения " + id
                            + " из резервной копии: " + rollbackError.getMessage());
                }
            }
            if (!VectorPermissionStore.restoreExtensionRecord(id, previousPermissions)) {
                rollbackComplete = false;
                System.err.println("[VECTOR] Не удалось восстановить разрешения расширения " + id);
            }
            if (!rollbackComplete) {
                // Fail closed: never let an extension run when its files or grants could not be restored.
                VectorPermissionStore.setExtensionEnabled(id, false);
                JsonObject failedEntry = registry.getAsJsonObject("extensions").getAsJsonObject(id);
                if (failedEntry != null) failedEntry.addProperty("status", "failed");
            }
            saveRegistry();
            String detail = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
            VectorExtensionManager.log(id, "ОШИБКА удаления: " + detail);
            System.err.println("[VECTOR] Не удалось удалить расширение " + id + ": " + detail);
            return false;
        }
    }

    /** Returns backup directory names with a readable, supported manifest. */
    public static synchronized java.util.List<String> getAvailableBackupNames() {
        if (root == null) return java.util.List.of();
        Path backupRoot = root.resolve("backups").resolve("extensions");
        if (!Files.isDirectory(backupRoot)) return java.util.List.of();
        java.util.List<String> result = new java.util.ArrayList<>();
        try {
            Path realBackupRoot = backupRoot.toRealPath();
            try (var entries = Files.list(realBackupRoot)) {
                for (Path entry : entries.toList()) {
                    try {
                        Path realEntry = entry.toRealPath();
                        if (!realEntry.startsWith(realBackupRoot)
                                || !realEntry.equals(entry.toAbsolutePath().normalize())
                                || !Files.isDirectory(realEntry)) continue;
                        Path manifestPath = realEntry.resolve("manifest.json").toRealPath();
                        if (!manifestPath.equals(realEntry.resolve("manifest.json"))) continue;
                        JsonObject manifest = GSON.fromJson(
                                Files.readString(manifestPath, StandardCharsets.UTF_8), JsonObject.class);
                        if (manifest == null || !manifest.has("id") || !manifest.get("id").isJsonPrimitive()
                                || !manifest.getAsJsonPrimitive("id").isString()) continue;
                        String id = manifest.get("id").getAsString();
                        if (validId(id) && isSupportedManifest(manifest, id)
                                && manifest.has("displayName") && manifest.get("displayName").isJsonPrimitive()
                                && manifest.has("version") && manifest.get("version").isJsonPrimitive()) {
                            result.add(entry.getFileName().toString());
                        }
                    } catch (Exception ignored) {
                        // Corrupt backups remain on disk for manual recovery but are not offered for restore.
                    }
                }
            }
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось просканировать резервные копии: " + exception.getMessage());
        }
        result.sort(java.util.Comparator.reverseOrder());
        return java.util.List.copyOf(result);
    }

    /**
     * Restores a previously uninstalled extension as a pending approval.
     * Its old grants are deliberately not restored: every capability starts OFF.
     * The backup directory is accepted by name only, never as an arbitrary path.
     */
    public static synchronized boolean restoreBackup(String backupName) {
        if (registry == null || backupName == null
                || !backupName.matches("[a-z0-9._-]{1,96}")) return false;
        Path backupRoot = root.resolve("backups").resolve("extensions").normalize();
        Path source = backupRoot.resolve(backupName).normalize();
        if (!source.startsWith(backupRoot)) return false;

        Path target = null;
        String id = null;
        boolean moved = false;
        boolean permissionsCreated = false;
        JsonObject previousRegistry = registry.deepCopy();
        try {
            if (!Files.isDirectory(source) || !Files.isRegularFile(source.resolve("manifest.json"))) return false;
            Path realBackupRoot = backupRoot.toRealPath();
            Path realSource = source.toRealPath();
            if (!realSource.startsWith(realBackupRoot) || realSource.equals(realBackupRoot)
                    || !realSource.equals(source.toAbsolutePath().normalize())) {
                throw new IOException("Резервная копия находится вне каталога backups/extensions или является ссылкой.");
            }
            Path realManifest = realSource.resolve("manifest.json").toRealPath();
            if (!realManifest.equals(realSource.resolve("manifest.json"))) {
                throw new IOException("Manifest резервной копии ссылается за пределы каталога.");
            }
            JsonObject manifest = GSON.fromJson(
                    Files.readString(realManifest, StandardCharsets.UTF_8), JsonObject.class);
            if (manifest == null || !manifest.has("id") || !manifest.get("id").isJsonPrimitive()
                    || !manifest.getAsJsonPrimitive("id").isString()) {
                throw new IOException("В резервной копии отсутствует корректный ID.");
            }
            id = manifest.get("id").getAsString();
            if (!validId(id) || !isSupportedManifest(manifest, id)
                    || !manifest.has("displayName") || !manifest.get("displayName").isJsonPrimitive()
                    || !manifest.getAsJsonPrimitive("displayName").isString()
                    || !manifest.has("version") || !manifest.get("version").isJsonPrimitive()
                    || !manifest.getAsJsonPrimitive("version").isString()
                    || manifest.get("displayName").getAsString().isBlank()
                    || manifest.get("version").getAsString().isBlank()) {
                throw new IOException("Manifest резервной копии несовместим или повреждён.");
            }
            if (isRegistered(id)) throw new IOException("Расширение с таким ID уже зарегистрировано.");
            target = getExtensionDirectory(id);
            if (Files.exists(target)) throw new IOException("Каталог расширения уже существует; файлы не перезаписаны.");

            Map<String, String> descriptions = new java.util.LinkedHashMap<>();
            for (var element : manifest.getAsJsonArray("permissions")) {
                JsonObject permission = element.getAsJsonObject();
                String permissionId = permission.get("id").getAsString();
                String description = "";
                if (permission.has("description")) {
                    if (!permission.get("description").isJsonPrimitive()
                            || !permission.getAsJsonPrimitive("description").isString()) {
                        throw new IOException("Некорректное описание разрешения " + permissionId);
                    }
                    description = permission.get("description").getAsString();
                }
                descriptions.put(permissionId, description);
            }

            try {
                Files.move(realSource, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(realSource, target);
            }
            moved = true;

            manifest.addProperty("status", "pending_approval");
            manifest.addProperty("restoredAt", System.currentTimeMillis());
            writeAtomic(target.resolve("manifest.json"), GSON.toJson(manifest));

            if (!VectorPermissionStore.registerNewExtension(id, descriptions.keySet())) {
                throw new IOException("Не удалось создать разрешения после восстановления.");
            }
            permissionsCreated = true;

            JsonObject entry = new JsonObject();
            entry.addProperty("version", manifest.get("version").getAsString());
            entry.addProperty("status", "pending_approval");
            entry.addProperty("manifest", "extensions/" + id + "/manifest.json");
            entry.addProperty("updatedAt", System.currentTimeMillis());
            registry.getAsJsonObject("extensions").add(id, entry);
            if (!saveRegistry()) throw new IOException("Не удалось сохранить реестр восстановленного расширения.");

            VectorAutomationRuntime.invalidate(id);
            VectorExtensionManager.log(id, "Восстановлено из резервной копии " + backupName
                    + "; требуется повторное одобрение, все разрешения выключены.");
            return true;
        } catch (Exception exception) {
            registry = previousRegistry;
            if (permissionsCreated && id != null
                    && !VectorPermissionStore.removeDisabledExtension(id)) {
                System.err.println("[VECTOR] Не удалось удалить разрешения после неудачного восстановления " + id);
            }
            if (moved && target != null) {
                try {
                    Files.move(target, source, StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception rollbackError) {
                    System.err.println("[VECTOR] Не удалось вернуть резервную копию " + backupName
                            + ": " + rollbackError.getMessage());
                }
            }
            String detail = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
            VectorExtensionManager.log(id == null ? "restore" : id, "ОШИБКА восстановления: " + detail);
            System.err.println("[VECTOR] Не удалось восстановить расширение: " + detail);
            return false;
        }
    }


    /** Status updates are metadata only; they do not execute or hot-load code. */
    public static synchronized boolean setStatus(String id, String status) {
        if (!validId(id) || status == null || registry == null || !Set.of(
                "pending_approval", "installed", "disabled", "failed", "restart_required"
        ).contains(status)) return false;
        JsonObject entries = registry.getAsJsonObject("extensions");
        if (!entries.has(id) || !entries.get(id).isJsonObject()) return false;
        JsonObject previous = registry.deepCopy();
        entries.getAsJsonObject(id).addProperty("status", status);
        entries.getAsJsonObject(id).addProperty("updatedAt", System.currentTimeMillis());
        if (!saveRegistry()) {
            registry = previous;
            return false;
        }
        return true;
    }

    /** Approves a pending extension. Its individual capabilities remain OFF until granted separately. */
    public static synchronized boolean approveExtension(String id) {
        return approveExtensionInternal(id, java.util.Set.of());
    }

    /**
     * Approves a pending module and grants exactly the permissions displayed in
     * its consent card. No permission outside the module manifest is accepted.
     */
    public static synchronized boolean approveExtensionWithConsent(String id) {
        Map<String, Boolean> declared = VectorPermissionStore.getExtensionPermissions(id);
        if (declared.isEmpty() && (!isRegistered(id)
                || !"pending_approval".equals(getStatus(id)))) return false;
        return approveExtensionInternal(id, new java.util.LinkedHashSet<>(declared.keySet()));
    }

    private static boolean approveExtensionInternal(String id, Set<String> consentedPermissions) {
        if (!isRegistered(id) || !"pending_approval".equals(getStatus(id))) return false;
        try {
            if (!validatePendingPackage(id)) {
                VectorExtensionManager.log(id, "Одобрение отклонено: проверка пакета не пройдена.");
                return false;
            }
        } catch (Exception exception) {
            VectorExtensionManager.log(id, "Одобрение отклонено: " + exception.getMessage());
            return false;
        }
        boolean foodModule = isApprovedFoodAutomation(id);
        boolean chatModule = isApprovedChatAutomation(id);
        java.util.Set<String> approvalGrants = new java.util.LinkedHashSet<>();
        if (foodModule) {
            approvalGrants.add("player_status_read");
            approvalGrants.add("inventory_consume");
        }
        if (chatModule) {
            // Explicit approval of this chat watcher is consent to local phrase
            // matching and its private HUD alert. No message is sent to a provider.
            approvalGrants.add("chat_read");
            approvalGrants.add("hud_notify");
        }
        Map<String, Boolean> declaredPermissions = VectorPermissionStore.getExtensionPermissions(id);
        if (!declaredPermissions.keySet().containsAll(consentedPermissions)) return false;
        approvalGrants.addAll(consentedPermissions);
        if (!declaredPermissions.keySet().containsAll(approvalGrants)) return false;
        if (!setApprovalGrants(id, approvalGrants, true)) {
            setApprovalGrants(id, approvalGrants, false);
            return false;
        }
        if (!VectorPermissionStore.setExtensionEnabled(id, true)) {
            setApprovalGrants(id, approvalGrants, false);
            return false;
        }
        if (!setStatus(id, "installed")) {
            VectorPermissionStore.setExtensionEnabled(id, false);
            setApprovalGrants(id, approvalGrants, false);
            return false;
        }
        // Clear any stale parsed state; the automation runtime loads this approved
        // package on the next END_CLIENT_TICK without requiring a Minecraft restart.
        VectorAutomationRuntime.invalidate(id);
        VectorExtensionManager.log(id, "Пакет проверен и одобрен пользователем; живая загрузка запланирована.");
        return true;
    }

    private static boolean setApprovalGrants(String id, Set<String> permissions, boolean enabled) {
        for (String permission : permissions) {
            if (!VectorPermissionStore.setExtensionPermissionEnabled(id, permission, enabled)) return false;
        }
        return true;
    }

    private static boolean isApprovedChatAutomation(String id) {
        try {
            VectorAutomationModuleStore.Rule rule = VectorAutomationModuleStore.loadRule(id);
            Map<String, Boolean> declared = VectorPermissionStore.getExtensionPermissions(id);
            return rule.isChatOnly()
                    && !rule.operations.isEmpty()
                    && rule.operations.stream().allMatch(operation -> "hud.notify".equals(operation.id()))
                    && declared.containsKey("chat_read")
                    && declared.containsKey("hud_notify");
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private static boolean isApprovedFoodAutomation(String id) {
        try {
            VectorAutomationModuleStore.Rule rule = VectorAutomationModuleStore.loadRule(id);
            // Do not auto-grant inventory consumption for a mixed "any" rule:
            // a health/world condition could otherwise start eating without low hunger.
            // Restrict the implicit grant to modules whose every trigger is hunger-based.
            boolean hungerOnlyTriggers = !rule.triggers.isEmpty()
                    && rule.triggers.stream().allMatch(trigger -> "hunger_below".equals(trigger.type()));
            boolean foodOperation = rule.operations.stream()
                    .anyMatch(operation -> "player.eat_food".equals(operation.id()));
            Map<String, Boolean> declared = VectorPermissionStore.getExtensionPermissions(id);
            return hungerOnlyTriggers && foodOperation
                    && declared.containsKey("player_status_read")
                    && declared.containsKey("inventory_consume");
        } catch (IOException | RuntimeException ignored) {
            // Non-food, legacy, or malformed modules keep the normal default-off flow.
            return false;
        }
    }

    /**
     * Checks that pending metadata, registry and permission declarations agree before approval.
     * This is package consistency validation, not a sandbox or proof that arbitrary code is safe.
     */
    private static boolean validatePendingPackage(String id) throws IOException {
        Path directory = getExtensionDirectory(id);
        if (!Files.isDirectory(directory)) return false;
        Path realRoot = extensionsDirectory.toRealPath();
        Path realDirectory = directory.toRealPath();
        if (!realDirectory.startsWith(realRoot)
                || !realDirectory.equals(directory.toAbsolutePath().normalize())) return false;

        Path manifestPath = realDirectory.resolve("manifest.json");
        if (!Files.isRegularFile(manifestPath)) return false;
        Path realManifest = manifestPath.toRealPath();
        if (!realManifest.equals(manifestPath)) return false;
        JsonObject manifest = GSON.fromJson(
                Files.readString(realManifest, StandardCharsets.UTF_8), JsonObject.class);
        if (!isSupportedManifest(manifest, id)
                || !manifest.has("displayName") || !manifest.get("displayName").isJsonPrimitive()
                || !manifest.getAsJsonPrimitive("displayName").isString()
                || manifest.get("displayName").getAsString().isBlank()
                || !manifest.has("version") || !manifest.get("version").isJsonPrimitive()
                || !manifest.getAsJsonPrimitive("version").isString()
                || manifest.get("version").getAsString().isBlank()
                || !manifest.has("status") || !manifest.get("status").isJsonPrimitive()
                || !manifest.getAsJsonPrimitive("status").isString()
                || !"pending_approval".equals(manifest.get("status").getAsString())
                || manifest.get("displayName").getAsString().length() > 48
                || manifest.get("version").getAsString().length() > 64) return false;

        JsonObject entries = registry.getAsJsonObject("extensions");
        JsonObject entry = entries.getAsJsonObject(id);
        if (entry == null || !entry.has("status") || !entry.get("status").isJsonPrimitive()
                || !entry.getAsJsonPrimitive("status").isString()
                || !"pending_approval".equals(entry.get("status").getAsString())
                || !entry.has("version") || !entry.get("version").isJsonPrimitive()
                || !entry.getAsJsonPrimitive("version").isString()
                || !entry.get("version").getAsString().equals(manifest.get("version").getAsString())
                || !entry.has("manifest") || !entry.get("manifest").isJsonPrimitive()
                || !entry.getAsJsonPrimitive("manifest").isString()
                || !("extensions/" + id + "/manifest.json").equals(entry.get("manifest").getAsString())) {
            return false;
        }

        JsonObject permissionRecord = VectorPermissionStore.snapshotExtensionRecord(id);
        if (permissionRecord == null || !permissionRecord.has("enabled")
                || !permissionRecord.get("enabled").isJsonPrimitive()
                || !permissionRecord.getAsJsonPrimitive("enabled").isBoolean()
                || !permissionRecord.has("permissions") || !permissionRecord.get("permissions").isJsonObject()) {
            return false;
        }
        JsonObject storedPermissions = permissionRecord.getAsJsonObject("permissions");
        Set<String> declaredPermissions = new java.util.HashSet<>();
        for (var element : manifest.getAsJsonArray("permissions")) {
            declaredPermissions.add(element.getAsJsonObject().get("id").getAsString());
        }
        if (!declaredPermissions.equals(storedPermissions.keySet())) return false;
        for (String permissionId : declaredPermissions) {
            if (!storedPermissions.get(permissionId).isJsonPrimitive()
                    || !storedPermissions.getAsJsonPrimitive(permissionId).isBoolean()
                    || storedPermissions.get(permissionId).getAsBoolean()) return false;
        }
        if (permissionRecord.get("enabled").getAsBoolean()) return false;

        // Until an isolated executable-module runtime exists, accept only the declarative package files.
        try (var files = Files.list(realDirectory)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (Files.isSymbolicLink(file)) return false;
                if ("manifest.json".equals(name) || "automation.json".equals(name)) {
                    if (!Files.isRegularFile(file)) return false;
                } else if ("data".equals(name)) {
                    if (!Files.isDirectory(file)) return false;
                    Path realData = file.toRealPath();
                    if (!realData.startsWith(realDirectory) || realData.equals(realDirectory)) return false;
                } else {
                    // In particular, do not approve loose Java classes, JARs, or scripts.
                    return false;
                }
            }
        }

        if (!hasValidPackageIntegrity(id, manifest, realDirectory)) return false;

        // If this package contains a declarative automation, validate its complete schema now.
        Path automation = realDirectory.resolve("automation.json");
        if (Files.exists(automation)) {
            Path realAutomation = automation.toRealPath();
            if (!realAutomation.equals(automation) || !Files.isRegularFile(realAutomation)) return false;
            VectorAutomationModuleStore.loadRule(id);
        }
        return true;
    }

    public static synchronized String getDisplayName(String id) {
        JsonObject manifest = readManifest(id);
        if (manifest == null || !manifest.has("displayName") || !manifest.get("displayName").isJsonPrimitive()) return id;
        return manifest.get("displayName").getAsString();
    }

    public static synchronized String getVersion(String id) {
        JsonObject manifest = readManifest(id);
        if (manifest == null || !manifest.has("version") || !manifest.get("version").isJsonPrimitive()) return "—";
        return manifest.get("version").getAsString();
    }

    public static synchronized Map<String, String> getPermissionDescriptions(String id) {
        JsonObject manifest = readManifest(id);
        if (manifest == null || !manifest.has("permissions") || !manifest.get("permissions").isJsonArray()) return Map.of();
        Map<String, String> result = new java.util.LinkedHashMap<>();
        for (var element : manifest.getAsJsonArray("permissions")) {
            if (!element.isJsonObject()) continue;
            JsonObject permission = element.getAsJsonObject();
            if (!permission.has("id") || !permission.get("id").isJsonPrimitive()) continue;
            String permissionId = permission.get("id").getAsString();
            String description = permission.has("description") && permission.get("description").isJsonPrimitive()
                    ? permission.get("description").getAsString() : "";
            result.put(permissionId, description);
        }
        return java.util.Collections.unmodifiableMap(result);
    }

    private static JsonObject readManifest(String id) {
        if (!isRegistered(id)) return null;
        Path manifest = getExtensionDirectory(id).resolve("manifest.json");
        try {
            if (!Files.isRegularFile(manifest)) return null;
            JsonObject parsed = GSON.fromJson(Files.readString(manifest, StandardCharsets.UTF_8), JsonObject.class);
            return parsed != null && id.equals(parsed.has("id") ? parsed.get("id").getAsString() : null) ? parsed : null;
        } catch (Exception exception) {
            System.err.println("[VECTOR] Не удалось прочитать manifest расширения " + id + ": " + exception.getMessage());
            return null;
        }
    }

    public static synchronized boolean isRegistered(String id) {
        if (!validId(id) || registry == null) return false;
        JsonObject entries = registry.getAsJsonObject("extensions");
        return entries.has(id) && entries.get(id).isJsonObject();
    }

    public static synchronized String getStatus(String id) {
        if (!isRegistered(id)) return "";
        JsonObject entry = registry.getAsJsonObject("extensions").getAsJsonObject(id);
        return entry.has("status") && entry.get("status").isJsonPrimitive()
                ? entry.get("status").getAsString() : "";
    }

    /** Creates and returns persistent data storage for one registered extension. */
    public static synchronized Path getExtensionDataDirectory(String id) {
        if (!isRegistered(id)) throw new IllegalArgumentException("Расширение не зарегистрировано: " + id);
        Path directory = getExtensionDirectory(id).resolve("data").normalize();
        if (!directory.startsWith(extensionsDirectory)) {
            throw new IllegalArgumentException("Недопустимый путь данных расширения");
        }
        try {
            Path realRoot = extensionsDirectory.toRealPath();
            Path extensionDirectory = getExtensionDirectory(id);
            Path realExtensionDirectory = extensionDirectory.toRealPath();
            if (!realExtensionDirectory.startsWith(realRoot)
                    || !realExtensionDirectory.equals(extensionDirectory.toAbsolutePath().normalize())) {
                throw new SecurityException("Каталог расширения подменён ссылкой или находится вне extensions.");
            }
            Files.createDirectories(directory);
            Path realDirectory = directory.toRealPath();
            if (!realDirectory.startsWith(realExtensionDirectory) || realDirectory.equals(realExtensionDirectory)) {
                throw new SecurityException("Каталог данных выходит за пределы собственного каталога расширения.");
            }
            return realDirectory;
        } catch (IOException exception) {
            throw new IllegalStateException("Не удалось подготовить каталог данных расширения: " + exception.getMessage(), exception);
        }
    }

    public static synchronized Path getRoot() { return root; }

    public static synchronized Path getExtensionsDirectory() { return extensionsDirectory; }

    public static synchronized Path getExtensionDirectory(String id) {
        if (!validId(id) || extensionsDirectory == null) throw new IllegalArgumentException("Недопустимый ID расширения");
        Path result = extensionsDirectory.resolve(id).normalize();
        if (!result.startsWith(extensionsDirectory)) throw new IllegalArgumentException("Недопустимый путь расширения");
        return result;
    }

    private static boolean validId(String id) {
        return id != null && ID_PATTERN.matcher(id).matches();
    }

    private static boolean saveRegistry() {
        if (registryFile == null || registry == null) return false;
        try {
            writeAtomic(registryFile, GSON.toJson(registry));
            return true;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сохранить реестр расширений: " + exception.getMessage());
            return false;
        }
    }

    private static void writeAtomic(Path destination, String content) throws IOException {
        Files.createDirectories(destination.getParent());
        Path temporary = destination.resolveSibling(destination.getFileName() + ".tmp");
        Files.writeString(temporary, content, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
