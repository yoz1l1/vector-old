package dev.vector;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VectorInventorySnapshotTest {
    @Test
    void acceptsBoundedOccupiedSlotValues() {
        var snapshot = new VectorInventorySnapshot(List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:stone", 64),
                new VectorInventorySnapshot.Slot(40, "minecraft:diamond", 1)), 4);
        assertEquals(2, snapshot.slots().size());
        assertEquals("minecraft:stone", snapshot.slots().get(0).itemId());
        assertEquals(4, snapshot.selectedSlot());
    }

    @Test
    void rejectsInvalidSlotItemAndCountValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new VectorInventorySnapshot.Slot(41, "minecraft:stone", 1));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorInventorySnapshot.Slot(0, "../stone", 1));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorInventorySnapshot.Slot(0, "minecraft:stone", 100));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorInventorySnapshot(List.of(), 9));
    }

    @Test
    void countsExactItemIdsAcrossOccupiedSlotsOnly() {
        var snapshot = new VectorInventorySnapshot(List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:diamond", 3),
                new VectorInventorySnapshot.Slot(9, "minecraft:stone", 64),
                new VectorInventorySnapshot.Slot(10, "minecraft:diamond", 2),
                new VectorInventorySnapshot.Slot(40, "example:diamond", 7)), 0);

        assertEquals(5, snapshot.countItem("minecraft:diamond"));
        assertEquals(7, snapshot.countItem("example:diamond"));
        assertEquals(0, snapshot.countItem("minecraft:emerald"));
        assertEquals(0, snapshot.countItem(null));
        assertEquals(VectorInventorySnapshot.MAX_SLOTS * 99,
                VectorInventorySnapshot.MAX_TOTAL_ITEM_COUNT);
    }

    @Test
    void selectedItemLookupUsesOnlyTheCurrentlySelectedHotbarSlot() {
        var selectedBow = new VectorInventorySnapshot(List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:diamond", 3),
                new VectorInventorySnapshot.Slot(4, "minecraft:bow", 1),
                new VectorInventorySnapshot.Slot(5, "minecraft:gold_ingot", 12)), 4);

        assertTrue(selectedBow.selectedItemIs("minecraft:bow"));
        assertFalse(selectedBow.selectedItemIs("minecraft:diamond"));
        assertFalse(selectedBow.selectedItemIs("minecraft:gold_ingot"));
        assertFalse(selectedBow.selectedItemIs("minecraft:crossbow"));
        assertFalse(selectedBow.selectedItemIs(null));

        var emptySelectedSlot = new VectorInventorySnapshot(List.of(
                new VectorInventorySnapshot.Slot(0, "minecraft:diamond", 3),
                new VectorInventorySnapshot.Slot(5, "minecraft:gold_ingot", 12)), 4);
        assertFalse(emptySelectedSlot.selectedItemIs("minecraft:diamond"));
    }

    @Test
    void offhandAndArmorLookupsUseOnlyTheirDedicatedPlayerSlots() {
        var equipped = new VectorInventorySnapshot(List.of(
                new VectorInventorySnapshot.Slot(12, "minecraft:shield", 1),
                new VectorInventorySnapshot.Slot(37, "minecraft:elytra", 1),
                new VectorInventorySnapshot.Slot(40, "minecraft:totem_of_undying", 1)), 0);

        assertTrue(equipped.armorItemEquipped("minecraft:elytra"));
        assertFalse(equipped.armorItemEquipped("minecraft:shield"));
        assertTrue(equipped.offhandItemIs("minecraft:totem_of_undying"));
        assertFalse(equipped.offhandItemIs("minecraft:shield"));
        assertFalse(equipped.offhandItemIs(null));

        var shieldInInventory = new VectorInventorySnapshot(List.of(
                new VectorInventorySnapshot.Slot(12, "minecraft:shield", 1)), 0);
        assertFalse(shieldInInventory.offhandItemIs("minecraft:shield"));
        assertFalse(shieldInInventory.armorItemEquipped("minecraft:shield"));
    }

    @Test
    void snapshotCopiesItsSlotList() {
        List<VectorInventorySnapshot.Slot> source = new ArrayList<>();
        source.add(new VectorInventorySnapshot.Slot(0, "minecraft:stone", 1));
        var snapshot = new VectorInventorySnapshot(source);
        source.clear();
        assertEquals(1, snapshot.slots().size());
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.slots().add(new VectorInventorySnapshot.Slot(1, "minecraft:dirt", 1)));
    }
}
