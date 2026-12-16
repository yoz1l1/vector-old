package dev.vector;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Stores user-created instruction modules.
 *
 * Modules are data-only prompt extensions. They cannot load Java classes,
 * execute scripts, or bypass the built-in action allow-list.
 */
public final class UserModuleManager {
    public static final class UserModule {
        private final String id;
        private final String name;
        private final String description;
        private final String instructions;
        private final boolean enabled;

        private UserModule(String id, String name, String description, String instructions, boolean enabled) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.instructions = instructions;
            this.enabled = enabled;
        }

        public String id() { return id; }
        public String name() { return name; }
        public String description() { return description; }
        public String instructions() { return instructions; }
        public boolean enabled() { return enabled; }

        private UserModule withEnabled(boolean value) {
            return new UserModule(id, name, description, instructions, value);
        }
    }

    private static final int MAX_MODULES = 3;
    private static final int MAX_INSTRUCTION_CHARS = 3000;
    private static final int MAX_TOTAL_PROMPT_CHARS = 6500;
    private static final List<UserModule> MODULES = new ArrayList<>();
    private static Path file;

    private UserModuleManager() {}

    public static synchronized void load(Path configDir) {
        file = configDir.resolve("vector").resolve("modules.json");
        MODULES.clear();
        if (!Files.isRegularFile(file)) return;

        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!root.isJsonArray()) return;
            JsonArray array = root.getAsJsonArray();
            for (JsonElement element : array) {
                if (!element.isJsonObject()) continue;
                JsonObject json = element.getAsJsonObject();
                String id = readString(json, "id", UUID.randomUUID().toString());
                String name = readString(json, "name", "").trim();
                String description = readString(json, "description", "").trim();
                String instructions = readString(json, "instructions", "").trim();
                boolean enabled = !json.has("enabled") || !json.get("enabled").isJsonPrimitive()
                        || json.get("enabled").getAsBoolean();
                if (name.isBlank() || instructions.isBlank()) continue;
                if (MODULES.size() >= MAX_MODULES) break;
                MODULES.add(new UserModule(id, clip(name, 40), clip(description, 100),
                        clip(instructions, MAX_INSTRUCTION_CHARS), enabled));
            }
        } catch (Exception exception) {
            System.err.println("[VECTOR] Не удалось загрузить пользовательские модули: " + exception.getMessage());
        }
    }

    public static synchronized List<UserModule> getModules() {
        return List.copyOf(MODULES);
    }

    public static synchronized boolean addModule(String name, String description, String instructions) {
        String cleanName = clean(name);
        String cleanDescription = clean(description);
        String cleanInstructions = clean(instructions);
        if (cleanName.isBlank()) throw new IllegalArgumentException("Укажи название модуля.");
        if (cleanInstructions.isBlank()) throw new IllegalArgumentException("Добавь инструкции для модуля.");
        if (MODULES.size() >= MAX_MODULES) throw new IllegalStateException("Можно создать не более трёх пользовательских модулей.");
        MODULES.add(new UserModule(UUID.randomUUID().toString(), clip(cleanName, 40),
                clip(cleanDescription, 100), clip(cleanInstructions, MAX_INSTRUCTION_CHARS), true));
        save();
        return true;
    }

    public static synchronized boolean toggle(String id) {
        for (int i = 0; i < MODULES.size(); i++) {
            UserModule module = MODULES.get(i);
            if (module.id().equals(id)) {
                MODULES.set(i, module.withEnabled(!module.enabled()));
                save();
                return true;
            }
        }
        return false;
    }

    public static synchronized boolean remove(String id) {
        boolean removed = MODULES.removeIf(module -> module.id().equals(id));
        if (removed) save();
        return removed;
    }

    /**
     * Returns enabled instruction modules for the model. The output is capped
     * so user configuration cannot make every API request arbitrarily large.
     */
    public static synchronized String buildPrompt() {
        StringBuilder prompt = new StringBuilder();
        for (UserModule module : MODULES) {
            if (!module.enabled()) continue;
            String section = "\nМОДУЛЬ «" + module.name() + "»: "
                    + (module.description().isBlank() ? "" : module.description() + ". ")
                    + module.instructions() + "\n";
            if (prompt.length() + section.length() > MAX_TOTAL_PROMPT_CHARS) {
                int remaining = MAX_TOTAL_PROMPT_CHARS - prompt.length();
                if (remaining > 0) prompt.append(section, 0, Math.min(remaining, section.length()));
                break;
            }
            prompt.append(section);
        }
        return prompt.toString();
    }

    private static void save() {
        if (file == null) return;
        JsonArray array = new JsonArray();
        for (UserModule module : MODULES) {
            JsonObject json = new JsonObject();
            json.addProperty("id", module.id());
            json.addProperty("name", module.name());
            json.addProperty("description", module.description());
            json.addProperty("instructions", module.instructions());
            json.addProperty("enabled", module.enabled());
            array.add(json);
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, array.toString(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось сохранить пользовательские модули: " + exception.getMessage());
        }
    }

    private static String readString(JsonObject json, String key, String fallback) {
        return json.has(key) && json.get(key).isJsonPrimitive()
                ? json.get(key).getAsString() : fallback;
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace("\r", "").replace("\u0000", "").trim();
    }

    private static String clip(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
