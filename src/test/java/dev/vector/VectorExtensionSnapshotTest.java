package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorExtensionSnapshotTest {
    @Test
    void exposesOnlyTheSupportedTriggerComparisons() {
        var snapshot = new VectorExtensionSnapshot(7, 5.5f, 18, 5);

        assertTrue(snapshot.matchesTrigger("hunger_below", 10));
        assertFalse(snapshot.matchesTrigger("hunger_below", 7));
        assertTrue(snapshot.matchesTrigger("health_below", 6));
        assertFalse(snapshot.matchesTrigger("health_below", 5));
        assertTrue(snapshot.matchesTrigger("health_at_most", 6));
        assertFalse(snapshot.matchesTrigger("health_at_most", 5));
        assertTrue(snapshot.matchesTrigger("durability_below", 20));
        assertFalse(snapshot.matchesTrigger("durability_below", 18));
        assertFalse(snapshot.matchesTrigger("run_command", 1));
        assertTrue(snapshot.matchesTrigger("experience_level_below", 6));
        assertFalse(snapshot.matchesTrigger("experience_level_below", 5));
        assertFalse(snapshot.matchesTrigger("air_below", 299));
        assertFalse(snapshot.matchesTrigger(null, 1));
    }

    @Test
    void saturationTriggerUsesIndependentBoundedFoodSaturationValue() {
        var snapshot = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 0,
                true, false, false, false, false, false, false, false, false,
                0, 0, 0, 0, 64, 0, 0, 2.5f);

        assertTrue(snapshot.matchesTrigger("saturation_below", 3));
        assertFalse(snapshot.matchesTrigger("saturation_below", 2));
        assertFalse(snapshot.matchesTrigger("saturation_below", 1));
        assertFalse(new VectorExtensionSnapshot(20, 20.0f, -1)
                .matchesTrigger("saturation_below", 3));
        assertFalse(snapshot.matchesTrigger("saturation_below", 21));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(
                20, 20.0f, -1, 0, 300, 6000, false, false, 4, 0,
                true, false, false, false, false, false, false, false, false,
                0, 0, 0, 0, 64, 0, 0, 20.1f));
    }

    @Test
    void airSupplyTriggerUsesBoundedRemainingAirValue() {
        var snapshot = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 40);
        assertTrue(snapshot.matchesTrigger("air_below", 41));
        assertFalse(snapshot.matchesTrigger("air_below", 40));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorExtensionSnapshot(20, 20.0f, -1, 0, 301));
    }

    @Test
    void worldTimeTriggerUsesDayTimeAndDoesNotTriggerWithoutWorldData() {
        var snapshot = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 12000);
        assertTrue(snapshot.matchesTrigger("world_time_below", 13000));
        assertFalse(snapshot.matchesTrigger("world_time_below", 12000));
        var noWorld = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300);
        assertFalse(noWorld.matchesTrigger("world_time_below", 13000));
        assertThrows(IllegalArgumentException.class,
                () -> new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 24000));
    }

    @Test
    void worldTimePeriodTriggerUsesDocumentedBoundaries() {
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 0).matchesTrigger("world_time_period", 0));
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 999).matchesTrigger("world_time_period", 0));
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 1000).matchesTrigger("world_time_period", 1));
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 11999).matchesTrigger("world_time_period", 1));
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 12000).matchesTrigger("world_time_period", 2));
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 12999).matchesTrigger("world_time_period", 2));
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 13000).matchesTrigger("world_time_period", 3));
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 23999).matchesTrigger("world_time_period", 3));
        assertFalse(new VectorExtensionSnapshot(20, 20.0f, -1).matchesTrigger("world_time_period", 0));
        assertFalse(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000).matchesTrigger("world_time_period", 4));
    }

    @Test
    void worldDimensionTriggerMatchesOnlyVanillaDimensions() {
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 0).matchesTrigger("world_dimension", 0));
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 1).matchesTrigger("world_dimension", 1));
        assertTrue(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 2).matchesTrigger("world_dimension", 2));
        assertFalse(new VectorExtensionSnapshot(20, 20.0f, -1).matchesTrigger("world_dimension", 0));
        assertFalse(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, -1).matchesTrigger("world_dimension", 0));
        assertFalse(new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, -1).matchesTrigger("world_dimension", 3));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(20, 20.0f, -1,
                0, 300, 6000, false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 3));
    }

    @Test
    void biomeCategoryTriggerMatchesOnlyRecognizedCategories() {
        var desert = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0);
        assertTrue(desert.matchesTrigger("biome_category", 0));
        assertFalse(desert.matchesTrigger("biome_category", 1));
        assertFalse(new VectorExtensionSnapshot(20, 20.0f, -1).matchesTrigger("biome_category", 0));
        assertFalse(desert.matchesTrigger("biome_category", 13));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(20, 20.0f, -1,
                0, 300, 6000, false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 13));

        assertEquals(0, VectorExtensionSnapshot.classifyBiomeId("minecraft:desert"));
        assertEquals(1, VectorExtensionSnapshot.classifyBiomeId("minecraft:bamboo_jungle"));
        assertEquals(2, VectorExtensionSnapshot.classifyBiomeId("minecraft:deep_ocean"));
        assertEquals(3, VectorExtensionSnapshot.classifyBiomeId("minecraft:snowy_plains"));
        assertEquals(4, VectorExtensionSnapshot.classifyBiomeId("minecraft:dark_forest"));
        assertEquals(5, VectorExtensionSnapshot.classifyBiomeId("minecraft:sunflower_plains"));
        assertEquals(6, VectorExtensionSnapshot.classifyBiomeId("minecraft:savanna"));
        assertEquals(7, VectorExtensionSnapshot.classifyBiomeId("minecraft:mangrove_swamp"));
        assertEquals(8, VectorExtensionSnapshot.classifyBiomeId("minecraft:eroded_badlands"));
        assertEquals(9, VectorExtensionSnapshot.classifyBiomeId("minecraft:old_growth_pine_taiga"));
        assertEquals(10, VectorExtensionSnapshot.classifyBiomeId("minecraft:mushroom_fields"));
        assertEquals(11, VectorExtensionSnapshot.classifyBiomeId("minecraft:crimson_forest"));
        assertEquals(12, VectorExtensionSnapshot.classifyBiomeId("minecraft:end_highlands"));
        assertEquals(VectorExtensionSnapshot.NO_BIOME_DATA,
                VectorExtensionSnapshot.classifyBiomeId("example:desert"));
        assertEquals(VectorExtensionSnapshot.NO_BIOME_DATA,
                VectorExtensionSnapshot.classifyBiomeId(null));
    }

    @Test
    void weatherTriggersReflectRainAndThunderFlags() {
        var raining = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000, true, false);
        assertTrue(raining.matchesTrigger("weather_raining", 1));
        assertFalse(raining.matchesTrigger("weather_thundering", 1));
        assertFalse(raining.matchesTrigger("weather_raining", 0));

        var thunder = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000, true, true);
        assertTrue(thunder.matchesTrigger("weather_thundering", 1));
        var clear = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000, false, false);
        assertTrue(clear.matchesTrigger("weather_clear", 1));
        assertFalse(raining.matchesTrigger("weather_clear", 1));
        assertFalse(thunder.matchesTrigger("weather_clear", 1));
    }

    @Test
    void selectedHotbarSlotTriggerMatchesOnlyTheExplicitSlot() {
        var selected = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300,
                6000, false, false, 4);
        assertTrue(selected.matchesTrigger("selected_hotbar_slot", 4));
        assertFalse(selected.matchesTrigger("selected_hotbar_slot", 3));
        assertFalse(selected.matchesTrigger("selected_hotbar_slot", 9));
        var unavailable = new VectorExtensionSnapshot(20, 20.0f, -1, 0);
        assertFalse(unavailable.matchesTrigger("selected_hotbar_slot", 0));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(
                20, 20.0f, -1, 0, 300, 6000, false, false, 9));
    }

    @Test
    void selectedHotbarItemCountTriggerUsesOnlySelectedStackCount() {
        var selected = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300,
                6000, false, false, 4, 3);
        assertTrue(selected.matchesTrigger("selected_hotbar_item_count_below", 4));
        assertFalse(selected.matchesTrigger("selected_hotbar_item_count_below", 3));
        assertFalse(selected.matchesTrigger("selected_hotbar_item_count_below", 0));
        var emptySlot = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300,
                6000, false, false, 4, 0);
        assertTrue(emptySlot.matchesTrigger("selected_hotbar_item_count_below", 1));
        assertTrue(emptySlot.matchesTrigger("selected_hotbar_item_empty", 1));
        assertFalse(selected.matchesTrigger("selected_hotbar_item_empty", 1));
        var unavailable = new VectorExtensionSnapshot(20, 20.0f, -1, 0);
        assertFalse(unavailable.matchesTrigger("selected_hotbar_item_count_below", 1));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(
                20, 20.0f, -1, 0, 300, 6000, false, false, 4, 100));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(
                20, 20.0f, -1, 0, 300, 6000, false, false, -1, 2));
    }

    @Test
    void playerOnGroundTriggerMatchesOnlyEnabledGroundState() {
        var grounded = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true);
        var airborne = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, false);
        assertTrue(grounded.matchesTrigger("player_on_ground", 1));
        assertFalse(grounded.matchesTrigger("player_on_ground", 0));
        assertFalse(airborne.matchesTrigger("player_on_ground", 1));
    }

    @Test
    void playerSprintingTriggerMatchesOnlySprintingState() {
        var sprinting = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, true);
        var walking = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, false);
        assertTrue(sprinting.matchesTrigger("player_sprinting", 1));
        assertFalse(sprinting.matchesTrigger("player_sprinting", 0));
        assertFalse(walking.matchesTrigger("player_sprinting", 1));
    }

    @Test
    void movementStateTriggersCoverSneakingSwimmingWaterAndClimbing() {
        var state = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, false,
                true, true, true, true);
        assertTrue(state.matchesTrigger("player_sneaking", 1));
        assertTrue(state.matchesTrigger("player_swimming", 1));
        assertTrue(state.matchesTrigger("player_in_water", 1));
        assertTrue(state.matchesTrigger("player_climbing", 1));
        assertFalse(state.matchesTrigger("player_sneaking", 0));
        var inactive = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, false);
        assertFalse(inactive.matchesTrigger("player_sneaking", 1));
        assertFalse(inactive.matchesTrigger("player_swimming", 1));
        assertFalse(inactive.matchesTrigger("player_in_water", 1));
        assertFalse(inactive.matchesTrigger("player_climbing", 1));
    }

    @Test
    void glidingLavaAndWetStateTriggersAreIndependent() {
        var state = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, false,
                false, false, false, false, true, true, true);
        assertTrue(state.matchesTrigger("player_fall_flying", 1));
        assertTrue(state.matchesTrigger("player_in_lava", 1));
        assertTrue(state.matchesTrigger("player_wet", 1));
        assertFalse(state.matchesTrigger("player_fall_flying", 0));
        var inactive = new VectorExtensionSnapshot(20, 20.0f, -1, 0,
                300, 6000, false, false, 4, 3, true, false);
        assertFalse(inactive.matchesTrigger("player_fall_flying", 1));
        assertFalse(inactive.matchesTrigger("player_in_lava", 1));
        assertFalse(inactive.matchesTrigger("player_wet", 1));
    }

    @Test
    void missingDurabilityDataDoesNotTrigger() {
        var snapshot = new VectorExtensionSnapshot(20, 20.0f,
                VectorExtensionSnapshot.NO_DURABILITY_DATA);

        assertFalse(snapshot.matchesTrigger("durability_below", 99));
    }

    @Test
    void rejectsValuesOutsideSnapshotContract() {
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(21, 20.0f, 50));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(10, Float.NaN, 50));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(10, 20.0f, 101));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(10, 20.0f, -1, 21864));
    }

    @Test
    void inventoryOccupancyTriggersUseBoundedOccupiedSlotCount() {
        var empty = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 0, true, false, false, false, false, false,
                false, false, false, 0);
        assertTrue(empty.matchesTrigger("inventory_empty", 1));
        assertTrue(empty.matchesTrigger("inventory_occupied_slots_below", 1));
        assertFalse(empty.matchesTrigger("inventory_occupied_slots_below", 0));

        var partlyFilled = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 0, 1, true, false, false, false, false, false,
                false, false, false, 12);
        assertFalse(partlyFilled.matchesTrigger("inventory_empty", 1));
        assertTrue(partlyFilled.matchesTrigger("inventory_occupied_slots_below", 13));
        assertFalse(partlyFilled.matchesTrigger("inventory_occupied_slots_below", 12));
        assertTrue(partlyFilled.matchesTrigger("inventory_occupied_slots_below", 41));

        var unavailable = new VectorExtensionSnapshot(20, 20.0f, -1);
        assertFalse(unavailable.matchesTrigger("inventory_empty", 1));
        assertFalse(unavailable.matchesTrigger("inventory_occupied_slots_below", 41));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(
                20, 20.0f, -1, 0, 300, 6000, false, false, 0, 0, true, false,
                false, false, false, false, false, false, false, 42));
    }


    @Test
    void playerAltitudeTriggerUsesBoundedHeightAndUnavailableSentinel() {
        var low = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 4, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0, -32);
        var high = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 4, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0, 128);
        var unavailable = new VectorExtensionSnapshot(20, 20.0f, -1);

        assertTrue(low.matchesTrigger("player_y_below", -31));
        assertFalse(low.matchesTrigger("player_y_below", -32));
        assertTrue(high.matchesTrigger("player_y_below", 129));
        assertFalse(high.matchesTrigger("player_y_below", 128));
        assertFalse(unavailable.matchesTrigger("player_y_below", 64));
        assertFalse(low.matchesTrigger("player_y_below", 2049));
        assertTrue(low.matchesTrigger("player_y_above", -33));
        assertFalse(low.matchesTrigger("player_y_above", -32));
        assertTrue(high.matchesTrigger("player_y_above", 127));
        assertFalse(high.matchesTrigger("player_y_above", 128));
        assertFalse(unavailable.matchesTrigger("player_y_above", 64));
        assertFalse(low.matchesTrigger("player_y_above", -2049));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(
                20, 20.0f, -1, 0, 300, 6000, false, false, 4, 0, true, false,
                false, false, false, false, false, false, false, 0, 0, 0, 0, 2049));
    }

    @Test
    void horizontalCoordinateTriggersUseBoundedBlockCoordinatesAndUnavailableSentinels() {
        var snapshot = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 4, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0, 64, -1200, 2400);
        var unavailable = new VectorExtensionSnapshot(20, 20.0f, -1);

        assertTrue(snapshot.matchesTrigger("player_x_below", -1199));
        assertFalse(snapshot.matchesTrigger("player_x_below", -1200));
        assertTrue(snapshot.matchesTrigger("player_x_above", -1201));
        assertFalse(snapshot.matchesTrigger("player_x_above", -1200));
        assertTrue(snapshot.matchesTrigger("player_z_below", 2401));
        assertFalse(snapshot.matchesTrigger("player_z_below", 2400));
        assertTrue(snapshot.matchesTrigger("player_z_above", 2399));
        assertFalse(snapshot.matchesTrigger("player_z_above", 2400));
        assertFalse(unavailable.matchesTrigger("player_x_below", 0));
        assertFalse(unavailable.matchesTrigger("player_z_above", 0));
        assertFalse(snapshot.matchesTrigger("player_x_above", 30_000_001));
        assertFalse(snapshot.matchesTrigger("player_z_below", -30_000_001));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(
                20, 20.0f, -1, 0, 300, 6000, false, false, 4, 0, true, false,
                false, false, false, false, false, false, false, 0, 0, 0, 0, 64,
                30_000_001, 0));
    }

    @Test
    void structureCategoryTriggerMatchesOnlyRecognizedLoadedStructureData() {
        var village = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 4, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 0);
        var ancientCity = new VectorExtensionSnapshot(20, 20.0f, -1, 0, 300, 6000,
                false, false, 4, 0, true, false, false, false, false, false,
                false, false, false, 0, 0, 0, 16);
        var unavailable = new VectorExtensionSnapshot(20, 20.0f, -1);

        assertTrue(village.matchesTrigger("structure_category", 0));
        assertFalse(village.matchesTrigger("structure_category", 1));
        assertTrue(ancientCity.matchesTrigger("structure_category", 16));
        assertFalse(unavailable.matchesTrigger("structure_category", 0));
        assertFalse(village.matchesTrigger("structure_category", 17));
        assertThrows(IllegalArgumentException.class, () -> new VectorExtensionSnapshot(
                20, 20.0f, -1, 0, 300, 6000, false, false, 4, 0, true, false,
                false, false, false, false, false, false, false, 0, 0, 0, 17));
    }

    @Test
    void playerStatusSnapshotRedactsWorldPositionAndInventoryFields() {
        var full = new VectorExtensionSnapshot(7, 8.5f, 50, 7, 240, 6500,
                true, true, 4, 8,
                false, true, true, true, true, true, true, true, true,
                12, 1, 5, 16, 64, 100, -200, 3.5f);

        var status = full.forPlayerStatusRead();

        assertEquals(7, status.foodLevel());
        assertEquals(8.5f, status.health());
        assertEquals(50, status.lowestEquippedDurabilityPercent());
        assertEquals(7, status.experienceLevel());
        assertEquals(240, status.airSupply());
        assertEquals(3.5f, status.foodSaturation());
        assertFalse(status.onGround());
        assertTrue(status.sprinting());
        assertTrue(status.sneaking());
        assertTrue(status.swimming());
        assertEquals(VectorExtensionSnapshot.NO_WORLD_TIME_DATA, status.worldTime());
        assertFalse(status.raining());
        assertFalse(status.thundering());
        assertEquals(-1, status.selectedHotbarSlot());
        assertEquals(-1, status.selectedHotbarItemCount());
        assertEquals(-1, status.inventoryOccupiedSlots());
        assertEquals(VectorExtensionSnapshot.NO_DIMENSION_DATA, status.dimension());
        assertEquals(VectorExtensionSnapshot.NO_BIOME_DATA, status.biomeCategory());
        assertEquals(VectorExtensionSnapshot.NO_STRUCTURE_DATA, status.structureCategory());
        assertEquals(VectorExtensionSnapshot.NO_PLAYER_Y_DATA, status.playerY());
        assertEquals(VectorExtensionSnapshot.NO_PLAYER_XZ_DATA, status.playerX());
        assertEquals(VectorExtensionSnapshot.NO_PLAYER_XZ_DATA, status.playerZ());
        assertFalse(status.matchesTrigger("world_dimension", 1));
        assertFalse(status.matchesTrigger("inventory_empty", 1));
        assertFalse(status.matchesTrigger("player_y_below", 100));
    }

    @Test
    void snapshotIsAnImmutableScalarRecordWithoutGameObjectAccessors() {
        var snapshot = new VectorExtensionSnapshot(12, 18.0f, 75);

        assertEquals(12, snapshot.foodLevel());
        assertEquals(18.0f, snapshot.health());
        assertEquals(75, snapshot.lowestEquippedDurabilityPercent());
        assertEquals(VectorExtensionSnapshot.NO_EXPERIENCE_DATA, snapshot.experienceLevel());
        assertFalse(snapshot.matchesTrigger("experience_level_below", 10));
        assertEquals(27, VectorExtensionSnapshot.class.getRecordComponents().length);
    }
}
