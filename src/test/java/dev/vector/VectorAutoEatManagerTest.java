package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorAutoEatManagerTest {
    @Test
    void rejectsFoodWithAnyPossibleHarmfulStatusEffectButAllowsBeneficialEffects() {
        assertTrue(VectorAutoEatManager.isHarmfulFoodEffect(0.01f, false));
        assertFalse(VectorAutoEatManager.isHarmfulFoodEffect(0.0f, false));
        assertFalse(VectorAutoEatManager.isHarmfulFoodEffect(1.0f, true));
        assertFalse(VectorAutoEatManager.isHarmfulFoodEffect(-1.0f, true));
        assertTrue(VectorAutoEatManager.hasHarmfulFoodEffects(null));
    }

    @Test
    void recognizesConsumedSoupOrHoneyBottleRemainders() {
        assertTrue(VectorAutoEatManager.isConsumedFoodRemainder(
                "minecraft:honey_bottle", "minecraft:glass_bottle", "minecraft:glass_bottle"));
        assertTrue(VectorAutoEatManager.isConsumedFoodRemainder(
                "minecraft:mushroom_stew", "minecraft:bowl", "minecraft:bowl"));
        assertFalse(VectorAutoEatManager.isConsumedFoodRemainder(
                "minecraft:bread", "", "minecraft:bread"));
        assertFalse(VectorAutoEatManager.isConsumedFoodRemainder(
                "minecraft:honey_bottle", "minecraft:glass_bottle", "minecraft:diamond"));
        assertFalse(VectorAutoEatManager.isConsumedFoodRemainder(
                "minecraft:bowl", "minecraft:bowl", "minecraft:bowl"));
    }

    @Test
    void onlyTriggersBelowConfiguredThreshold() {
        assertTrue(VectorAutoEatManager.shouldTrigger(3, 4));
        assertFalse(VectorAutoEatManager.shouldTrigger(4, 4));
        assertFalse(VectorAutoEatManager.shouldTrigger(20, 4));
        assertFalse(VectorAutoEatManager.shouldTrigger(-1, 4));
        assertTrue(VectorAutoEatManager.shouldTrigger(9, 10));
        assertFalse(VectorAutoEatManager.shouldTrigger(10, 10));
    }

    @Test
    void clampsThresholdToValidHungerRange() {
        assertEquals(1, VectorAutoEatManager.clampThreshold(-2));
        assertEquals(4, VectorAutoEatManager.clampThreshold(4));
        assertEquals(20, VectorAutoEatManager.clampThreshold(99));
    }

    @Test
    void parsesThresholdFromSpokenRussianCommands() {
        assertEquals(4, VectorAutoEatManager.parseThreshold("следи за голодом ниже 4 единиц", 7));
        assertEquals(6, VectorAutoEatManager.parseThreshold("контролируй голод меньше 6", 4));
        assertEquals(7, VectorAutoEatManager.parseThreshold("следи за голодом", 7));
        assertEquals(4, VectorAutoEatManager.parseThreshold(
                "следи за голодом ниже к примеру 4 единиц голода", 7));
        assertEquals(10, VectorAutoEatManager.parseThreshold(
                "не давай голоду опускаться ниже 10 единиц", 4));
        assertEquals(20, VectorAutoEatManager.parseThreshold("порог голода 100", 4));
        assertEquals(10, VectorAutoEatManager.parseThreshold(
                "создай модуль: следи за моим голодом ниже 10 единиц голода, "
                        + "возьми любую еду из инвентаря и съешь до полного", 4));
        assertEquals(7, VectorAutoEatManager.parseThreshold("не следи за голодом", 7));
    }

    @Test
    void recognizesNaturalLanguageAutoEatRulesButNotAdviceQuestions() {
        String moduleRequest = "создай модуль: следи за моим голодом ниже 10 единиц голода, "
                + "возьми любую еду из инвентаря и съешь до полного";
        assertTrue(VectorAutoEatManager.isModuleCreationRequest(moduleRequest));
        assertFalse(VectorAutoEatManager.isEnableRequest(moduleRequest));
        assertFalse(VectorAutoEatManager.isThresholdUpdateRequest(moduleRequest));
        assertFalse(VectorAutoEatManager.isDisableRequest(moduleRequest));
        assertTrue(VectorAutoEatManager.isEnableRequest(
                "не давай голоду опускаться ниже 10, автоматически съедай еду до полного"));
        assertTrue(VectorAutoEatManager.isEnableRequest(
                "следи за голодом и установи порог 10"));
        assertTrue(VectorAutoEatManager.isThresholdUpdateRequest(
                "следи за голодом и установи порог 10"));
        assertTrue(VectorAutoEatManager.isEnableRequest(
                "не допускай, чтобы голод опускался ниже 10"));
        assertTrue(VectorAutoEatManager.isEnableRequest("следи за голодом"));
        assertTrue(VectorAutoEatManager.isThresholdUpdateRequest("установи порог голода 10"));
        assertFalse(VectorAutoEatManager.isEnableRequest("как мне быстро спустить мой голод?"));
        assertTrue(VectorAutoEatManager.isDisableRequest("выключи автопоедание"));
        assertTrue(VectorAutoEatManager.isDisableRequest("не следи за голодом"));
    }
}
