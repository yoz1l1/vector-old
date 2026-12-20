package dev.vector;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;

public final class VectorConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path file;
    private static Path secretsFile;
    /** Independent durable override so the salutation survives a damaged general config. */
    private static Path addressStyleFile;
    /** Prevents later UI saves from replacing a config file that failed to load. */
    private static boolean configLoadFailed;
    /** Blocks secret writes if a corrupt secrets file could not be preserved safely. */
    private static boolean secretsWriteBlocked;

    public static boolean voiceEnabled = true;
    public static boolean showHud = true;
    public static boolean notifications = true;
    public static String language = "ru";
    public static String assistantName = "V.E.C.T.O.R.";
    /** male or female grammatical voice setting */
    public static String voiceGender = "male";
    /** russian: господин/госпожа; english: сэр/мисс. */
    public static String voiceAddressStyle = "russian";
    public static int pushToTalkKey = 86;
    public static int menuKey = 75;
    public static int phoneKey = 80;
    public static float phoneScale = 0.88f;
    public static int backgroundColor = 0x182535;
    public static int accentColor = 0x55D8FF;
    public static int outlineColor = 0x527A91;
    public static int backgroundOpacity = 82;
    /** Overall VECTOR menu panel scale; runtime fit keeps the frame inside the game window. */
    public static float uiScale = 0.82f;
    /** Independent text scale applied to labels and values throughout the VECTOR panel. */
    public static float uiTextScale = 1.0f;
    /** Bold font weight for all VECTOR panel text. */
    public static boolean uiTextBold = false;
    public static boolean uiSounds = true;
    public static boolean voiceSounds = true;
    public static float soundVolume = 0.65f;
    public static boolean ttsEnabled = true;
    /** Reads assistant replies aloud inside the phone chat, using the currently selected Piper voice. */
    public static boolean phoneTtsEnabled = false;
    public static String ttsVoice = "ru_RU-irina-medium";
    public static float ttsVolume = 0.85f;
    /** soft, ping, glass, pulse, sonar, bloom, ripple */
    public static String clickSound = "soft";
    public static String responseSound = "ping";
    public static String voiceStartSound = "ping";
    public static boolean aiEnabled = false;
    public static String aiProvider = "groq";
    public static String aiApiKey = ""; // legacy migration only
    public static String groqApiKey = "";
    public static String geminiApiKey = "";
    public static String groqModel = "openai/gpt-oss-120b";
    public static String geminiModel = "gemini-2.5-flash";
    public static boolean aiAutoFallback = true;
    /** Whether recent local dialogue and saved facts may be included in cloud-provider prompts. */
    public static boolean shareConversationContext = false;
    public static String aiModel = "openai/gpt-oss-120b";
    public static String customPrompt = "";
    // Explicit, independently configurable game-action permissions.
    public static boolean permissionInventory = true;
    public static boolean autoEatEnabled = false;
    public static int autoEatThreshold = 4;
    public static boolean permissionDrop = false;
    public static boolean permissionSettings = true;
    public static boolean permissionMenuCommands = true;
    public static boolean permissionChatSend = false;

    // Local Qwen runtime settings. The local backend remains disabled until its
    // runtime and model have been installed and verified.
    public static boolean localAiEnabled = false;
    public static String localModelFile = "Qwen3-4B-Q4_K_M.gguf";
    public static int localContextTokens = 4096;
    public static int localIdleUnloadMinutes = 5;
    public static boolean localAdaptiveMemory = true;
    public static long localStorageLimitBytes = 5L * 1024L * 1024L * 1024L;
    public static long historyMaxBytes = 400L * 1024L * 1024L;
    public static long memoryMaxBytes = 300L * 1024L * 1024L;
    public static boolean saveVoiceAudio = false;

    public static String addressTitle() {
        boolean female = "female".equalsIgnoreCase(voiceGender);
        return "english".equalsIgnoreCase(voiceAddressStyle)
                ? (female ? "мисс" : "сэр")
                : (female ? "госпожа" : "господин");
    }


    /** Changes and immediately persists the honorific independently of other settings. */
    public static void setVoiceAddressStyle(String style) {
        voiceAddressStyle = normalizeChoice(style, "russian", "russian", "english");
        save();
    }

    private static void loadAddressStyleOverride() {
        if (addressStyleFile == null || !Files.isRegularFile(addressStyleFile)) return;
        try {
            if (Files.size(addressStyleFile) > 4096L) throw new IOException("voice-address.json is too large");
            JsonObject json = GSON.fromJson(Files.readString(addressStyleFile, StandardCharsets.UTF_8), JsonObject.class);
            if (json != null) {
                voiceAddressStyle = normalizeChoice(getString(json, "style", voiceAddressStyle, 16),
                        voiceAddressStyle, "russian", "english");
            }
        } catch (Exception exception) {
            System.err.println("[VECTOR] Не удалось прочитать отдельную настройку обращения: " + exception.getMessage());
        }
    }

    private static void saveAddressStyleOverride() {
        if (addressStyleFile == null) return;
        JsonObject json = new JsonObject();
        json.addProperty("style", normalizeChoice(voiceAddressStyle, "russian", "russian", "english"));
        try {
            Files.createDirectories(addressStyleFile.getParent());
            writeAtomicFile(addressStyleFile, GSON.toJson(json));
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сохранить обращение сэр/мисс: " + exception.getMessage());
        }
    }

    private VectorConfig() {}

    private static void resetDefaults() {
        voiceEnabled = true;
        showHud = true;
        notifications = true;
        language = "ru";
        assistantName = "V.E.C.T.O.R.";
        voiceGender = "male";
        voiceAddressStyle = "russian";
        pushToTalkKey = 86;
        menuKey = 75;
        phoneKey = 80;
        phoneScale = 0.88f;
        backgroundColor = 0x182535;
        accentColor = 0x55D8FF;
        outlineColor = 0x527A91;
        backgroundOpacity = 82;
        uiScale = 0.82f;
        uiTextScale = 1.0f;
        uiTextBold = false;
        uiSounds = true;
        voiceSounds = true;
        soundVolume = 0.65f;
        ttsEnabled = true;
        phoneTtsEnabled = false;
        ttsVoice = "ru_RU-irina-medium";
        ttsVolume = 0.85f;
        clickSound = "soft";
        responseSound = "ping";
        voiceStartSound = "ping";
        aiEnabled = false;
        aiProvider = "groq";
        aiApiKey = "";
        groqApiKey = "";
        geminiApiKey = "";
        groqModel = "openai/gpt-oss-120b";
        geminiModel = "gemini-2.5-flash";
        aiAutoFallback = true;
        shareConversationContext = false;
        aiModel = "openai/gpt-oss-120b";
        customPrompt = "";
        permissionInventory = true;
        autoEatEnabled = false;
        autoEatThreshold = 4;
        permissionDrop = false;
        permissionSettings = true;
        permissionMenuCommands = true;
        permissionChatSend = false;
        localAiEnabled = false;
        localModelFile = "Qwen3-4B-Q4_K_M.gguf";
        localContextTokens = 4096;
        localIdleUnloadMinutes = 5;
        localAdaptiveMemory = true;
        localStorageLimitBytes = 5L * 1024L * 1024L * 1024L;
        historyMaxBytes = 400L * 1024L * 1024L;
        memoryMaxBytes = 300L * 1024L * 1024L;
        saveVoiceAudio = false;
    }

    public static void load(Path configDir) {
        file = configDir.resolve("vector").resolve("config.json");
        secretsFile = file.getParent().resolve("secrets.json");
        addressStyleFile = file.getParent().resolve("voice-address.json");
        configLoadFailed = false;
        secretsWriteBlocked = false;
        resetDefaults();
        loadAddressStyleOverride();
        if (!Files.exists(file)) {
            loadSecrets();
            aiApiKey = "";
            save();
            return;
        }
        configLoadFailed = true;
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > 1024L * 1024L) {
                throw new IOException("config.json превышает допустимый размер 1 МиБ или не является обычным файлом");
            }
            JsonObject json = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonObject.class);
            if (json == null) throw new IOException("config.json не содержит JSON-объект");
            voiceEnabled = getBoolean(json, "voiceEnabled", true);
            showHud = getBoolean(json, "showHud", true);
            notifications = getBoolean(json, "notifications", true);
            language = getString(json, "language", "ru", 16);
            assistantName = getString(json, "assistantName", "V.E.C.T.O.R.", 64);
            voiceGender = normalizeChoice(getString(json, "voiceGender", "male", 16), "male", "male", "female");
            voiceAddressStyle = normalizeChoice(getString(json, "voiceAddressStyle", "russian", 16),
                    "russian", "russian", "english");
            pushToTalkKey = getInt(json, "pushToTalkKey", 86);
            menuKey = getInt(json, "menuKey", 75);
            phoneKey = getInt(json, "phoneKey", 80);
            // Migrate the previous built-in defaults to the requested K/P layout.
            if (menuKey == 74 && phoneKey == 75) {
                menuKey = 75;
                phoneKey = 80;
            }
            phoneScale = Math.max(0.65f, Math.min(1.15f, getFloat(json, "phoneScale", 0.88f)));
            backgroundColor = getInt(json, "backgroundColor", 0x182535);
            accentColor = getInt(json, "accentColor", 0x55D8FF);
            outlineColor = getInt(json, "outlineColor", 0x527A91);
            backgroundOpacity = Math.max(15, Math.min(95, getInt(json, "backgroundOpacity", 82)));
            uiScale = Math.max(0.55f, Math.min(1.20f, getFloat(json, "uiScale", 0.82f)));
            uiTextScale = Math.max(0.80f, Math.min(1.35f, getFloat(json, "uiTextScale", 1.0f)));
            uiTextBold = getBoolean(json, "uiTextBold", false);
            uiSounds = getBoolean(json, "uiSounds", true);
            voiceSounds = getBoolean(json, "voiceSounds", true);
            soundVolume = Math.max(0.0f, Math.min(1.0f, getFloat(json, "soundVolume", 0.65f)));
            ttsEnabled = getBoolean(json, "ttsEnabled", true);
            phoneTtsEnabled = getBoolean(json, "phoneTtsEnabled", false);
            ttsVoice = getString(json, "ttsVoice", "ru_RU-irina-medium", 128);
            ttsVolume = Math.max(0.0f, Math.min(1.0f, getFloat(json, "ttsVolume", 0.85f)));
            clickSound = normalizeSound(getString(json, "clickSound", "soft"), "soft");
            responseSound = normalizeSound(getString(json, "responseSound", "ping"), "ping");
            voiceStartSound = normalizeSound(getString(json, "voiceStartSound", "ping"), "ping");
            aiEnabled = getBoolean(json, "aiEnabled", false);
            aiProvider = normalizeChoice(getString(json, "aiProvider", "groq", 16), "groq", "groq", "gemini", "local");
            aiApiKey = getString(json, "aiApiKey", "", 4096);
            groqApiKey = getString(json, "groqApiKey", "", 4096);
            geminiApiKey = getString(json, "geminiApiKey", "", 4096);
            if (groqApiKey.isBlank() && "groq".equalsIgnoreCase(aiProvider)) groqApiKey = aiApiKey;
            if (geminiApiKey.isBlank() && "gemini".equalsIgnoreCase(aiProvider)) geminiApiKey = aiApiKey;
            groqModel = getString(json, "groqModel", "openai/gpt-oss-120b", 256);
            geminiModel = getString(json, "geminiModel", "gemini-2.5-flash", 256);
            aiAutoFallback = getBoolean(json, "aiAutoFallback", true);
            shareConversationContext = getBoolean(json, "shareConversationContext", false);
            aiModel = getString(json, "aiModel", "openai/gpt-oss-120b", 256);
            customPrompt = getString(json, "customPrompt", "", 4000);
            permissionInventory = getBoolean(json, "permissionInventory", true);
            autoEatEnabled = getBoolean(json, "autoEatEnabled", false);
            autoEatThreshold = clamp(getInt(json, "autoEatThreshold", 4), 1, 20);
            permissionDrop = getBoolean(json, "permissionDrop", false);
            permissionSettings = getBoolean(json, "permissionSettings", true);
            permissionMenuCommands = getBoolean(json, "permissionMenuCommands", true);
            permissionChatSend = getBoolean(json, "permissionChatSend", false);
            localAiEnabled = getBoolean(json, "localAiEnabled", false);
            localModelFile = getString(json, "localModelFile", "Qwen3-4B-Q4_K_M.gguf", 255);
            localContextTokens = clamp(getInt(json, "localContextTokens", 4096), 2048, 8192);
            localIdleUnloadMinutes = clamp(getInt(json, "localIdleUnloadMinutes", 5), 1, 60);
            localAdaptiveMemory = getBoolean(json, "localAdaptiveMemory", true);
            localStorageLimitBytes = clamp(getLong(json, "localStorageLimitBytes", 5L * 1024L * 1024L * 1024L),
                    512L * 1024L * 1024L, 20L * 1024L * 1024L * 1024L);
            historyMaxBytes = clamp(getLong(json, "historyMaxBytes", 400L * 1024L * 1024L), 16L * 1024L * 1024L, localStorageLimitBytes);
            memoryMaxBytes = clamp(getLong(json, "memoryMaxBytes", 300L * 1024L * 1024L), 16L * 1024L * 1024L, localStorageLimitBytes);
            saveVoiceAudio = getBoolean(json, "saveVoiceAudio", false);
            // The dedicated secrets file takes precedence over legacy config keys.
            loadSecrets();
            aiApiKey = "";
            // The sidecar is authoritative when present, even if the main config has an old value.
            loadAddressStyleOverride();
            // A successful parse makes subsequent settings writes safe.
            configLoadFailed = false;
            // Migrate legacy API keys out of config.json on the first successful load.
            save();
        } catch (Exception exception) {
            // Preserve the original file for diagnosis and do not silently replace
            // malformed settings with defaults during this load.
            System.err.println("[VECTOR] Не удалось прочитать config.json; исходный файл сохранён: "
                    + exception.getMessage());
        }
    }

    public static void save() {
        if (file == null) return;
        saveAddressStyleOverride();
        if (configLoadFailed) {
            System.err.println("[VECTOR] Сохранение настроек пропущено: config.json не удалось безопасно загрузить.");
            return;
        }
        JsonObject json = new JsonObject();
        json.addProperty("voiceEnabled", voiceEnabled);
        json.addProperty("showHud", showHud);
        json.addProperty("notifications", notifications);
        json.addProperty("language", language);
        json.addProperty("assistantName", assistantName);
        json.addProperty("voiceGender", voiceGender);
        json.addProperty("voiceAddressStyle", voiceAddressStyle);
        json.addProperty("pushToTalkKey", pushToTalkKey);
        json.addProperty("menuKey", menuKey);
        json.addProperty("phoneKey", phoneKey);
        json.addProperty("phoneScale", phoneScale);
        json.addProperty("backgroundColor", backgroundColor);
        json.addProperty("accentColor", accentColor);
        json.addProperty("outlineColor", outlineColor);
        json.addProperty("backgroundOpacity", backgroundOpacity);
        json.addProperty("uiScale", uiScale);
        json.addProperty("uiTextScale", uiTextScale);
        json.addProperty("uiTextBold", uiTextBold);
        json.addProperty("uiSounds", uiSounds);
        json.addProperty("voiceSounds", voiceSounds);
        json.addProperty("soundVolume", soundVolume);
        json.addProperty("ttsEnabled", ttsEnabled);
        json.addProperty("phoneTtsEnabled", phoneTtsEnabled);
        json.addProperty("ttsVoice", ttsVoice);
        json.addProperty("ttsVolume", ttsVolume);
        json.addProperty("clickSound", clickSound);
        json.addProperty("responseSound", responseSound);
        json.addProperty("voiceStartSound", voiceStartSound);
        json.addProperty("aiEnabled", aiEnabled);
        json.addProperty("aiProvider", aiProvider);
        JsonObject secrets = new JsonObject();
        secrets.addProperty("groqApiKey", groqApiKey);
        secrets.addProperty("geminiApiKey", geminiApiKey);
        json.addProperty("groqModel", groqModel);
        json.addProperty("geminiModel", geminiModel);
        json.addProperty("aiAutoFallback", aiAutoFallback);
        json.addProperty("shareConversationContext", shareConversationContext);
        json.addProperty("aiModel", aiModel);
        json.addProperty("customPrompt", customPrompt);
        json.addProperty("permissionInventory", permissionInventory);
        json.addProperty("autoEatEnabled", autoEatEnabled);
        json.addProperty("autoEatThreshold", autoEatThreshold);
        json.addProperty("permissionDrop", permissionDrop);
        json.addProperty("permissionSettings", permissionSettings);
        json.addProperty("permissionMenuCommands", permissionMenuCommands);
        json.addProperty("permissionChatSend", permissionChatSend);
        json.addProperty("localAiEnabled", localAiEnabled);
        json.addProperty("localModelFile", localModelFile);
        json.addProperty("localContextTokens", localContextTokens);
        json.addProperty("localIdleUnloadMinutes", localIdleUnloadMinutes);
        json.addProperty("localAdaptiveMemory", localAdaptiveMemory);
        json.addProperty("localStorageLimitBytes", localStorageLimitBytes);
        json.addProperty("historyMaxBytes", historyMaxBytes);
        json.addProperty("memoryMaxBytes", memoryMaxBytes);
        json.addProperty("saveVoiceAudio", saveVoiceAudio);
        try {
            Files.createDirectories(file.getParent());
            if (!secretsWriteBlocked) writePrivateFile(secretsFile, GSON.toJson(secrets));
            writeAtomicFile(file, GSON.toJson(json));
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сохранить config.json: " + exception.getMessage());
        }
    }

    private static void loadSecrets() {
        if (secretsFile == null || !Files.isRegularFile(secretsFile)) return;
        try {
            if (!Files.isRegularFile(secretsFile) || Files.size(secretsFile) > 64L * 1024L) {
                throw new IOException("secrets.json превышает допустимый размер 64 КиБ или не является обычным файлом");
            }
            JsonObject secrets = GSON.fromJson(
                    Files.readString(secretsFile, StandardCharsets.UTF_8), JsonObject.class);
            if (secrets == null) throw new IOException("secrets.json не содержит JSON-объект");
            if (!isStringFieldOrAbsent(secrets, "groqApiKey")
                    || !isStringFieldOrAbsent(secrets, "geminiApiKey")
                    || (secrets.has("groqApiKey") && getString(secrets, "groqApiKey", "", 4096).isEmpty()
                        && !secrets.get("groqApiKey").getAsString().isEmpty())
                    || (secrets.has("geminiApiKey") && getString(secrets, "geminiApiKey", "", 4096).isEmpty()
                        && !secrets.get("geminiApiKey").getAsString().isEmpty())) {
                throw new IOException("secrets.json содержит ключи неверного типа или недопустимой длины");
            }
            groqApiKey = getString(secrets, "groqApiKey", groqApiKey, 4096);
            geminiApiKey = getString(secrets, "geminiApiKey", geminiApiKey, 4096);
        } catch (Exception exception) {
            System.err.println("[VECTOR] Не удалось прочитать защищённый файл ключей: "
                    + exception.getMessage());
            try {
                preserveCorruptSecretsFile();
            } catch (IOException preserveFailure) {
                secretsWriteBlocked = true;
                System.err.println("[VECTOR] Повреждённый secrets.json не удалось сохранить отдельно; "
                        + "запись ключей заблокирована: " + preserveFailure.getMessage());
            }
        }
    }

    /** Moves an unreadable secrets file aside before a replacement can be written. */
    private static void preserveCorruptSecretsFile() throws IOException {
        if (secretsFile == null || !Files.exists(secretsFile)) return;
        Path backup = secretsFile.resolveSibling(secretsFile.getFileName() + ".corrupt");
        int suffix = 1;
        while (Files.exists(backup)) {
            backup = secretsFile.resolveSibling(secretsFile.getFileName() + ".corrupt." + suffix++);
        }
        try {
            Files.move(secretsFile, backup, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(secretsFile, backup);
        }
    }

    /**
     * Keeps provider keys out of the general settings file and restricts the
     * secrets file to the current OS account where the filesystem supports it.
     * This is access-control hardening, not encryption against the same account.
     */
    private static void writePrivateFile(Path target, String content) throws IOException {
        if (target == null) throw new IOException("Путь к файлу ключей не задан");
        Files.createDirectories(target.getParent());
        Path temp = target.resolveSibling(target.getFileName() + ".part");
        try {
            // Create an empty staging file, restrict it first, and only then write
            // the secret bytes. This avoids exposing plaintext during ACL setup.
            Files.deleteIfExists(temp);
            Files.createFile(temp);
            boolean restricted = false;
            AclFileAttributeView aclView = Files.getFileAttributeView(temp, AclFileAttributeView.class);
            if (aclView != null) {
                var owner = Files.getOwner(temp);
                AclEntry ownerEntry = AclEntry.newBuilder()
                        .setType(AclEntryType.ALLOW)
                        .setPrincipal(owner)
                        .setPermissions(EnumSet.of(
                                AclEntryPermission.READ_DATA,
                                AclEntryPermission.WRITE_DATA,
                                AclEntryPermission.APPEND_DATA,
                                AclEntryPermission.READ_ATTRIBUTES,
                                AclEntryPermission.WRITE_ATTRIBUTES,
                                AclEntryPermission.READ_ACL,
                                AclEntryPermission.DELETE,
                                AclEntryPermission.SYNCHRONIZE))
                        .build();
                aclView.setAcl(java.util.List.of(ownerEntry));
                restricted = true;
            } else {
                PosixFileAttributeView posixView =
                        Files.getFileAttributeView(temp, PosixFileAttributeView.class);
                if (posixView != null) {
                    Files.setPosixFilePermissions(temp, EnumSet.of(
                            PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
                    restricted = true;
                }
            }
            if (!restricted) {
                throw new IOException("Файловая система не поддерживает ограничение доступа к ключам");
            }
            Files.writeString(temp, content, StandardCharsets.UTF_8);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Writes ordinary settings through a sibling file so interrupted saves preserve the previous config. */
    private static void writeAtomicFile(Path target, String content) throws IOException {
        Path temp = target.resolveSibling(target.getFileName() + ".part");
        try {
            Files.writeString(temp, content, StandardCharsets.UTF_8);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long getLong(JsonObject json, String key, long fallback) {
        if (json == null || !json.has(key) || !json.get(key).isJsonPrimitive()
                || !json.get(key).getAsJsonPrimitive().isNumber()) return fallback;
        try { return json.get(key).getAsBigDecimal().longValueExact(); }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static String normalizeSound(String value, String fallback) {
        return switch (value == null ? "" : value.toLowerCase(java.util.Locale.ROOT)) {
            case "soft", "ping", "glass", "pulse", "sonar", "bloom", "ripple",
                    "bell", "chime", "harp", "xylophone", "flute", "bit", "cowbell",
                    "guitar", "iron_xylophone", "banjo" -> value.toLowerCase(java.util.Locale.ROOT);
            default -> fallback;
        };
    }

    private static boolean getBoolean(JsonObject json, String key, boolean fallback) {
        return json != null && json.has(key) && json.get(key).isJsonPrimitive()
                && json.get(key).getAsJsonPrimitive().isBoolean()
                ? json.get(key).getAsBoolean() : fallback;
    }

    private static int getInt(JsonObject json, String key, int fallback) {
        if (json == null || !json.has(key) || !json.get(key).isJsonPrimitive()
                || !json.get(key).getAsJsonPrimitive().isNumber()) return fallback;
        try { return json.get(key).getAsBigDecimal().intValueExact(); }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static float getFloat(JsonObject json, String key, float fallback) {
        if (json == null || !json.has(key) || !json.get(key).isJsonPrimitive()
                || !json.get(key).getAsJsonPrimitive().isNumber()) return fallback;
        try {
            float value = json.get(key).getAsFloat();
            return Float.isFinite(value) ? value : fallback;
        } catch (RuntimeException ignored) { return fallback; }
    }

    private static String getString(JsonObject json, String key, String fallback) {
        return getString(json, key, fallback, 16_384);
    }

    private static String getString(JsonObject json, String key, String fallback, int maxLength) {
        if (json == null || !json.has(key) || !json.get(key).isJsonPrimitive()
                || !json.get(key).getAsJsonPrimitive().isString()) return fallback;
        String value = json.get(key).getAsString();
        return value.length() <= maxLength ? value : fallback;
    }

    private static boolean isStringFieldOrAbsent(JsonObject json, String key) {
        return !json.has(key) || (json.get(key).isJsonPrimitive()
                && json.get(key).getAsJsonPrimitive().isString());
    }

    private static String normalizeChoice(String value, String fallback, String... allowed) {
        for (String candidate : allowed) {
            if (candidate.equalsIgnoreCase(value)) return candidate;
        }
        return fallback;
    }
}
