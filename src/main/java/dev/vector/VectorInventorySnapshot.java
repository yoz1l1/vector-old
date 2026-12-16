package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;

import java.util.ArrayList;
import java.util.List;

/**
 * Bounded inventory view. Contains only slot numbers, registry item IDs and stack counts.
 * No ItemStack, NBT, components, names, or mutable Minecraft objects cross the worker boundary.
 */
public record VectorInventorySnapshot(List<Slot> slots, int selectedSlot) {
    public static final int MAX_SLOTS = 41;
    public static final int MAX_ITEM_ID_LENGTH = 128;
    public static final int FIRST_ARMOR_SLOT = 36;
    public static final int LAST_ARMOR_SLOT = 39;
    public static final int OFFHAND_SLOT = 40;

    public record Slot(int slot, String itemId, int count) {
        public Slot {
            if (slot < 0 || slot >= MAX_SLOTS) throw new IllegalArgumentException("slot out of range");
            if (itemId == null || itemId.length() < 3 || itemId.length() > MAX_ITEM_ID_LENGTH
                    || !itemId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                throw new IllegalArgumentException("invalid item registry ID");
            }
            if (count < 1 || count > 99) throw new IllegalArgumentException("count out of range");
        }
    }

    public VectorInventorySnapshot(List<Slot> slots) {
        this(slots, 0);
    }

    public VectorInventorySnapshot {
        if (selectedSlot < 0 || selectedSlot > 8) throw new IllegalArgumentException("selectedSlot out of range");
        if (slots == null || slots.size() > MAX_SLOTS) throw new IllegalArgumentException("too many inventory slots");
        slots = List.copyOf(slots);
    }

    /** Maximum aggregate count represented by this bounded snapshot. */
    public static final int MAX_TOTAL_ITEM_COUNT = MAX_SLOTS * 99;

    /**
     * Returns the total count for one exact namespaced registry ID across the
     * player's own occupied inventory slots. No display names or other players
     * are consulted.
     */
    public int countItem(String itemId) {
        if (itemId == null || itemId.isBlank()) return 0;
        int total = 0;
        for (Slot slot : slots) {
            if (itemId.equals(slot.itemId())) total += slot.count();
        }
        return total;
    }

    /** True only when the currently selected hotbar slot contains this exact item ID. */
    public boolean selectedItemIs(String itemId) {
        if (itemId == null || itemId.isBlank()) return false;
        for (Slot slot : slots) {
            if (slot.slot() == selectedSlot) return itemId.equals(slot.itemId());
        }
        return false;
    }

    /** True only when the exact item ID is in the player's offhand slot. */
    public boolean offhandItemIs(String itemId) {
        return itemInSlot(OFFHAND_SLOT, itemId);
    }

    /** True only when the exact item ID is worn in one of the four armor slots. */
    public boolean armorItemEquipped(String itemId) {
        if (itemId == null || itemId.isBlank()) return false;
        for (int slot = FIRST_ARMOR_SLOT; slot <= LAST_ARMOR_SLOT; slot++) {
            if (itemInSlot(slot, itemId)) return true;
        }
        return false;
    }

    private boolean itemInSlot(int targetSlot, String itemId) {
        if (itemId == null || itemId.isBlank()) return false;
        for (Slot slot : slots) {
            if (slot.slot() == targetSlot) return itemId.equals(slot.itemId());
        }
        return false;
    }

    /** Captures occupied slots only, on the Minecraft client thread. */
    public static VectorInventorySnapshot capture(MinecraftClient client) {
        if (client == null || client.player == null) return null;
        var inventory = client.player.getInventory();
        int size = Math.min(inventory.size(), MAX_SLOTS);
        List<Slot> occupied = new ArrayList<>();
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack == null || stack.isEmpty()) continue;
            String itemId = Registries.ITEM.getId(stack.getItem()).toString();
            occupied.add(new Slot(slot, itemId, Math.min(99, stack.getCount())));
        }
        return new VectorInventorySnapshot(occupied, Math.max(0, Math.min(8, inventory.selectedSlot)));
    }
}
