package dev.vector;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Canonical permission storage.
 *
 * Permissions live under .minecraft/vector-data rather than in the mod JAR
 * or in a provider/model-specific configuration. Switching AI providers
 * therefore cannot reset or fork permission state.
 */
public final class VectorPermissionStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int SCHEMA_VERSION = 1;
    private static final int MAX_PERMISSION_PROFILES = 24;
    private static final int MAX_PROFILE_NAME_LENGTH = 36;
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
    private static final Set<String> BUILT_INS = Set.of(
            "inventory", "drop", "settings", "menu_commands", "chat_send"
    );

    private static Path file;
    private static JsonObject data;

    public record PermissionProfile(String id, String name, List<String> permissionIds) {
        public PermissionProfile {
            permissionIds = List.copyOf(permissionIds);
        }
    }

    private VectorPermissionStore() {}

    public static synchronized void initialize(Path gameDirectory) {
        Path directory = gameDirectory.resolve("vector-data").resolve("permissions");
        file = directory.resolve("permissions.json");
        try {
            Files.createDirectories(directory);
            if (Files.exists(file)) {
                try {
                    JsonObject parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonObject.class);
                    if (parsed == null || !parsed.has("builtin") || !parsed.get("builtin").isJsonObject()
                            || !parsed.has("extensions") || !parsed.get("extensions").isJsonObject()
                            || (parsed.has("schemaVersion") && !isSupportedSchemaVersion(parsed))) {
                        throw new IOException("Некорректная структура permissions.json");
                    }
                    data = parsed;
                } catch (Exception invalid) {
                    Path damaged = file.resolveSibling("permissions.corrupt-" + System.currentTimeMillis() + ".json");
                    Files.move(file, damaged, StandardCopyOption.REPLACE_EXISTING);
                    System.err.println("[VECTOR] Файл разрешений повреждён; сохранена копия: " + damaged.getFileName());
                    // Fail closed after corruption: never restore previously granted
                    // capabilities from the legacy config when the canonical file is damaged.
                    data = createDeniedInitialData();
                }
            } else {
                // One-time migration from config.json. Afterwards this file is canonical.
                data = createInitialDataFromLegacyConfig();
            }

            data.addProperty("schemaVersion", SCHEMA_VERSION);
            JsonObject builtins = data.getAsJsonObject("builtin");
            putIfMissing(builtins, "inventory", VectorConfig.permissionInventory);
            putIfMissing(builtins, "drop", VectorConfig.permissionDrop);
            putIfMissing(builtins, "settings", VectorConfig.permissionSettings);
            putIfMissing(builtins, "menu_commands", VectorConfig.permissionMenuCommands);
            putIfMissing(builtins, "chat_send", VectorConfig.permissionChatSend);
            if (!data.has("extensions") || !data.get("extensions").isJsonObject()) {
                data.add("extensions", new JsonObject());
            }
            // Custom permission profiles are optional and backward-compatible with schema v1.
            if (!data.has("profiles") || !data.get("profiles").isJsonObject()) {
                data.add("profiles", new JsonObject());
            }
            syncLegacyFields();
            saveInternal();
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось инициализировать постоянные разрешения: " + exception.getMessage());
            data = null;
        }
    }

    /** Reads one built-in permission. Unknown permission IDs are denied. */
    public static synchronized boolean isBuiltInEnabled(String permissionId) {
        if (!BUILT_INS.contains(permissionId) || data == null) return false;
        JsonObject values = data.getAsJsonObject("builtin");
        return values.has(permissionId) && values.get(permissionId).isJsonPrimitive()
                && isBooleanTrue(values.get(permissionId));
    }

    /** Changes a built-in permission and persists it immediately. */
    public static synchronized boolean setBuiltInEnabled(String permissionId, boolean enabled) {
        if (!BUILT_INS.contains(permissionId) || data == null) return false;
        JsonObject previous = data.deepCopy();
        data.getAsJsonObject("builtin").addProperty(permissionId, enabled);
        if (!saveInternal()) {
            data = previous;
            syncLegacyFields();
            return false;
        }
        syncLegacyFields();
        return true;
    }

    /**
     * Registers an extension's declared permissions. Existing decisions are
     * preserved; every newly introduced permission defaults to OFF.
     */
    public static synchronized boolean registerExtension(String extensionId, Set<String> permissionIds) {
        if (!validId(extensionId) || data == null || permissionIds == null) return false;
        for (String permissionId : permissionIds) {
            if (!validId(permissionId)) return false;
        }
        JsonObject previous = data.deepCopy();
        JsonObject extensions = data.getAsJsonObject("extensions");
        JsonObject extension = extensions.has(extensionId) && extensions.get(extensionId).isJsonObject()
                ? extensions.getAsJsonObject(extensionId) : new JsonObject();
        if (!extension.has("enabled")) extension.addProperty("enabled", false);
        JsonObject permissions = extension.has("permissions") && extension.get("permissions").isJsonObject()
                ? extension.getAsJsonObject("permissions") : new JsonObject();
        for (String permissionId : permissionIds) {
            if (!permissions.has(permissionId)) permissions.addProperty(permissionId, false);
        }
        extension.add("permissions", permissions);
        extensions.add(extensionId, extension);
        if (!saveInternal()) {
            data = previous;
            return false;
        }
        return true;
    }

    /**
     * Reconciles an installed extension's declared capabilities during update.
     * Existing decisions survive for capabilities that remain declared; new
     * capabilities default OFF; removed capabilities are deleted so stale grants
     * cannot remain usable by updated extension code.
     */
    public static synchronized boolean updateExtensionPermissions(String extensionId, Set<String> permissionIds) {
        if (!validId(extensionId) || data == null || permissionIds == null) return false;
        for (String permissionId : permissionIds) {
            if (!validId(permissionId)) return false;
        }
        JsonObject existing = getExtension(extensionId);
        if (existing == null) return false;
        JsonObject previous = data.deepCopy();
        JsonObject updated = existing.deepCopy();
        JsonObject oldPermissions = updated.has("permissions") && updated.get("permissions").isJsonObject()
                ? updated.getAsJsonObject("permissions") : new JsonObject();
        JsonObject reconciled = new JsonObject();
        for (String permissionId : permissionIds) {
            JsonElement oldValue = oldPermissions.get(permissionId);
            reconciled.add(permissionId, oldValue == null ? new com.google.gson.JsonPrimitive(false) : oldValue.deepCopy());
        }
        updated.add("permissions", reconciled);
        data.getAsJsonObject("extensions").add(extensionId, updated);
        if (!saveInternal()) {
            data = previous;
            return false;
        }
        return true;
    }

    /**
     * Creates a brand-new extension permission record with every capability OFF.
     * Unlike registerExtension, this intentionally discards any orphaned record
     * left behind by a damaged registry or an interrupted earlier installation.
     */
    public static synchronized boolean registerNewExtension(String extensionId, Set<String> permissionIds) {
        if (!validId(extensionId) || data == null || permissionIds == null) return false;
        for (String permissionId : permissionIds) {
            if (!validId(permissionId)) return false;
        }
        JsonObject previous = data.deepCopy();
        JsonObject extension = new JsonObject();
        extension.addProperty("enabled", false);
        JsonObject permissions = new JsonObject();
        for (String permissionId : permissionIds) {
            permissions.addProperty(permissionId, false);
        }
        extension.add("permissions", permissions);
        data.getAsJsonObject("extensions").add(extensionId, extension);
        if (!saveInternal()) {
            data = previous;
            return false;
        }
        return true;
    }

    /** Returns an opaque copy of one extension's permission record for multi-file transactions. */
    public static synchronized JsonObject snapshotExtensionRecord(String extensionId) {
        JsonObject extension = getExtension(extensionId);
        return extension == null ? null : extension.deepCopy();
    }

    /** Restores a previously captured permission record, or removes it when the snapshot is null. */
    public static synchronized boolean restoreExtensionRecord(String extensionId, JsonObject snapshot) {
        if (!validId(extensionId) || data == null) return false;
        JsonObject previous = data.deepCopy();
        JsonObject extensions = data.getAsJsonObject("extensions");
        if (snapshot == null) extensions.remove(extensionId);
        else extensions.add(extensionId, snapshot.deepCopy());
        if (!saveInternal()) {
            data = previous;
            syncLegacyFields();
            return false;
        }
        return true;
    }

    /** Removes only a disabled extension permission record; used for failed installation rollback. */
    public static synchronized boolean removeDisabledExtension(String extensionId) {
        JsonObject extension = getExtension(extensionId);
        if (extension == null || isBooleanTrue(extension.get("enabled"))) return false;
        JsonObject previous = data.deepCopy();
        data.getAsJsonObject("extensions").remove(extensionId);
        if (!saveInternal()) {
            data = previous;
            return false;
        }
        return true;
    }

    /** An extension remains disabled until the user explicitly approves it. */
    public static synchronized boolean isExtensionEnabled(String extensionId) {
        JsonObject extension = getExtension(extensionId);
        return extension != null && isBooleanTrue(extension.get("enabled"));
    }

    public static synchronized boolean setExtensionEnabled(String extensionId, boolean enabled) {
        JsonObject extension = getExtension(extensionId);
        if (extension == null) return false;
        JsonObject previous = data.deepCopy();
        extension.addProperty("enabled", enabled);
        if (!saveInternal()) {
            data = previous;
            return false;
        }
        return true;
    }

    /** Effective permission: extension approval AND its individual permission must both be ON. */
    public static synchronized boolean isExtensionPermissionEnabled(String extensionId, String permissionId) {
        JsonObject extension = getExtension(extensionId);
        if (extension == null || !isBooleanTrue(extension.get("enabled"))) return false;
        JsonObject permissions = extension.has("permissions") && extension.get("permissions").isJsonObject()
                ? extension.getAsJsonObject("permissions") : null;
        return permissions != null && permissions.has(permissionId)
                && permissions.get(permissionId).isJsonPrimitive()
                && isBooleanTrue(permissions.get(permissionId));
    }

    public static synchronized boolean setExtensionPermissionEnabled(
            String extensionId, String permissionId, boolean enabled) {
        JsonObject extension = getExtension(extensionId);
        if (extension == null || !validId(permissionId)) return false;
        JsonObject permissions = extension.has("permissions") && extension.get("permissions").isJsonObject()
                ? extension.getAsJsonObject("permissions") : new JsonObject();
        if (!permissions.has(permissionId)) return false;
        JsonObject previous = data.deepCopy();
        permissions.addProperty(permissionId, enabled);
        extension.add("permissions", permissions);
        if (!saveInternal()) {
            data = previous;
            return false;
        }
        return true;
    }

    public static synchronized List<String> getExtensionIds() {
        if (data == null) return List.of();
        List<String> ids = new ArrayList<>(data.getAsJsonObject("extensions").keySet());
        Collections.sort(ids);
        return Collections.unmodifiableList(ids);
    }

    public static synchronized Map<String, Boolean> getExtensionPermissions(String extensionId) {
        JsonObject extension = getExtension(extensionId);
        if (extension == null || !extension.has("permissions") || !extension.get("permissions").isJsonObject()) {
            return Map.of();
        }
        Map<String, Boolean> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : extension.getAsJsonObject("permissions").entrySet()) {
            result.put(entry.getKey(), isBooleanTrue(entry.getValue()));
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Creates a reusable, user-named grant set. Profiles may contain only
     * capabilities already implemented by the closed VECTOR SDK catalogue.
     * Creating a profile never grants it to an extension.
     */
    public static synchronized String createPermissionProfile(String name, Set<String> permissionIds) {
        if (data == null) return null;
        String normalizedName = normalizeProfileName(name);
        Set<String> validated = validateProfilePermissionIds(permissionIds);
        JsonObject profiles = data.getAsJsonObject("profiles");
        if (normalizedName == null || validated == null
                || profiles.size() >= MAX_PERMISSION_PROFILES
                || !isProfileNameAvailable(profiles, normalizedName, null)) return null;

        String id = "profile_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        JsonObject profile = new JsonObject();
        profile.addProperty("name", normalizedName);
        JsonArray values = new JsonArray();
        for (String permissionId : validated) values.add(permissionId);
        profile.add("permissions", values);
        JsonObject previous = data.deepCopy();
        profiles.add(id, profile);
        if (!saveInternal()) {
            data = previous;
            return null;
        }
        return id;
    }

    /** Updates an existing profile without changing any extension grants. */
    public static synchronized boolean updatePermissionProfile(
            String profileId, String name, Set<String> permissionIds) {
        if (!validProfileId(profileId) || data == null) return false;
        String normalizedName = normalizeProfileName(name);
        Set<String> validated = validateProfilePermissionIds(permissionIds);
        JsonObject profiles = data.getAsJsonObject("profiles");
        if (normalizedName == null || validated == null || !profiles.has(profileId)
                || !profiles.get(profileId).isJsonObject()
                || !isProfileNameAvailable(profiles, normalizedName, profileId)) return false;

        JsonObject profile = new JsonObject();
        profile.addProperty("name", normalizedName);
        JsonArray values = new JsonArray();
        for (String permissionId : validated) values.add(permissionId);
        profile.add("permissions", values);
        JsonObject previous = data.deepCopy();
        profiles.add(profileId, profile);
        if (!saveInternal()) {
            data = previous;
            return false;
        }
        return true;
    }

    public static synchronized boolean deletePermissionProfile(String profileId) {
        if (!validProfileId(profileId) || data == null) return false;
        JsonObject profiles = data.getAsJsonObject("profiles");
        if (!profiles.has(profileId)) return false;
        JsonObject previous = data.deepCopy();
        profiles.remove(profileId);
        if (!saveInternal()) {
            data = previous;
            return false;
        }
        return true;
    }

    public static synchronized List<PermissionProfile> getPermissionProfiles() {
        if (data == null || !data.has("profiles") || !data.get("profiles").isJsonObject()) return List.of();
        List<PermissionProfile> profiles = new ArrayList<>();
        JsonObject stored = data.getAsJsonObject("profiles");
        for (Map.Entry<String, JsonElement> entry : stored.entrySet()) {
            PermissionProfile profile = parsePermissionProfile(entry.getKey(), entry.getValue());
            if (profile != null) profiles.add(profile);
        }
        profiles.sort(java.util.Comparator.comparing(
                PermissionProfile::name, String.CASE_INSENSITIVE_ORDER).thenComparing(PermissionProfile::id));
        return Collections.unmodifiableList(profiles);
    }

    public static synchronized PermissionProfile getPermissionProfile(String profileId) {
        if (data == null || !validProfileId(profileId)) return null;
        JsonObject profiles = data.getAsJsonObject("profiles");
        return profiles.has(profileId) ? parsePermissionProfile(profileId, profiles.get(profileId)) : null;
    }

    /**
     * Grants the intersection of a saved profile and an extension's declared
     * permissions. It never adds capabilities to a package manifest and never
     * turns on the extension's master approval switch.
     *
     * @return number of newly granted permissions, 0 when none matched, or -1 on failure.
     */
    public static synchronized int applyPermissionProfile(String profileId, String extensionId) {
        PermissionProfile profile = getPermissionProfile(profileId);
        JsonObject extension = getExtension(extensionId);
        if (profile == null || extension == null || !VectorExtensionStore.isRegistered(extensionId)
                || !"installed".equals(VectorExtensionStore.getStatus(extensionId))
                || !isBooleanTrue(extension.get("enabled"))) return -1;
        JsonObject permissions = extension.has("permissions") && extension.get("permissions").isJsonObject()
                ? extension.getAsJsonObject("permissions") : null;
        if (permissions == null) return -1;

        Set<String> requested = Set.copyOf(profile.permissionIds());
        JsonObject previous = data.deepCopy();
        int granted = 0;
        for (String permissionId : requested) {
            if (permissions.has(permissionId) && !isBooleanTrue(permissions.get(permissionId))) {
                permissions.addProperty(permissionId, true);
                granted++;
            }
        }
        if (granted == 0) return 0;
        if (!saveInternal()) {
            data = previous;
            return -1;
        }
        return granted;
    }

    private static PermissionProfile parsePermissionProfile(String id, JsonElement value) {
        if (!validProfileId(id) || value == null || !value.isJsonObject()) return null;
        JsonObject object = value.getAsJsonObject();
        if (!object.has("name") || !object.get("name").isJsonPrimitive()
                || !object.getAsJsonPrimitive("name").isString()
                || !object.has("permissions") || !object.get("permissions").isJsonArray()) return null;
        String name = normalizeProfileName(object.get("name").getAsString());
        if (name == null) return null;
        Set<String> permissionIds = new TreeSet<>();
        for (JsonElement element : object.getAsJsonArray("permissions")) {
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) return null;
            String permissionId = element.getAsString();
            if (!VectorExtensionSdk.getPermissionCatalog().containsKey(permissionId)) return null;
            permissionIds.add(permissionId);
        }
        if (permissionIds.isEmpty()) return null;
        return new PermissionProfile(id, name, List.copyOf(permissionIds));
    }

    private static Set<String> validateProfilePermissionIds(Set<String> permissionIds) {
        if (permissionIds == null || permissionIds.isEmpty()
                || permissionIds.size() > VectorExtensionSdk.getPermissionCatalog().size()) return null;
        Set<String> validated = new TreeSet<>();
        Map<String, String> catalog = VectorExtensionSdk.getPermissionCatalog();
        for (String permissionId : permissionIds) {
            if (permissionId == null || !catalog.containsKey(permissionId)) return null;
            validated.add(permissionId);
        }
        return validated;
    }

    private static String normalizeProfileName(String name) {
        if (name == null) return null;
        String normalized = name.replaceAll("[\\p{Cntrl}§]", " ").replaceAll("\\s+", " ").trim();
        return normalized.isBlank() || normalized.length() > MAX_PROFILE_NAME_LENGTH ? null : normalized;
    }

    private static boolean isProfileNameAvailable(JsonObject profiles, String name, String exceptId) {
        for (Map.Entry<String, JsonElement> entry : profiles.entrySet()) {
            if (entry.getKey().equals(exceptId)) continue;
            PermissionProfile existing = parsePermissionProfile(entry.getKey(), entry.getValue());
            if (existing != null && existing.name().equalsIgnoreCase(name)) return false;
        }
        return true;
    }

    private static boolean validProfileId(String id) {
        return id != null && id.matches("profile_[a-f0-9]{12}");
    }

    public static synchronized Path getFile() { return file; }

    private static JsonObject getExtension(String extensionId) {
        if (!validId(extensionId) || data == null) return null;
        JsonObject extensions = data.getAsJsonObject("extensions");
        return extensions.has(extensionId) && extensions.get(extensionId).isJsonObject()
                ? extensions.getAsJsonObject(extensionId) : null;
    }

    private static boolean validId(String id) {
        return id != null && ID_PATTERN.matcher(id).matches();
    }

    private static JsonObject createDeniedInitialData() {
        JsonObject initial = new JsonObject();
        initial.addProperty("schemaVersion", SCHEMA_VERSION);
        JsonObject builtins = new JsonObject();
        for (String permissionId : BUILT_INS) builtins.addProperty(permissionId, false);
        initial.add("builtin", builtins);
        initial.add("extensions", new JsonObject());
        initial.add("profiles", new JsonObject());
        return initial;
    }

    private static JsonObject createInitialDataFromLegacyConfig() {
        JsonObject initial = new JsonObject();
        initial.addProperty("schemaVersion", SCHEMA_VERSION);
        JsonObject builtins = new JsonObject();
        builtins.addProperty("inventory", VectorConfig.permissionInventory);
        builtins.addProperty("drop", VectorConfig.permissionDrop);
        builtins.addProperty("settings", VectorConfig.permissionSettings);
        builtins.addProperty("menu_commands", VectorConfig.permissionMenuCommands);
        builtins.addProperty("chat_send", VectorConfig.permissionChatSend);
        initial.add("builtin", builtins);
        initial.add("extensions", new JsonObject());
        initial.add("profiles", new JsonObject());
        return initial;
    }

    /**
     * Refuse to rewrite a file from a newer or malformed schema. Older files
     * without a version remain readable for compatibility and are upgraded.
     */
    private static boolean isSupportedSchemaVersion(JsonObject object) {
        try {
            return object.get("schemaVersion").isJsonPrimitive()
                    && object.getAsJsonPrimitive("schemaVersion").isNumber()
                    && object.getAsJsonPrimitive("schemaVersion").getAsBigDecimal()
                    .intValueExact() == SCHEMA_VERSION;
        } catch (ArithmeticException | NumberFormatException exception) {
            return false;
        }
    }

    /** Malformed permission values are always interpreted as denied. */
    private static boolean isBooleanTrue(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean();
    }

    private static void putIfMissing(JsonObject object, String key, boolean fallback) {
        if (!object.has(key)) object.addProperty(key, fallback);
        else if (!object.get(key).isJsonPrimitive() || !object.getAsJsonPrimitive(key).isBoolean()) object.addProperty(key, false);
    }

    private static void syncLegacyFields() {
        JsonObject builtins = data.getAsJsonObject("builtin");
        VectorConfig.permissionInventory = isBooleanTrue(builtins.get("inventory"));
        VectorConfig.permissionDrop = isBooleanTrue(builtins.get("drop"));
        VectorConfig.permissionSettings = isBooleanTrue(builtins.get("settings"));
        VectorConfig.permissionMenuCommands = isBooleanTrue(builtins.get("menu_commands"));
        VectorConfig.permissionChatSend = isBooleanTrue(builtins.get("chat_send"));
    }

    private static boolean saveInternal() {
        if (file == null || data == null) return false;
        Path temporary = file.resolveSibling("permissions.json.tmp");
        Path backup = file.resolveSibling("permissions.backup.json");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(temporary, GSON.toJson(data), StandardCharsets.UTF_8);
            if (Files.exists(file)) Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сохранить разрешения: " + exception.getMessage());
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            return false;
        }
    }
}
