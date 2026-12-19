package dev.vector;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class VectorMenuSettingsTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void changesAndPersistsBoundedMenuPersonalizationSettings() throws Exception {
        Path configDir = temporaryDirectory.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);
        VectorConfig.load(temporaryDirectory);

        VectorMenuSettings.setOption("ui_scale", JsonParser.parseString("9.0"));
        VectorMenuSettings.setOption("phone_tts_enabled", JsonParser.parseString("true"));
        VectorMenuSettings.setOption("accent_color", JsonParser.parseString("\"#55D8FF\""));

        assertEquals(1.20f, VectorConfig.uiScale);
        assertTrue(VectorConfig.phoneTtsEnabled);
        assertEquals(0x55D8FF, VectorConfig.accentColor);
        assertTrue(JsonParser.parseString(Files.readString(configDir.resolve("config.json")))
                .getAsJsonObject().get("phoneTtsEnabled").getAsBoolean());
    }

    @Test
    void rejectsUnsupportedOrInvalidMenuSettings() throws Exception {
        Path configDir = temporaryDirectory.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);
        VectorConfig.load(temporaryDirectory);

        assertThrows(IllegalArgumentException.class,
                () -> VectorMenuSettings.setOption("api_key", JsonParser.parseString("\"secret\"")));
        assertThrows(IllegalArgumentException.class,
                () -> VectorMenuSettings.setOption("tts_voice", JsonParser.parseString("\"unknown-voice\"")));
        assertThrows(IllegalArgumentException.class,
                () -> VectorMenuSettings.setOption("background_color", JsonParser.parseString("\"#bad\"")));
    }

    @Test
    void acceptsEverySoundAvailableInTheMenu() throws Exception {
        Path configDir = temporaryDirectory.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);
        VectorConfig.load(temporaryDirectory);

        for (String sound : java.util.List.of("soft", "ping", "glass", "pulse", "sonar",
                "bloom", "ripple", "bell", "chime", "harp", "xylophone", "flute",
                "bit", "cowbell", "guitar", "iron_xylophone", "banjo")) {
            VectorMenuSettings.setOption("response_sound", JsonParser.parseString(
                    new com.google.gson.Gson().toJson(sound)));
            assertEquals(sound, VectorConfig.responseSound);
        }
    }

    @Test
    void acceptsLetterAndFunctionKeyNamesForMenuBindings() throws Exception {
        Path configDir = temporaryDirectory.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);
        VectorConfig.load(temporaryDirectory);

        VectorMenuSettings.setOption("phone_key", JsonParser.parseString("\"l\""));
        VectorMenuSettings.setOption("menu_key", JsonParser.parseString("\"f6\""));

        assertEquals(org.lwjgl.glfw.GLFW.GLFW_KEY_L, VectorConfig.phoneKey);
        assertEquals(org.lwjgl.glfw.GLFW.GLFW_KEY_F6, VectorConfig.menuKey);
    }
}
