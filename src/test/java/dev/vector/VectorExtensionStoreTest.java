package dev.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionStoreTest {
    @TempDir
    Path gameDirectory;

    @BeforeEach
    void initializeStores() {
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
    }

    @Test
    void extensionMustBeApprovedBeforeItsCapabilitiesCanBeEnabled() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "sample_extension", "Sample extension", "1.0.0",
                Map.of("hud_notify", "May show notifications.")
        ));

        assertTrue(VectorExtensionStore.isRegistered("sample_extension"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("sample_extension"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("sample_extension"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("sample_extension", "hud_notify"));
        assertEquals("Sample extension", VectorExtensionStore.getDisplayName("sample_extension"));
        assertEquals("1.0.0", VectorExtensionStore.getVersion("sample_extension"));
        assertEquals("May show notifications.",
                VectorExtensionStore.getPermissionDescriptions("sample_extension").get("hud_notify"));

        assertTrue(VectorExtensionStore.approveExtension("sample_extension"));
        assertEquals("installed", VectorExtensionStore.getStatus("sample_extension"));
        assertTrue(VectorPermissionStore.isExtensionEnabled("sample_extension"));

        // Approval enables the extension container, not its individual capabilities.
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("sample_extension", "hud_notify"));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("sample_extension", "hud_notify", true));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled("sample_extension", "hud_notify"));

        assertTrue(VectorPermissionStore.setExtensionEnabled("sample_extension", false));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("sample_extension", "hud_notify"));
    }

    @Test
    void approvalIsOnlyValidForPendingExtensions() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "sample_extension", "Sample extension", "1.0.0", Map.of("hud_notify", "May show notifications.")
        ));
        assertTrue(VectorExtensionStore.approveExtension("sample_extension"));
        assertFalse(VectorExtensionStore.approveExtension("sample_extension"));
        assertFalse(VectorExtensionStore.approveExtension("missing_extension"));
        assertEquals("installed", VectorExtensionStore.getStatus("sample_extension"));
    }

    @Test
    void duplicateRegistrationCannotOverwriteExistingExtensionOrManifest() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "sample_extension", "Original name", "1.0.0", Map.of("hud_notify", "Original permission.")
        ));
        Path manifest = VectorExtensionStore.getExtensionDirectory("sample_extension").resolve("manifest.json");
        String originalManifest = Files.readString(manifest);

        assertFalse(VectorExtensionStore.registerPendingExtension(
                "sample_extension", "Replacement name", "9.9.9", Map.of("dangerous_new_capability", "Replacement.")
        ));

        assertEquals(originalManifest, Files.readString(manifest));
        assertEquals("Original name", VectorExtensionStore.getDisplayName("sample_extension"));
        assertEquals("1.0.0", VectorExtensionStore.getVersion("sample_extension"));
        assertFalse(VectorPermissionStore.getExtensionPermissions("sample_extension")
                .containsKey("dangerous_new_capability"));
    }

    @Test
    void orphanedPermissionGrantsAreNotRestoredWhenAnExtensionIdIsRegisteredAgain() throws Exception {
        assertTrue(VectorPermissionStore.registerExtension("reused_extension", java.util.Set.of("hud_notify")));
        assertTrue(VectorPermissionStore.setExtensionEnabled("reused_extension", true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("reused_extension", "hud_notify", true));

        // Simulate a lost/corrupt registry while the canonical permission record remains.
        Path registry = gameDirectory.resolve("vector-data/registry/extensions.json");
        Files.writeString(registry, "{ broken registry");

        VectorExtensionStore.initialize(gameDirectory);
        assertFalse(VectorExtensionStore.isRegistered("reused_extension"));
        // The permission file still contains the old grant, but there is no registry entry.
        // A fresh registration must discard that orphaned grant before approval.
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled("reused_extension", "hud_notify"));

        assertTrue(VectorExtensionStore.registerPendingExtension(
                "reused_extension", "Replacement extension", "1.0.0",
                Map.of("hud_notify", "May show notifications.")
        ));

        assertFalse(VectorPermissionStore.isExtensionEnabled("reused_extension"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("reused_extension", "hud_notify"));
        assertTrue(VectorExtensionStore.approveExtension("reused_extension"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("reused_extension", "hud_notify"));
    }

    @Test
    void pendingAndApprovedRegistryStateSurvivesStoreReinitialization() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "sample_extension", "Sample extension", "1.0.0", Map.of("hud_notify", "May show notifications.")
        ));
        assertTrue(VectorExtensionStore.approveExtension("sample_extension"));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("sample_extension", "hud_notify", true));

        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);

        assertTrue(VectorExtensionStore.isRegistered("sample_extension"));
        assertEquals("installed", VectorExtensionStore.getStatus("sample_extension"));
        assertTrue(VectorPermissionStore.isExtensionEnabled("sample_extension"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled("sample_extension", "hud_notify"));
    }
    @Test
    void orphanedDirectoryIsNeverOverwrittenOrDeleted() throws Exception {
        Path orphan = gameDirectory.resolve("vector-data/extensions/orphaned_extension");
        Files.createDirectories(orphan);
        Path marker = orphan.resolve("user-data.txt");
        Files.writeString(marker, "preserve this data");

        assertFalse(VectorExtensionStore.registerPendingExtension(
                "orphaned_extension", "Replacement", "1.0.0",
                Map.of("hud_notify", "May show notifications.")
        ));

        assertTrue(Files.exists(marker));
        assertEquals("preserve this data", Files.readString(marker));
        assertFalse(VectorExtensionStore.isRegistered("orphaned_extension"));
        assertFalse(VectorPermissionStore.getExtensionIds().contains("orphaned_extension"));
    }

    @Test
    void invalidPermissionIdIsRejectedBeforeAnyPersistentChanges() {
        assertFalse(VectorExtensionStore.registerPendingExtension(
                "valid_extension", "Valid extension", "1.0.0",
                Map.of("../escape", "Invalid permission identifier.")
        ));

        assertFalse(VectorExtensionStore.isRegistered("valid_extension"));
        assertFalse(Files.exists(gameDirectory.resolve("vector-data/extensions/valid_extension")));
        assertFalse(VectorPermissionStore.getExtensionIds().contains("valid_extension"));
    }

    @Test
    void updatePreservesExistingGrantsAndAddsNewCapabilitiesDisabled() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "updatable_extension", "Version one", "1.0.0",
                Map.of(
                        "hud_notify", "May show notifications.",
                        "legacy_capability", "Old capability."
                )
        ));
        assertTrue(VectorExtensionStore.approveExtension("updatable_extension"));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "updatable_extension", "hud_notify", true
        ));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "updatable_extension", "legacy_capability", true
        ));

        assertTrue(VectorExtensionStore.updateExtension(
                "updatable_extension", "Version two", "2.0.0",
                Map.of(
                        "hud_notify", "May show notifications.",
                        "inventory_read", "May inspect inventory."
                )
        ));

        assertEquals("2.0.0", VectorExtensionStore.getVersion("updatable_extension"));
        assertEquals("installed", VectorExtensionStore.getStatus("updatable_extension"));
        assertTrue(VectorPermissionStore.isExtensionEnabled("updatable_extension"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled("updatable_extension", "hud_notify"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("updatable_extension", "inventory_read"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("updatable_extension", "legacy_capability"));
        assertFalse(VectorPermissionStore.getExtensionPermissions("updatable_extension")
                .containsKey("legacy_capability"));
        assertEquals("Version two", VectorExtensionStore.getDisplayName("updatable_extension"));
    }

    @Test
    void permissionSnapshotRestoresExactExtensionGrantSet() {
        assertTrue(VectorPermissionStore.registerExtension(
                "snapshot_extension", java.util.Set.of("hud_notify")
        ));
        assertTrue(VectorPermissionStore.setExtensionEnabled("snapshot_extension", true));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "snapshot_extension", "hud_notify", true
        ));

        com.google.gson.JsonObject snapshot =
                VectorPermissionStore.snapshotExtensionRecord("snapshot_extension");
        assertNotNull(snapshot);

        assertTrue(VectorPermissionStore.registerExtension(
                "snapshot_extension", java.util.Set.of("hud_notify", "inventory_read")
        ));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "snapshot_extension", "hud_notify", false
        ));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "snapshot_extension", "inventory_read", true
        ));

        assertTrue(VectorPermissionStore.restoreExtensionRecord("snapshot_extension", snapshot));
        assertTrue(VectorPermissionStore.isExtensionEnabled("snapshot_extension"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled("snapshot_extension", "hud_notify"));
        assertFalse(VectorPermissionStore.getExtensionPermissions("snapshot_extension")
                .containsKey("inventory_read"));
    }

    @Test
    void updateRejectsPendingExtensionsAndInvalidPermissionIds() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "pending_extension", "Pending", "1.0.0",
                Map.of("hud_notify", "May show notifications.")
        ));
        assertFalse(VectorExtensionStore.updateExtension(
                "pending_extension", "Changed", "2.0.0",
                Map.of("hud_notify", "May show notifications.")
        ));
        assertEquals("1.0.0", VectorExtensionStore.getVersion("pending_extension"));

        assertTrue(VectorExtensionStore.approveExtension("pending_extension"));
        assertFalse(VectorExtensionStore.updateExtension(
                "pending_extension", "Changed", "2.0.0",
                Map.of("../escape", "Invalid.")
        ));
        assertEquals("1.0.0", VectorExtensionStore.getVersion("pending_extension"));
    }

    @Test
    void updateRejectsUnknownManifestSchemaWithoutChangingInstalledState() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "future_schema_extension", "Future schema", "1.0.0",
                Map.of("hud_notify", "May show notifications.")
        ));
        assertTrue(VectorExtensionStore.approveExtension("future_schema_extension"));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled(
                "future_schema_extension", "hud_notify", true
        ));

        Path manifest = VectorExtensionStore.getExtensionDirectory("future_schema_extension")
                .resolve("manifest.json");
        String incompatible = Files.readString(manifest).replace("\"schemaVersion\": 1", "\"schemaVersion\": 99");
        Files.writeString(manifest, incompatible);

        assertFalse(VectorExtensionStore.updateExtension(
                "future_schema_extension", "Changed", "2.0.0",
                Map.of("hud_notify", "May show notifications.", "new_capability", "New.")
        ));

        assertEquals("1.0.0", VectorExtensionStore.getVersion("future_schema_extension"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled(
                "future_schema_extension", "hud_notify"
        ));
        assertFalse(VectorPermissionStore.getExtensionPermissions("future_schema_extension")
                .containsKey("new_capability"));
        assertEquals(incompatible, Files.readString(manifest));
    }


    @Test
    void unknownRegistrySchemaIsQuarantinedWithoutDeletingExtensionFiles() throws Exception {
        Path extensionDirectory = gameDirectory.resolve("vector-data/extensions/preserved_extension");
        Files.createDirectories(extensionDirectory);
        Files.writeString(extensionDirectory.resolve("user-data.txt"), "keep");
        Path registry = gameDirectory.resolve("vector-data/registry/extensions.json");
        Files.writeString(registry, "{\"schemaVersion\":99,\"extensions\":{}}");

        VectorExtensionStore.initialize(gameDirectory);

        assertFalse(VectorExtensionStore.isRegistered("preserved_extension"));
        assertEquals("keep", Files.readString(extensionDirectory.resolve("user-data.txt")));
        try (var files = Files.list(registry.getParent())) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().startsWith("extensions.corrupt-")));
        }
    }


    @Test
    void disableAndReenablePreserveIndividualPermissionChoices() {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "lifecycle_extension", "Lifecycle", "1.0.0", Map.of("hud_notify", "Notifications.")
        ));
        assertTrue(VectorExtensionStore.approveExtension("lifecycle_extension"));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("lifecycle_extension", "hud_notify", true));

        assertTrue(VectorExtensionStore.disableExtension("lifecycle_extension"));
        assertEquals("disabled", VectorExtensionStore.getStatus("lifecycle_extension"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("lifecycle_extension"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("lifecycle_extension", "hud_notify"));

        assertTrue(VectorExtensionStore.enableExtension("lifecycle_extension"));
        assertEquals("installed", VectorExtensionStore.getStatus("lifecycle_extension"));
        assertTrue(VectorPermissionStore.isExtensionPermissionEnabled("lifecycle_extension", "hud_notify"));
    }

    @Test
    void uninstallMovesExtensionFilesToBackupAndRemovesItsPermissions() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "remove_extension", "Remove me", "1.0.0", Map.of("hud_notify", "Notifications.")
        ));
        assertTrue(VectorExtensionStore.approveExtension("remove_extension"));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("remove_extension", "hud_notify", true));
        Path extensionDirectory = VectorExtensionStore.getExtensionDirectory("remove_extension");
        Files.writeString(extensionDirectory.resolve("user-data.txt"), "preserve this");

        assertTrue(VectorExtensionStore.uninstallExtension("remove_extension"));

        assertFalse(VectorExtensionStore.isRegistered("remove_extension"));
        assertFalse(VectorPermissionStore.getExtensionIds().contains("remove_extension"));
        assertFalse(Files.exists(extensionDirectory));
        Path backups = gameDirectory.resolve("vector-data/backups/extensions");
        try (var entries = Files.list(backups)) {
            Path backup = entries.filter(path -> path.getFileName().toString().startsWith("remove_extension-"))
                    .findFirst().orElseThrow();
            assertEquals("preserve this", Files.readString(backup.resolve("user-data.txt")));
            assertTrue(Files.isRegularFile(backup.resolve("manifest.json")));
        }
    }


    @Test
    void restoringBackupRequiresFreshApprovalAndResetsAllCapabilities() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "restore_extension", "Restore me", "1.2.0", Map.of("hud_notify", "Notifications.")
        ));
        assertTrue(VectorExtensionStore.approveExtension("restore_extension"));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("restore_extension", "hud_notify", true));
        Path extensionDirectory = VectorExtensionStore.getExtensionDirectory("restore_extension");
        Path persistentData = extensionDirectory.resolve("data");
        Files.createDirectories(persistentData);
        Files.writeString(persistentData.resolve("user-data.txt"), "keep this data");

        assertTrue(VectorExtensionStore.uninstallExtension("restore_extension"));
        Path backups = gameDirectory.resolve("vector-data/backups/extensions");
        Path backup;
        try (var entries = Files.list(backups)) {
            backup = entries.filter(path -> path.getFileName().toString().startsWith("restore_extension-"))
                    .findFirst().orElseThrow();
        }

        assertTrue(VectorExtensionStore.restoreBackup(backup.getFileName().toString()));
        assertTrue(VectorExtensionStore.isRegistered("restore_extension"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("restore_extension"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("restore_extension"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("restore_extension", "hud_notify"));
        assertEquals("keep this data", Files.readString(persistentData.resolve("user-data.txt")));
        assertFalse(Files.exists(backup));

        assertTrue(VectorExtensionStore.approveExtension("restore_extension"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("restore_extension", "hud_notify"));
    }

    @Test
    void restoreRejectsUnknownManifestSchemaAndPreservesBackup() throws Exception {
        Path backup = gameDirectory.resolve("vector-data/backups/extensions/future_extension-123");
        Files.createDirectories(backup);
        Files.writeString(backup.resolve("manifest.json"),
                """
                {"schemaVersion":99,"id":"future_extension","displayName":"Future","version":"1.0","permissions":[]}
                """);
        assertFalse(VectorExtensionStore.restoreBackup(backup.getFileName().toString()));
        assertTrue(Files.exists(backup.resolve("manifest.json")));
        assertFalse(VectorExtensionStore.isRegistered("future_extension"));
    }


    @Test
    void approvalRejectsManifestVersionMismatchWithoutEnablingExtension() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "approval_check", "Approval check", "1.0.0", Map.of("hud_notify", "Notifications.")
        ));
        Path manifest = VectorExtensionStore.getExtensionDirectory("approval_check").resolve("manifest.json");
        String original = Files.readString(manifest);
        Files.writeString(manifest, original.replace("\"version\": \"1.0.0\"",
                "\"version\": \"9.9.9\""));

        assertFalse(VectorExtensionStore.approveExtension("approval_check"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("approval_check"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("approval_check"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("approval_check", "hud_notify"));
    }

    @Test
    void approvalRejectsPermissionManifestMismatch() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "permission_check", "Permission check", "1.0.0", Map.of("hud_notify", "Notifications.")
        ));
        assertTrue(VectorPermissionStore.setExtensionPermissionEnabled("permission_check", "hud_notify", true));
        assertFalse(VectorExtensionStore.approveExtension("permission_check"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("permission_check"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("permission_check"));
        assertFalse(VectorPermissionStore.isExtensionPermissionEnabled("permission_check", "hud_notify"));
    }


    @Test
    void approvalRejectsInvalidDeclarativeAutomationBeforeEnablingPackage() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "automation_check", "Automation check", "1.0.0", Map.of("hud_notify", "Notifications.")
        ));
        Path automation = VectorExtensionStore.getExtensionDirectory("automation_check")
                .resolve("automation.json");
        Files.writeString(automation, """
                {"schemaVersion":1,"id":"automation_check","trigger":"arbitrary_event",
                 "threshold":10,"cooldownSeconds":60,"action":"notify","message":"Hello"}
                """);

        assertFalse(VectorExtensionStore.approveExtension("automation_check"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("automation_check"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("automation_check"));
    }


    @Test
    void extensionDataDirectoryCannotEscapeIntoAnotherExtension() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "data_owner", "Data owner", "1.0.0", Map.of()
        ));
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "data_attacker", "Data attacker", "1.0.0", Map.of()
        ));
        Path ownerDirectory = VectorExtensionStore.getExtensionDirectory("data_owner");
        Path attackerData = VectorExtensionStore.getExtensionDirectory("data_attacker").resolve("data");
        Files.createDirectories(attackerData);
        Path ownerData = ownerDirectory.resolve("data");
        Files.createSymbolicLink(ownerData, attackerData);

        assertThrows(SecurityException.class,
                () -> VectorExtensionStore.getExtensionDataDirectory("data_owner"));
    }


    @Test
    void approvalRejectsLooseExecutableArtifactsUntilIsolatedRuntimeExists() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "executable_artifact", "Executable artifact", "1.0.0", Map.of()
        ));
        Path generatedClass = VectorExtensionStore.getExtensionDirectory("executable_artifact")
                .resolve("Generated.class");
        Files.write(generatedClass, new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});

        assertFalse(VectorExtensionStore.approveExtension("executable_artifact"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("executable_artifact"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("executable_artifact"));
        assertTrue(Files.exists(generatedClass));
    }



    @Test
    void approvalRejectsFractionalManifestSchemaVersion() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "fractional_schema", "Fractional schema", "1.0.0",
                Map.of("hud_notify", "Notifications.")
        ));
        Path manifest = VectorExtensionStore.getExtensionDirectory("fractional_schema").resolve("manifest.json");
        String content = Files.readString(manifest);
        assertTrue(content.contains("\"schemaVersion\": 1"));
        Files.writeString(manifest, content.replace("\"schemaVersion\": 1", "\"schemaVersion\": 1.5"));

        assertFalse(VectorExtensionStore.approveExtension("fractional_schema"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("fractional_schema"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("fractional_schema"));
    }

    @Test
    void fractionalRegistrySchemaIsQuarantinedWithoutDeletingExtensionFiles() throws Exception {
        Path extensionDirectory = gameDirectory.resolve("vector-data/extensions/preserved_fractional");
        Files.createDirectories(extensionDirectory);
        Path marker = extensionDirectory.resolve("user-data.txt");
        Files.writeString(marker, "keep");
        Path registry = gameDirectory.resolve("vector-data/registry/extensions.json");
        Files.writeString(registry, "{\"schemaVersion\":1.5,\"extensions\":{}}");

        VectorExtensionStore.initialize(gameDirectory);

        assertFalse(VectorExtensionStore.isRegistered("preserved_fractional"));
        assertEquals("keep", Files.readString(marker));
        try (var files = Files.list(registry.getParent())) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().startsWith("extensions.corrupt-")));
        }
    }


    @Test
    void approvalRejectsNonStringPermissionIdentifiers() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "numeric_permission", "Numeric permission", "1.0.0",
                Map.of("hud_notify", "Notifications.")
        ));
        Path manifest = VectorExtensionStore.getExtensionDirectory("numeric_permission").resolve("manifest.json");
        String content = Files.readString(manifest);
        Files.writeString(manifest, content.replace("\"id\": \"hud_notify\"", "\"id\": 123"));

        assertFalse(VectorExtensionStore.approveExtension("numeric_permission"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("numeric_permission"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("numeric_permission"));
    }

    @Test
    void approvalRejectsNonStringPermissionDescriptions() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "numeric_description", "Numeric description", "1.0.0",
                Map.of("hud_notify", "Notifications.")
        ));
        Path manifest = VectorExtensionStore.getExtensionDirectory("numeric_description").resolve("manifest.json");
        String content = Files.readString(manifest);
        Files.writeString(manifest, content.replace(
                "\"description\": \"Notifications.\"", "\"description\": 123"));

        assertFalse(VectorExtensionStore.approveExtension("numeric_description"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("numeric_description"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("numeric_description"));
    }


    @Test
    void approvalRejectsUnsupportedExtensionApiVersion() throws Exception {
        assertTrue(VectorExtensionStore.registerPendingExtension(
                "future_api", "Future API", "1.0.0", Map.of()
        ));
        Path manifest = VectorExtensionStore.getExtensionDirectory("future_api").resolve("manifest.json");
        String content = Files.readString(manifest);
        Files.writeString(manifest, content.replace("\"apiVersion\": 1", "\"apiVersion\": 2"));

        assertFalse(VectorExtensionStore.approveExtension("future_api"));
        assertEquals("pending_approval", VectorExtensionStore.getStatus("future_api"));
        assertFalse(VectorPermissionStore.isExtensionEnabled("future_api"));
    }

}
