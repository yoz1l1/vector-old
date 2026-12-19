package dev.vector;

import com.google.gson.JsonElement;

import java.util.Locale;
import java.util.Map;

/** Validated, explicit access to user-facing VECTOR menu settings (never API secrets or arbitrary files). */
public final class VectorMenuSettings {
    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("ui_scale", "размер панели VECTOR"),
            Map.entry("ui_text_scale", "размер текста меню"),
            Map.entry("ui_text_bold", "жирный текст меню"),
            Map.entry("phone_scale", "размер телефона"),
            Map.entry("background_opacity", "прозрачность меню"),
            Map.entry("background_color", "цвет фона меню"),
            Map.entry("accent_color", "акцентный цвет меню"),
            Map.entry("outline_color", "цвет рамки меню"),
            Map.entry("ui_sounds", "звуки интерфейса"),
            Map.entry("voice_sounds", "звуки записи и ответа"),
            Map.entry("sound_volume", "громкость звуков VECTOR"),
            Map.entry("tts_enabled", "озвучивание голосовых ответов"),
            Map.entry("phone_tts_enabled", "озвучивание ответов в телефоне"),
            Map.entry("tts_voice", "голос озвучивания"),
            Map.entry("tts_volume", "громкость озвучивания"),
            Map.entry("click_sound", "звук нажатия"),
            Map.entry("response_sound", "звук ответа"),
            Map.entry("voice_start_sound", "звук начала записи"),
            Map.entry("voice_enabled", "голосовое управление"),
            Map.entry("show_hud", "правая панель ответов"),
            Map.entry("notifications", "уведомления VECTOR"),
            Map.entry("assistant_name", "имя помощника"),
            Map.entry("custom_prompt", "пользовательские инструкции VECTOR"),
            Map.entry("language", "язык меню"),
            Map.entry("push_to_talk_key", "клавиша записи"),
            Map.entry("menu_key", "клавиша меню VECTOR"),
            Map.entry("phone_key", "клавиша телефона"),
            Map.entry("voice_gender", "пол обращения"),
            Map.entry("voice_address_style", "стиль обращения"),
            Map.entry("ai_enabled", "подключение ИИ"),
            Map.entry("ai_provider", "провайдер ИИ"),
            Map.entry("share_conversation_context", "передача истории в облако"),
            Map.entry("auto_eat_enabled", "автопоедание"),
            Map.entry("auto_eat_threshold", "порог автопоедания"),
            Map.entry("permission_inventory", "доступ к инвентарю"),
            Map.entry("permission_drop", "разрешение выбрасывать предметы"),
            Map.entry("permission_settings", "разрешение менять настройки игры"),
            Map.entry("permission_menu_commands", "команды меню сервера"),
            Map.entry("permission_chat_send", "отправка сообщений в чат")
    );
    private static final java.util.Set<String> SOUNDS = java.util.Set.of(
            "soft", "ping", "glass", "pulse", "sonar", "bloom", "ripple",
            "bell", "chime", "harp", "xylophone", "flute", "bit", "cowbell",
            "guitar", "iron_xylophone", "banjo"
    );

    private VectorMenuSettings() {}

    public static String snapshot() {
        StringBuilder out = new StringBuilder("НАСТРОЙКИ САМОГО VECTOR (ID=value):\n");
        for (String id : LABELS.keySet()) {
            out.append(id).append(" (").append(LABELS.get(id)).append(")=")
                    .append(currentValue(id));
            String allowed = allowedValues(id);
            if (!allowed.isBlank()) out.append(" [").append(allowed).append(']');
            out.append('\n');
        }
        out.append("Цвета задавай как #RRGGBB; размеры и громкость — числами. ")
                .append("Для булевых настроек используй true/false, вкл/выкл. ")
                .append("API-ключи и файлы настроек этим действием недоступны. ")
                .append("Передача истории облачному провайдеру включается только по явной просьбе пользователя.");
        return out.toString();
    }

    public static String setOption(String rawId, JsonElement value) {
        String id = normalizeId(rawId);
        if (!LABELS.containsKey(id)) {
            throw new IllegalArgumentException("VECTOR не может менять параметр «" + rawId
                    + "». Доступные ID: " + String.join(", ", LABELS.keySet()) + ".");
        }
        String before = currentValue(id);
        switch (id) {
            case "ui_scale" -> VectorConfig.uiScale = floatValue(value, 0.55f, 1.20f);
            case "ui_text_scale" -> VectorConfig.uiTextScale = floatValue(value, 0.80f, 1.35f);
            case "ui_text_bold" -> VectorConfig.uiTextBold = booleanValue(value);
            case "phone_scale" -> VectorConfig.phoneScale = floatValue(value, 0.65f, 1.15f);
            case "background_opacity" -> VectorConfig.backgroundOpacity = intValue(value, 15, 95);
            case "background_color" -> VectorConfig.backgroundColor = colorValue(value);
            case "accent_color" -> VectorConfig.accentColor = colorValue(value);
            case "outline_color" -> VectorConfig.outlineColor = colorValue(value);
            case "ui_sounds" -> VectorConfig.uiSounds = booleanValue(value);
            case "voice_sounds" -> VectorConfig.voiceSounds = booleanValue(value);
            case "sound_volume" -> VectorConfig.soundVolume = floatValue(value, 0f, 1f);
            case "tts_enabled" -> VectorConfig.ttsEnabled = booleanValue(value);
            case "phone_tts_enabled" -> VectorConfig.phoneTtsEnabled = booleanValue(value);
            case "tts_voice" -> VectorConfig.ttsVoice = choice(value, VoiceOutput.getVoices().toArray(String[]::new));
            case "tts_volume" -> VectorConfig.ttsVolume = floatValue(value, 0f, 1f);
            case "click_sound" -> VectorConfig.clickSound = choice(value, SOUNDS.toArray(String[]::new));
            case "response_sound" -> VectorConfig.responseSound = choice(value, SOUNDS.toArray(String[]::new));
            case "voice_start_sound" -> VectorConfig.voiceStartSound = choice(value, SOUNDS.toArray(String[]::new));
            case "voice_enabled" -> VectorConfig.voiceEnabled = booleanValue(value);
            case "show_hud" -> VectorConfig.showHud = booleanValue(value);
            case "notifications" -> VectorConfig.notifications = booleanValue(value);
            case "assistant_name" -> VectorConfig.assistantName = boundedString(value, 1, 64);
            case "custom_prompt" -> VectorConfig.customPrompt = boundedString(value, 0, 2000);
            case "language" -> VectorConfig.language = choice(value, "ru", "en");
            case "push_to_talk_key" -> VectorClient.rebindPushToTalk(keyCode(value));
            case "menu_key" -> VectorClient.rebindMenu(keyCode(value));
            case "phone_key" -> VectorClient.rebindPhone(keyCode(value));
            case "voice_gender" -> VectorConfig.voiceGender = choice(value, "male", "female");
            case "voice_address_style" -> VectorConfig.setVoiceAddressStyle(choice(value, "russian", "english"));
            case "ai_enabled" -> VectorConfig.aiEnabled = booleanValue(value);
            case "ai_provider" -> VectorConfig.aiProvider = choice(value, "groq", "gemini", "local");
            case "share_conversation_context" -> VectorConfig.shareConversationContext = booleanValue(value);
            case "auto_eat_enabled" -> VectorConfig.autoEatEnabled = booleanValue(value);
            case "auto_eat_threshold" -> VectorConfig.autoEatThreshold = intValue(value, 1, 20);
            case "permission_inventory" -> VectorConfig.permissionInventory = booleanValue(value);
            case "permission_drop" -> VectorConfig.permissionDrop = booleanValue(value);
            case "permission_settings" -> VectorConfig.permissionSettings = booleanValue(value);
            case "permission_menu_commands" -> VectorConfig.permissionMenuCommands = booleanValue(value);
            case "permission_chat_send" -> VectorConfig.permissionChatSend = booleanValue(value);
            default -> throw new IllegalArgumentException("Этот параметр пока не поддерживается.");
        }
        VectorConfig.save();
        String after = currentValue(id);
        return LABELS.get(id) + ": " + before + " → " + after + ".";
    }

    private static String normalizeId(String raw) {
        if (raw == null) return "";
        String id = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (id) {
            case "panel_size", "menu_size", "размер_панели" -> "ui_scale";
            case "text_size", "font_size", "размер_текста" -> "ui_text_scale";
            case "bold", "жирный" -> "ui_text_bold";
            case "ptt_key" -> "push_to_talk_key";
            case "phone_shortcut" -> "phone_key";
            case "menu_shortcut" -> "menu_key";
            case "phone_size" -> "phone_scale";
            case "opacity", "прозрачность" -> "background_opacity";
            case "фон", "background" -> "background_color";
            case "accent", "акцент" -> "accent_color";
            case "outline", "border_color" -> "outline_color";
            case "phone_tts" -> "phone_tts_enabled";
            case "tts" -> "tts_enabled";
            case "voice" -> "tts_voice";
            case "provider" -> "ai_provider";
            default -> id;
        };
    }

    private static String currentValue(String id) {
        return switch (id) {
            case "ui_scale" -> String.format(Locale.ROOT, "%.2f", VectorConfig.uiScale);
            case "ui_text_scale" -> String.format(Locale.ROOT, "%.2f", VectorConfig.uiTextScale);
            case "ui_text_bold" -> onOff(VectorConfig.uiTextBold);
            case "phone_scale" -> String.format(Locale.ROOT, "%.2f", VectorConfig.phoneScale);
            case "background_opacity" -> VectorConfig.backgroundOpacity + "%";
            case "background_color" -> hex(VectorConfig.backgroundColor);
            case "accent_color" -> hex(VectorConfig.accentColor);
            case "outline_color" -> hex(VectorConfig.outlineColor);
            case "ui_sounds" -> onOff(VectorConfig.uiSounds);
            case "voice_sounds" -> onOff(VectorConfig.voiceSounds);
            case "sound_volume" -> String.format(Locale.ROOT, "%.2f", VectorConfig.soundVolume);
            case "tts_enabled" -> onOff(VectorConfig.ttsEnabled);
            case "phone_tts_enabled" -> onOff(VectorConfig.phoneTtsEnabled);
            case "tts_voice" -> VectorConfig.ttsVoice;
            case "tts_volume" -> String.format(Locale.ROOT, "%.2f", VectorConfig.ttsVolume);
            case "click_sound" -> VectorConfig.clickSound;
            case "response_sound" -> VectorConfig.responseSound;
            case "voice_start_sound" -> VectorConfig.voiceStartSound;
            case "voice_enabled" -> onOff(VectorConfig.voiceEnabled);
            case "show_hud" -> onOff(VectorConfig.showHud);
            case "notifications" -> onOff(VectorConfig.notifications);
            case "assistant_name" -> VectorConfig.assistantName;
            case "custom_prompt" -> VectorConfig.customPrompt.isBlank() ? "не задано" : "задано (содержимое скрыто)";
            case "language" -> VectorConfig.language;
            case "push_to_talk_key" -> VectorClient.getPushToTalkKeyLabel();
            case "menu_key" -> VectorClient.getMenuKeyLabel();
            case "phone_key" -> VectorClient.getPhoneKeyLabel();
            case "voice_gender" -> VectorConfig.voiceGender;
            case "voice_address_style" -> VectorConfig.voiceAddressStyle;
            case "ai_enabled" -> onOff(VectorConfig.aiEnabled);
            case "ai_provider" -> VectorConfig.aiProvider;
            case "share_conversation_context" -> onOff(VectorConfig.shareConversationContext);
            case "auto_eat_enabled" -> onOff(VectorConfig.autoEatEnabled);
            case "auto_eat_threshold" -> Integer.toString(VectorConfig.autoEatThreshold);
            case "permission_inventory" -> onOff(VectorConfig.permissionInventory);
            case "permission_drop" -> onOff(VectorConfig.permissionDrop);
            case "permission_settings" -> onOff(VectorConfig.permissionSettings);
            case "permission_menu_commands" -> onOff(VectorConfig.permissionMenuCommands);
            case "permission_chat_send" -> onOff(VectorConfig.permissionChatSend);
            default -> "";
        };
    }

    private static String allowedValues(String id) {
        return switch (id) {
            case "tts_voice" -> String.join("|", VoiceOutput.getVoices());
            case "click_sound", "response_sound", "voice_start_sound" ->
                    String.join("|", SOUNDS.stream().sorted().toList());
            case "voice_gender" -> "male|female";
            case "voice_address_style" -> "russian|english";
            case "ai_provider" -> "groq|gemini|local";
            case "language" -> "ru|en";
            case "ui_text_bold", "ui_sounds", "voice_sounds", "tts_enabled", "phone_tts_enabled",
                    "voice_enabled", "show_hud", "notifications", "ai_enabled",
                    "share_conversation_context", "auto_eat_enabled", "permission_inventory",
                    "permission_drop", "permission_settings", "permission_menu_commands",
                    "permission_chat_send" -> "true|false";
            default -> "";
        };
    }

    private static String onOff(boolean value) { return value ? "вкл" : "выкл"; }
    private static String hex(int value) { return String.format(Locale.ROOT, "#%06X", value & 0xFFFFFF); }

    private static float floatValue(JsonElement value, float min, float max) {
        double number = finiteNumber(value);
        return (float)Math.max(min, Math.min(max, number));
    }

    private static int intValue(JsonElement value, int min, int max) {
        double number = finiteNumber(value);
        return Math.max(min, Math.min(max, (int)Math.round(number)));
    }

    private static double finiteNumber(JsonElement value) {
        if (value == null || !value.isJsonPrimitive()) throw new IllegalArgumentException("Ожидалось число.");
        try {
            double number = value.getAsDouble();
            if (!Double.isFinite(number)) throw new IllegalArgumentException("Число должно быть конечным.");
            return number;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Ожидалось корректное число.");
        }
    }

    private static boolean booleanValue(JsonElement value) {
        if (value == null || !value.isJsonPrimitive()) throw new IllegalArgumentException("Ожидалось true/false.");
        if (value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean();
        String text = value.getAsString().trim().toLowerCase(Locale.ROOT);
        return switch (text) {
            case "true", "on", "вкл", "да" -> true;
            case "false", "off", "выкл", "нет" -> false;
            default -> throw new IllegalArgumentException("Ожидалось true/false или вкл/выкл.");
        };
    }

    private static int colorValue(JsonElement value) {
        if (value == null || !value.isJsonPrimitive()) throw new IllegalArgumentException("Ожидался цвет #RRGGBB.");
        String text = value.getAsString().trim().replace("#", "").replace("0x", "");
        if (!text.matches("(?i)[0-9a-f]{6}")) throw new IllegalArgumentException("Цвет задаётся шестью hex-цифрами, например #55D8FF.");
        return Integer.parseInt(text, 16);
    }

    private static String choice(JsonElement value, String... allowed) {
        if (value == null || !value.isJsonPrimitive()) throw new IllegalArgumentException("Ожидалось текстовое значение.");
        String requested = value.getAsString().trim();
        for (String candidate : allowed) if (candidate.equalsIgnoreCase(requested)) return candidate;
        throw new IllegalArgumentException("Недопустимое значение «" + requested + "». Выбери одно из: "
                + String.join(", ", allowed) + ".");
    }

    private static String boundedString(JsonElement value, int min, int max) {
        if (value == null || !value.isJsonPrimitive()) throw new IllegalArgumentException("Ожидался текст.");
        String text = value.getAsString().trim();
        if (text.length() < min || text.length() > max || text.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Длина текста должна быть от " + min + " до " + max + " символов без управляющих символов.");
        return text;
    }

    private static int keyCode(JsonElement value) {
        if (value == null || !value.isJsonPrimitive()) throw new IllegalArgumentException("Укажи клавишу, например L или F6.");
        if (value.getAsJsonPrimitive().isNumber()) {
            double raw = finiteNumber(value);
            if (raw != Math.rint(raw) || raw < 32 || raw > 348)
                throw new IllegalArgumentException("Код клавиши должен быть целым числом от 32 до 348.");
            return (int)raw;
        }
        String name = value.getAsString().trim().toLowerCase(Locale.ROOT);
        if (name.length() == 1 && name.charAt(0) >= 'a' && name.charAt(0) <= 'z') {
            name = name.toUpperCase(Locale.ROOT);
            return org.lwjgl.glfw.GLFW.GLFW_KEY_A + name.charAt(0) - 'A';
        }
        if (name.startsWith("f") && name.matches("f([1-9]|1[0-2])")) {
            int index = Integer.parseInt(name.substring(1));
            return org.lwjgl.glfw.GLFW.GLFW_KEY_F1 + index - 1;
        }
        return switch (name) {
            case "space" -> org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE;
            case "tab" -> org.lwjgl.glfw.GLFW.GLFW_KEY_TAB;
            case "enter" -> org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER;
            case "escape" -> org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;
            case "backspace" -> org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE;
            default -> throw new IllegalArgumentException("Неизвестная клавиша. Используй A–Z, F1–F12, Space, Tab, Enter или Escape.");
        };
    }
}
