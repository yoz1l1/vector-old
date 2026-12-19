package dev.vector;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class VectorConfigTest {
    @TempDir
    Path tempDir;

    @Test
    void migratesLegacyApiKeysOutOfGeneralConfig() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"),
                "{\"aiProvider\":\"groq\",\"aiApiKey\":\"legacy-groq\","
                        + "\"geminiApiKey\":\"legacy-gemini\"}", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        String config = Files.readString(configDir.resolve("config.json"), StandardCharsets.UTF_8);
        String secrets = Files.readString(configDir.resolve("secrets.json"), StandardCharsets.UTF_8);
        assertFalse(config.contains("legacy-groq"));
        assertFalse(config.contains("legacy-gemini"));
        assertFalse(config.contains("\"groqApiKey\""));
        assertTrue(secrets.contains("legacy-groq"));
        assertTrue(secrets.contains("legacy-gemini"));
        assertEquals("legacy-groq", VectorConfig.groqApiKey);
        assertEquals("legacy-gemini", VectorConfig.geminiApiKey);
        assertEquals("", VectorConfig.aiApiKey);
        assertFalse(Files.exists(configDir.resolve("secrets.json.part")));
        assertFalse(Files.exists(configDir.resolve("config.json.part")));
        if (Files.getFileAttributeView(configDir.resolve("secrets.json"),
                java.nio.file.attribute.PosixFileAttributeView.class) != null) {
            assertEquals(java.util.EnumSet.of(
                            java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                            java.nio.file.attribute.PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(configDir.resolve("secrets.json")));
        }
    }

    @Test
    void dedicatedSecretsOverrideLegacyConfigValues() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"),
                "{\"aiProvider\":\"groq\",\"groqApiKey\":\"stale-value\"}",
                StandardCharsets.UTF_8);
        Files.writeString(configDir.resolve("secrets.json"),
                "{\"groqApiKey\":\"current-value\",\"geminiApiKey\":\"\"}",
                StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertEquals("current-value", VectorConfig.groqApiKey);
        assertFalse(Files.readString(configDir.resolve("config.json")).contains("stale-value"));
    }

    @Test
    void doesNotOverwriteMalformedGeneralConfigDuringLoad() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Path config = configDir.resolve("config.json");
        String malformed = "{ this is not valid JSON";
        Files.writeString(config, malformed, StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertEquals(malformed, Files.readString(config, StandardCharsets.UTF_8));
    }


    @Test
    void laterSaveDoesNotOverwriteConfigAfterLoadFailure() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Path config = configDir.resolve("config.json");
        Path secrets = configDir.resolve("secrets.json");
        String malformed = "{ this is not valid JSON";
        Files.writeString(config, malformed, StandardCharsets.UTF_8);
        Files.writeString(secrets, "{\"groqApiKey\":\"preserve-secret\"}", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);
        VectorConfig.assistantName = "Changed after failed load";
        VectorConfig.groqApiKey = "must-not-be-written";
        VectorConfig.save();

        assertEquals(malformed, Files.readString(config, StandardCharsets.UTF_8));
        assertTrue(Files.readString(secrets, StandardCharsets.UTF_8).contains("preserve-secret"));
        assertFalse(Files.readString(secrets, StandardCharsets.UTF_8).contains("must-not-be-written"));
    }

    @Test
    void nullJsonRootIsTreatedAsLoadFailureAndPreserved() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Path config = configDir.resolve("config.json");
        Files.writeString(config, "null", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);
        VectorConfig.save();

        assertEquals("null", Files.readString(config, StandardCharsets.UTF_8));
    }

    @Test
    void recoversLegacyKeysWhenDedicatedSecretsJsonIsMalformed() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"),
                "{\"aiProvider\":\"groq\",\"aiApiKey\":\"legacy-recovery-key\"}",
                StandardCharsets.UTF_8);
        Path brokenSecrets = configDir.resolve("secrets.json");
        Files.writeString(brokenSecrets, "{not-json", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertEquals("legacy-recovery-key", VectorConfig.groqApiKey);
        assertEquals("", VectorConfig.aiApiKey);
        String repairedSecrets = Files.readString(configDir.resolve("secrets.json"), StandardCharsets.UTF_8);
        assertTrue(repairedSecrets.contains("legacy-recovery-key"));
        assertEquals("{not-json", Files.readString(configDir.resolve("secrets.json.corrupt"), StandardCharsets.UTF_8));
        assertFalse(Files.readString(configDir.resolve("config.json"), StandardCharsets.UTF_8)
                .contains("legacy-recovery-key"));
    }


    @Test
    void invalidConfigValueTypesUseSafeDefaults() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), """
                {
                  "showHud": "false",
                  "assistantName": 42,
                  "pushToTalkKey": 87.5,
                  "uiScale": "NaN",
                  "soundVolume": "loud",
                  "localContextTokens": {},
                  "localStorageLimitBytes": 123.5
                }
                """, StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertTrue(VectorConfig.showHud);
        assertEquals("V.E.C.T.O.R.", VectorConfig.assistantName);
        assertEquals(86, VectorConfig.pushToTalkKey);
        assertEquals(0.82f, VectorConfig.uiScale);
        assertEquals(0.65f, VectorConfig.soundVolume);
        assertEquals(4096, VectorConfig.localContextTokens);
        assertEquals(5L * 1024L * 1024L * 1024L, VectorConfig.localStorageLimitBytes);
    }


    @Test
    void reloadStartsFromDefaultsInsteadOfLeakingPreviousStaticValues() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Path config = configDir.resolve("config.json");
        Files.writeString(config, "{}", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);
        VectorConfig.assistantName = "stale name";
        VectorConfig.aiProvider = "local";
        VectorConfig.localAiEnabled = true;
        VectorConfig.groqApiKey = "stale-key";

        VectorConfig.load(tempDir);

        assertEquals("V.E.C.T.O.R.", VectorConfig.assistantName);
        assertEquals(0.82f, VectorConfig.uiScale);
        assertEquals("groq", VectorConfig.aiProvider);
        assertFalse(VectorConfig.localAiEnabled);
        assertEquals("", VectorConfig.groqApiKey);
    }

    @Test
    void oversizedConfigIsPreservedAndCannotBeOverwrittenBySave() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Path config = configDir.resolve("config.json");
        String oversized = "{\"customPrompt\":\"" + "x".repeat(1024 * 1024) + "\"}";
        Files.writeString(config, oversized, StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);
        VectorConfig.assistantName = "should-not-overwrite";
        VectorConfig.save();

        assertEquals(oversized, Files.readString(config, StandardCharsets.UTF_8));
    }

    @Test
    void invalidChoiceAndOverlongStringValuesFallBackSafely() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), """
                {
                  "aiProvider": "unknown-provider",
                  "voiceGender": "robot",
                  "assistantName": "%s",
                  "groqModel": "%s"
                }
                """.formatted("x".repeat(65), "m".repeat(257)), StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertEquals("groq", VectorConfig.aiProvider);
        assertEquals("male", VectorConfig.voiceGender);
        assertEquals("V.E.C.T.O.R.", VectorConfig.assistantName);
        assertEquals("openai/gpt-oss-120b", VectorConfig.groqModel);
    }

    @Test
    void cloudConversationContextSharingDefaultsOffAndPersistsExplicitChoice() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertFalse(VectorConfig.shareConversationContext);
        VectorConfig.shareConversationContext = true;
        VectorConfig.save();
        VectorConfig.shareConversationContext = false;

        VectorConfig.load(tempDir);

        assertTrue(VectorConfig.shareConversationContext);
        assertTrue(Files.readString(configDir.resolve("config.json"), StandardCharsets.UTF_8)
                .contains("\"shareConversationContext\": true"));
    }


    @Test
    void phoneShortcutAndScaleDefaultLoadAndPersist() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);
        assertEquals(75, VectorConfig.menuKey);
        assertEquals(80, VectorConfig.phoneKey);
        assertEquals(0.88f, VectorConfig.phoneScale);

        VectorConfig.phoneKey = 80;
        VectorConfig.phoneScale = 1.12f;
        VectorConfig.save();
        VectorConfig.phoneKey = 1;
        VectorConfig.phoneScale = 0.1f;

        VectorConfig.load(tempDir);
        assertEquals(80, VectorConfig.phoneKey);
        assertEquals(1.12f, VectorConfig.phoneScale);
    }


    @Test
    void personalizationTypographySettingsDefaultPersistAndClampSafely() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);
        assertEquals(0.82f, VectorConfig.uiScale);
        assertEquals(1.0f, VectorConfig.uiTextScale);
        assertFalse(VectorConfig.uiTextBold);

        VectorConfig.uiScale = 1.2f;
        VectorConfig.uiTextScale = 1.35f;
        VectorConfig.uiTextBold = true;
        VectorConfig.save();

        VectorConfig.uiScale = 0.55f;
        VectorConfig.uiTextScale = 0.8f;
        VectorConfig.uiTextBold = false;
        VectorConfig.load(tempDir);

        assertEquals(1.2f, VectorConfig.uiScale);
        assertEquals(1.35f, VectorConfig.uiTextScale);
        assertTrue(VectorConfig.uiTextBold);
    }

    @Test
    void invalidPersonalizationTypographyValuesAreClampedToSafeMaximums() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), """
                {"uiScale": 9.0, "uiTextScale": 8.0, "uiTextBold": true}
                """, StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertEquals(1.2f, VectorConfig.uiScale);
        assertEquals(1.35f, VectorConfig.uiTextScale);
        assertTrue(VectorConfig.uiTextBold);
    }

    @Test
    void phoneTtsSettingDefaultsOffAndPersists() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);
        assertFalse(VectorConfig.phoneTtsEnabled);

        VectorConfig.phoneTtsEnabled = true;
        VectorConfig.save();
        VectorConfig.phoneTtsEnabled = false;
        VectorConfig.load(tempDir);

        assertTrue(VectorConfig.phoneTtsEnabled);
    }

    @Test
    void invalidPhoneSettingsUseBoundedDefaults() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), """
                {"phoneKey":"not-a-key","phoneScale":9.0}
                """, StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertEquals(80, VectorConfig.phoneKey);
        assertEquals(75, VectorConfig.menuKey);
        assertEquals(1.15f, VectorConfig.phoneScale);
    }

    @Test
    void previousDefaultShortcutsMigrateToRequestedMenuAndPhoneKeys() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"),
                "{\"menuKey\":74,\"phoneKey\":75}", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertEquals(75, VectorConfig.menuKey);
        assertEquals(80, VectorConfig.phoneKey);
    }

    @Test
    void addressTitleFollowsGenderAndSelectedLanguageStyle() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);
        assertEquals("господин", VectorConfig.addressTitle());

        VectorConfig.voiceGender = "female";
        assertEquals("госпожа", VectorConfig.addressTitle());

        VectorConfig.voiceAddressStyle = "english";
        assertEquals("мисс", VectorConfig.addressTitle());

        VectorConfig.voiceGender = "male";
        assertEquals("сэр", VectorConfig.addressTitle());
    }

    @Test
    void salutationStylePersistsIndependentlyWhenMainConfigIsMalformed() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Path config = configDir.resolve("config.json");
        Files.writeString(config, "{broken-json", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);
        VectorConfig.setVoiceAddressStyle("english");
        assertTrue(Files.isRegularFile(configDir.resolve("voice-address.json")));

        VectorConfig.voiceAddressStyle = "russian";
        VectorConfig.load(tempDir);

        assertEquals("english", VectorConfig.voiceAddressStyle);
        assertEquals("сэр", VectorConfig.addressTitle());
        assertEquals("{broken-json", Files.readString(config, StandardCharsets.UTF_8));
    }

    @Test
    void malformedSecretsArePreservedBeforeFreshSecretFileIsCreated() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);
        Path secrets = configDir.resolve("secrets.json");
        String malformed = "{broken-secret-data";
        Files.writeString(secrets, malformed, StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertEquals(malformed, Files.readString(configDir.resolve("secrets.json.corrupt"), StandardCharsets.UTF_8));
        assertTrue(Files.isRegularFile(secrets));
        assertFalse(Files.readString(secrets, StandardCharsets.UTF_8).contains("broken-secret-data"));
    }


    @Test
    void nullOrWrongTypedSecretsArePreservedBeforeReplacement() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{}", StandardCharsets.UTF_8);
        Path secrets = configDir.resolve("secrets.json");
        Files.writeString(secrets, "null", StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        assertEquals("null", Files.readString(configDir.resolve("secrets.json.corrupt"), StandardCharsets.UTF_8));
        assertTrue(Files.isRegularFile(secrets));
        assertTrue(Files.readString(secrets, StandardCharsets.UTF_8).contains("\"groqApiKey\""));
    }

    @Test
    void preservesSecretsWhenGeneralConfigDoesNotExist() throws Exception {
        Path configDir = tempDir.resolve("vector");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("secrets.json"),
                "{\"groqApiKey\":\"keep-me\",\"geminiApiKey\":\"also-keep-me\"}",
                StandardCharsets.UTF_8);

        VectorConfig.load(tempDir);

        String secrets = Files.readString(configDir.resolve("secrets.json"), StandardCharsets.UTF_8);
        assertTrue(secrets.contains("keep-me"));
        assertTrue(secrets.contains("also-keep-me"));
        assertEquals("keep-me", VectorConfig.groqApiKey);
        assertEquals("also-keep-me", VectorConfig.geminiApiKey);
    }
}
