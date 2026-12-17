package dev.vector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only summaries of resources, item stacks and enchantments in the local player's inventory. */
public final class VectorInventoryInsights {
    private static final List<String> TRACKED_RESOURCES = List.of(
            "minecraft:diamond", "minecraft:emerald", "minecraft:iron_ingot",
            "minecraft:gold_ingot", "minecraft:copper_ingot", "minecraft:netherite_scrap",
            "minecraft:ancient_debris", "minecraft:coal", "minecraft:charcoal",
            "minecraft:redstone", "minecraft:lapis_lazuli", "minecraft:quartz",
            "minecraft:amethyst_shard", "minecraft:raw_iron", "minecraft:raw_gold",
            "minecraft:raw_copper", "minecraft:obsidian", "minecraft:ender_pearl"
    );

    private VectorInventoryInsights() {}

    public record ResourceCount(String id, String name, int count) {}
    public record EnchantmentInfo(String id, String name, int level) {}

    public static List<ResourceCount> resources(MinecraftClient client) {
        if (client == null || client.player == null) return List.of();
        Map<String, ResourceCount> totals = new LinkedHashMap<>();
        for (String id : TRACKED_RESOURCES) {
            var item = Registries.ITEM.get(new net.minecraft.util.Identifier(id));
            if (item != net.minecraft.item.Items.AIR) {
                totals.put(id, new ResourceCount(id, item.getName().getString(), 0));
            }
        }

        var inventory = client.player.getInventory();
        int size = Math.min(36, inventory.size());
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack == null || stack.isEmpty()) continue;
            String id = Registries.ITEM.getId(stack.getItem()).toString();
            ResourceCount previous = totals.get(id);
            if (previous != null) {
                totals.put(id, new ResourceCount(id, previous.name(), previous.count() + stack.getCount()));
            }
        }

        return totals.values().stream()
                .filter(resource -> resource.count() > 0)
                .sorted(Comparator.comparingInt(ResourceCount::count).reversed()
                        .thenComparing(ResourceCount::name))
                .toList();
    }

    /** A copy of every occupied player inventory stack, suitable for read-only model preview. */
    public static List<ItemStack> inventoryStacks(MinecraftClient client, int limit) {
        if (client == null || client.player == null) return List.of();
        int boundedLimit = Math.max(0, Math.min(41, limit));
        List<ItemStack> result = new ArrayList<>();
        var inventory = client.player.getInventory();
        int size = Math.min(inventory.size(), 41);
        for (int slot = 0; slot < size && result.size() < boundedLimit; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack != null && !stack.isEmpty()) result.add(stack.copy());
        }
        return List.copyOf(result);
    }

    public static List<EnchantmentInfo> selectedEnchantments(MinecraftClient client) {
        if (client == null || client.player == null) return List.of();
        return enchantments(client.player.getInventory().getMainHandStack());
    }

    public static List<EnchantmentInfo> enchantments(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return List.of();
        Map<Enchantment, Integer> enchantments = EnchantmentHelper.get(stack);
        List<EnchantmentInfo> result = new ArrayList<>();
        for (Map.Entry<Enchantment, Integer> entry : enchantments.entrySet()) {
            Enchantment enchantment = entry.getKey();
            int level = Math.max(1, entry.getValue());
            String id = Registries.ENCHANTMENT.getId(enchantment).toString();
            result.add(new EnchantmentInfo(id, enchantment.getName(level).getString(), level));
        }
        result.sort(Comparator.comparing(EnchantmentInfo::name));
        return List.copyOf(result);
    }

    static boolean isTrackedResource(String itemId) {
        return itemId != null && TRACKED_RESOURCES.contains(itemId);
    }
}
