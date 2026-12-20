package dev.vector;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.GraphicsMode;
import net.minecraft.client.option.ParticlesMode;
import net.minecraft.client.render.ChunkBuilderMode;
import net.minecraft.client.option.SimpleOption;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Bounded, reversible access to supported local Minecraft client options. */
public final class VectorGameSettings {
    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("view_distance", "дальность прорисовки"),
            Map.entry("simulation_distance", "дальность симуляции"),
            Map.entry("entity_distance", "дальность сущностей"),
            Map.entry("max_fps", "лимит FPS"),
            Map.entry("vsync", "вертикальная синхронизация"),
            Map.entry("graphics", "качество графики"),
            Map.entry("clouds", "облака"),
            Map.entry("ambient_occlusion", "сглаживание освещения"),
            Map.entry("particles", "частицы"),
            Map.entry("mipmap_levels", "уровень mipmap"),
            Map.entry("entity_shadows", "тени сущностей"),
            Map.entry("biome_blend", "смешивание биомов"),
            Map.entry("gamma", "яркость"),
            Map.entry("gui_scale", "масштаб интерфейса"),
            Map.entry("fov", "поле зрения"),
            Map.entry("mouse_sensitivity", "чувствительность мыши"),
            Map.entry("view_bobbing", "покачивание камеры"),
            Map.entry("auto_jump", "автопрыжок"),
            Map.entry("attack_indicator", "индикатор атаки"),
            Map.entry("chunk_builder_mode", "режим сборки чанков"),
            Map.entry("show_subtitles", "субтитры звуков"),
            Map.entry("invert_y_mouse", "инверсия вертикальной оси мыши"),
            Map.entry("discrete_mouse_scroll", "дискретная прокрутка мыши"),
            Map.entry("raw_mouse_input", "необработанный ввод мыши"),
            Map.entry("chat_scale", "масштаб чата"),
            Map.entry("chat_width", "ширина чата"),
            Map.entry("chat_height_focused", "высота открытого чата"),
            Map.entry("chat_height_unfocused", "высота свёрнутого чата")
    );

    private VectorGameSettings() {}

    public static List<String> availableSettings() {
        return List.copyOf(LABELS.keySet());
    }

    private static Path backupPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("vector").resolve("game-options-backup.json");
    }

    private static String normalizeId(String value) {
        if (value == null) return "";
        String id = value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (id) {
            case "render_distance", "renderdistance", "viewdistance" -> "view_distance";
            case "simulationdistance", "sim_distance" -> "simulation_distance";
            case "entitydistance", "entity_render_distance" -> "entity_distance";
            case "fps", "framerate", "frame_rate" -> "max_fps";
            case "vertical_sync" -> "vsync";
            case "graphics_quality", "graphic" -> "graphics";
            case "cloud" -> "clouds";
            case "ao", "ambient_occlusion_enabled" -> "ambient_occlusion";
            case "particle" -> "particles";
            case "mipmaps" -> "mipmap_levels";
            case "shadows", "entity_shadow" -> "entity_shadows";
            case "biome_blend_radius" -> "biome_blend";
            case "brightness" -> "gamma";
            case "gui" -> "gui_scale";
            case "field_of_view" -> "fov";
            case "sensitivity", "mouse_sens" -> "mouse_sensitivity";
            case "bobbing", "camera_bobbing" -> "view_bobbing";
            case "autojump" -> "auto_jump";
            case "subtitles" -> "show_subtitles";
            case "invert_mouse_y" -> "invert_y_mouse";
            case "mouse_raw_input" -> "raw_mouse_input";
            case "chat_font_scale" -> "chat_scale";
            case "chat_render_width" -> "chat_width";
            case "chat_open_height" -> "chat_height_focused";
            case "chat_closed_height" -> "chat_height_unfocused";
            case "chunks_builder", "chunk_builder" -> "chunk_builder_mode";
            default -> id;
        };
    }

    private static SimpleOption<?> option(MinecraftClient client, String rawId) {
        if (client == null || client.options == null) {
            throw new IllegalStateException("Настройки Minecraft сейчас недоступны.");
        }
        GameOptions options = client.options;
        return switch (normalizeId(rawId)) {
            case "view_distance" -> options.getViewDistance();
            case "simulation_distance" -> options.getSimulationDistance();
            case "entity_distance" -> options.getEntityDistanceScaling();
            case "max_fps" -> options.getMaxFps();
            case "vsync" -> options.getEnableVsync();
            case "graphics" -> options.getGraphicsMode();
            case "clouds" -> options.getCloudRenderMode();
            case "ambient_occlusion" -> options.getAo();
            case "particles" -> options.getParticles();
            case "mipmap_levels" -> options.getMipmapLevels();
            case "entity_shadows" -> options.getEntityShadows();
            case "biome_blend" -> options.getBiomeBlendRadius();
            case "gamma" -> options.getGamma();
            case "gui_scale" -> options.getGuiScale();
            case "fov" -> options.getFov();
            case "mouse_sensitivity" -> options.getMouseSensitivity();
            case "view_bobbing" -> options.getBobView();
            case "auto_jump" -> options.getAutoJump();
            case "attack_indicator" -> options.getAttackIndicator();
            case "chunk_builder_mode" -> options.getChunkBuilderMode();
            case "show_subtitles" -> options.getShowSubtitles();
            case "invert_y_mouse" -> options.getInvertYMouse();
            case "discrete_mouse_scroll" -> options.getDiscreteMouseScroll();
            case "raw_mouse_input" -> options.getRawMouseInput();
            case "chat_scale" -> options.getChatScale();
            case "chat_width" -> options.getChatWidth();
            case "chat_height_focused" -> options.getChatHeightFocused();
            case "chat_height_unfocused" -> options.getChatHeightUnfocused();
            default -> throw new IllegalArgumentException("VECTOR пока не поддерживает настройку «"
                    + rawId + "». Доступны: " + String.join(", ", LABELS.keySet()) + ".");
        };
    }

    public static String snapshot(MinecraftClient client) {
        StringBuilder out = new StringBuilder("ДОСТУПНЫЕ ЛОКАЛЬНЫЕ НАСТРОЙКИ MINECRAFT:\n");
        for (String id : LABELS.keySet()) {
            try {
                Object current = option(client, id).getValue();
                out.append(id).append(" (").append(LABELS.get(id)).append(")=")
                        .append(format(current));
                if (current instanceof Enum<?> enumValue) {
                    out.append(" [").append(enumOptions(enumValue)).append(']');
                }
                out.append('\n');
            } catch (RuntimeException ignored) {
                // A missing option in a different Minecraft build is simply omitted.
            }
        }
        out.append("Используй только enum-значения в квадратных скобках рядом с нужной настройкой.\n");
        out.append("Резервная копия исходных значений сохраняется перед первой правкой.");
        return out.toString();
    }

    public static String setOption(MinecraftClient client, String rawId, JsonElement requestedValue) {
        String id = normalizeId(rawId);
        SimpleOption<?> target = option(client, id);
        Object oldValue = target.getValue();
        Object newValue = parseValue(oldValue, requestedValue, id);
        ensureBackup(client);
        setRaw(target, newValue);
        client.options.write();
        return LABELS.get(id) + ": " + format(oldValue) + " → " + format(newValue) + ".";
    }

    public static String optimizePerformance(MinecraftClient client) {
        if (client == null || client.options == null) {
            throw new IllegalStateException("Настройки Minecraft сейчас недоступны.");
        }
        ensureBackup(client);
        Map<String, String> changes = new LinkedHashMap<>();
        setOptimization(client, "view_distance", 5, changes);
        setOptimization(client, "simulation_distance", 4, changes);
        setOptimization(client, "entity_distance", 0.75, changes);
        setOptimization(client, "max_fps", 120, changes);
        setOptimization(client, "vsync", false, changes);
        setOptimization(client, "graphics", GraphicsMode.FAST.name(), changes);
        setOptimization(client, "clouds", CloudRenderMode.OFF.name(), changes);
        setOptimization(client, "ambient_occlusion", false, changes);
        setOptimization(client, "particles", ParticlesMode.MINIMAL.name(), changes);
        setOptimization(client, "mipmap_levels", 0, changes);
        setOptimization(client, "entity_shadows", false, changes);
        setOptimization(client, "biome_blend", 0, changes);
        setOptimization(client, "chunk_builder_mode", ChunkBuilderMode.NEARBY.name(), changes);
        client.options.write();

        StringBuilder report = new StringBuilder("Профиль производительности применён. ");
        if (changes.isEmpty()) {
            report.append("Все выбранные параметры уже имели нужные значения.");
        } else {
            report.append("Изменено: ");
            int index = 0;
            for (Map.Entry<String, String> change : changes.entrySet()) {
                if (index++ > 0) report.append("; ");
                report.append(change.getValue());
            }
            report.append(". ");
        }
        report.append("Меньше чанков, частиц, теней и эффектов снижает нагрузку на процессор и видеокарту; ")
                .append("лимит 120 FPS помогает избежать бессмысленной работы на предельной частоте. ")
                .append("Реальный прирост зависит от компьютера, мира и сервера; точное число FPS заранее обещать нельзя. ")
                .append("Сторонние шейдеры не переключал: для них нужна отдельная интеграция с Iris/OptiFine. ")
                .append("Исходные значения сохранены — можно вернуть все настройки командой «верни настройки игры как было».");
        return report.toString();
    }

    private static void setOptimization(MinecraftClient client, String id, Object requested,
                                        Map<String, String> changes) {
        SimpleOption<?> target = option(client, id);
        Object oldValue = target.getValue();
        // This method uses the same strongly bounded conversion as normal user changes.
        Object newValue;
        if (requested instanceof String text) {
            newValue = parseValue(oldValue, com.google.gson.JsonParser.parseString(
                    new com.google.gson.Gson().toJson(text)), id);
        } else {
            newValue = parseValue(oldValue, com.google.gson.JsonParser.parseString(
                    new com.google.gson.Gson().toJson(requested)), id);
        }
        if (!oldValue.equals(newValue)) {
            setRaw(target, newValue);
            changes.put(id, LABELS.get(id) + " " + format(oldValue) + " → " + format(newValue));
        }
    }

    /** Reports real current-vs-baseline changes without changing any option. */
    public static String describeChanges(MinecraftClient client) {
        if (client == null || client.options == null) {
            throw new IllegalStateException("Настройки Minecraft сейчас недоступны.");
        }
        Path path = backupPath();
        if (!Files.isRegularFile(path)) {
            return "У VECTOR нет сохранённой резервной копии игровых настроек, поэтому я не могу достоверно перечислить свои прошлые изменения.";
        }

        JsonObject backup;
        try {
            if (Files.size(path) > 64L * 1024L) throw new IOException("резервная копия слишком большая");
            backup = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception exception) {
            throw new IllegalStateException("Не удалось прочитать резервную копию настроек: " + exception.getMessage());
        }
        JsonObject values = backup.has("settings") && backup.get("settings").isJsonObject()
                ? backup.getAsJsonObject("settings") : new JsonObject();
        if (values.size() == 0) return "В резервной копии нет сохранённых исходных значений.";

        List<String> differences = new ArrayList<>();
        for (String id : values.keySet()) {
            try {
                SimpleOption<?> target = option(client, id);
                Object current = target.getValue();
                Object original = parseValue(current, values.get(id), id);
                if (!java.util.Objects.equals(current, original)) {
                    differences.add(LABELS.getOrDefault(id, id) + ": "
                            + format(original) + " → " + format(current));
                }
            } catch (RuntimeException ignored) {
                // A setting unsupported by this Minecraft build cannot be compared.
            }
        }
        if (differences.isEmpty()) {
            return "По сравнению с сохранённой исходной копией сейчас нет отличающихся игровых настроек.";
        }
        return "Проверил текущие значения Minecraft. По сравнению с сохранённой исходной копией изменено: "
                + String.join("; ", differences) + ".";
    }

    public static String restore(MinecraftClient client, String rawIdOrNull) {
        Path path = backupPath();
        if (!Files.isRegularFile(path)) {
            return "Резервной копии игровых настроек нет. VECTOR не менял параметры или копия уже была восстановлена.";
        }
        JsonObject backup;
        try {
            if (Files.size(path) > 64L * 1024L) throw new IOException("резервная копия слишком большая");
            backup = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception exception) {
            throw new IllegalStateException("Не удалось прочитать резервную копию настроек: " + exception.getMessage());
        }
        JsonObject values = backup.has("settings") && backup.get("settings").isJsonObject()
                ? backup.getAsJsonObject("settings") : new JsonObject();
        if (values.size() == 0) {
            try { Files.deleteIfExists(path); } catch (IOException ignored) {}
            return "В резервной копии нет сохранённых настроек.";
        }

        String onlyId = rawIdOrNull == null || rawIdOrNull.isBlank() ? null : normalizeId(rawIdOrNull);
        if (onlyId != null && !values.has(onlyId)) {
            throw new IllegalArgumentException("Для «" + onlyId + "» в резервной копии нет исходного значения.");
        }
        List<String> restored = new ArrayList<>();
        List<String> ids = onlyId == null ? new ArrayList<>(values.keySet()) : List.of(onlyId);
        for (String id : ids) {
            try {
                SimpleOption<?> target = option(client, id);
                Object oldValue = target.getValue();
                Object original = parseValue(oldValue, values.get(id), id);
                setRaw(target, original);
                if (!oldValue.equals(original)) {
                    restored.add(LABELS.getOrDefault(id, id) + " → " + format(original));
                }
                values.remove(id);
            } catch (RuntimeException exception) {
                throw new IllegalStateException("Не удалось восстановить «" + id + "»: " + exception.getMessage());
            }
        }
        client.options.write();
        if (values.size() == 0) {
            try { Files.deleteIfExists(path); }
            catch (IOException exception) { throw new IllegalStateException("Настройки восстановлены, но копию удалить не удалось."); }
        } else {
            backup.add("settings", values);
            writeBackup(path, backup);
        }
        if (restored.isEmpty()) return "Выбранные настройки уже соответствовали сохранённым исходным значениям.";
        return "Восстановлено: " + String.join("; ", restored) + ".";
    }

    private static void ensureBackup(MinecraftClient client) {
        Path path = backupPath();
        JsonObject root = new JsonObject();
        JsonObject values = new JsonObject();
        if (Files.isRegularFile(path)) {
            try {
                if (Files.size(path) > 64L * 1024L) throw new IOException("резервная копия слишком большая");
                root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
                if (root.has("settings") && root.get("settings").isJsonObject())
                    values = root.getAsJsonObject("settings");
            } catch (Exception exception) {
                throw new IllegalStateException("Существующая резервная копия настроек повреждена; новые изменения отменены, чтобы не потерять исходные значения.");
            }
        } else {
            root.addProperty("version", 1);
            root.addProperty("createdAt", System.currentTimeMillis());
        }
        // Add a baseline for newly touched options, but never overwrite an older original value.
        for (String id : LABELS.keySet()) {
            if (values.has(id)) continue;
            try {
                values.add(id, com.google.gson.JsonParser.parseString(
                        new com.google.gson.Gson().toJson(option(client, id).getValue())));
            } catch (RuntimeException ignored) {
                // Options unavailable in this client version are skipped.
            }
        }
        root.add("settings", values);
        writeBackup(path, root);
    }

    private static void writeBackup(Path path, JsonObject root) {
        try {
            Files.createDirectories(path.getParent());
            Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(temporary, root.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Не удалось сохранить резервную копию настроек: " + exception.getMessage());
        }
    }

    private static Object parseValue(Object current, JsonElement value, String id) {
        if (value == null || value.isJsonNull()) throw new IllegalArgumentException("Не задано новое значение.");
        if (current instanceof Boolean) {
            if (!value.isJsonPrimitive()) throw new IllegalArgumentException("Ожидалось логическое значение true/false.");
            if (value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean();
            String text = value.getAsString().trim().toLowerCase(Locale.ROOT);
            if ("true".equals(text) || "вкл".equals(text) || "on".equals(text)) return true;
            if ("false".equals(text) || "выкл".equals(text) || "off".equals(text)) return false;
            throw new IllegalArgumentException("Ожидалось true или false.");
        }
        if (current instanceof Integer) {
            int number;
            try { number = value.getAsInt(); }
            catch (RuntimeException exception) { throw new IllegalArgumentException("Ожидалось целое число."); }
            int[] range = intRange(id);
            return Math.max(range[0], Math.min(range[1], number));
        }
        if (current instanceof Double) {
            double number;
            try { number = value.getAsDouble(); }
            catch (RuntimeException exception) { throw new IllegalArgumentException("Ожидалось число."); }
            if (!Double.isFinite(number)) throw new IllegalArgumentException("Число должно быть конечным.");
            double[] range = doubleRange(id);
            return Math.max(range[0], Math.min(range[1], number));
        }
        if (current instanceof Enum<?> enumValue) {
            if (!value.isJsonPrimitive()) throw new IllegalArgumentException("Для этой настройки нужно текстовое значение.");
            String name = value.getAsString().trim().toUpperCase(Locale.ROOT)
                    .replace(' ', '_').replace('-', '_');
            for (Object constant : enumValue.getDeclaringClass().getEnumConstants()) {
                Enum<?> candidate = (Enum<?>) constant;
                if (candidate.name().equals(name)) return candidate;
            }
            throw new IllegalArgumentException("Недопустимое значение «" + name + "» для " + id + ".");
        }
        throw new IllegalArgumentException("Тип настройки «" + id + "» не поддерживается.");
    }

    private static int[] intRange(String id) {
        return switch (id) {
            case "view_distance" -> new int[]{2, 32};
            case "simulation_distance" -> new int[]{2, 32};
            case "max_fps" -> new int[]{10, 260};
            case "mipmap_levels" -> new int[]{0, 4};
            case "biome_blend" -> new int[]{0, 7};
            case "gui_scale" -> new int[]{0, 5};
            case "fov" -> new int[]{30, 110};
            default -> new int[]{0, 260};
        };
    }

    private static double[] doubleRange(String id) {
        return switch (id) {
            case "entity_distance" -> new double[]{0.0, 5.0};
            case "gamma", "mouse_sensitivity", "chat_scale", "chat_width",
                    "chat_height_focused", "chat_height_unfocused" -> new double[]{0.0, 1.0};
            default -> new double[]{0.0, 10.0};
        };
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void setRaw(SimpleOption<?> option, Object value) {
        ((SimpleOption) option).setValue(value);
    }

    private static String enumOptions(Enum<?> current) {
        Object[] values = current.getDeclaringClass().getEnumConstants();
        if (values == null || values.length == 0) return current.name();
        List<String> names = new ArrayList<>(values.length);
        for (Object value : values) names.add(((Enum<?>) value).name());
        return String.join("|", names);
    }

    private static String format(Object value) {
        if (value instanceof Boolean bool) return bool ? "вкл" : "выкл";
        if (value instanceof Double number) return String.format(Locale.ROOT, "%.2f", number);
        if (value instanceof Enum<?> enumValue) return enumValue.name();
        return String.valueOf(value);
    }
}
