package dev.vector;

/**
 * Entry point for trusted, VECTOR-integrated extensions.
 *
 * Implementations are compiled into VECTOR itself. This interface is not a
 * sandbox for arbitrary generated Java; dynamically generated code must not
 * be loaded into the Minecraft JVM until a separate isolation mechanism exists.
 */
public interface VectorExtension {
    /** Stable ID matching the extension manifest (lowercase letters, digits, dot, underscore, hyphen). */
    String getId();

    /** Called once after the user has enabled the extension and its manifest is installed. */
    default void onEnable(VectorExtensionContext context) throws Exception {}

    /** Called when the extension is disabled or VECTOR shuts down. */
    default void onDisable(VectorExtensionContext context) throws Exception {}

    /** Called on the Minecraft client tick thread while the extension is active. */
    default void onClientTick(VectorExtensionContext context) throws Exception {}

    /** Called only after explicit subscription and the player_status_read grant. */
    default void onPlayerSnapshot(VectorExtensionContext context, VectorExtensionSnapshot snapshot) throws Exception {}

    /** Called only after explicit subscription and the inventory_read grant; contains IDs and counts from this player only. */
    default void onInventorySnapshot(VectorExtensionContext context, VectorInventorySnapshot snapshot) throws Exception {}

    /** Called only after explicit subscription and the world_info_read grant; contains bounded local world values. */
    default void onWorldSnapshot(VectorExtensionContext context, VectorWorldSnapshot snapshot) throws Exception {}
}
