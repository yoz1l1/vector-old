package dev.vector;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;

public final class VectorClient implements ClientModInitializer {
    private static KeyBinding pushToTalkKey;
    private static KeyBinding menuKey;
    private static KeyBinding phoneKey;
    private static KeyBinding toolsKey;
    private static boolean recording;
    private static boolean pushToTalkWasPressed;
    private VoiceInput voiceInput;

    public static void rebindPushToTalk(int keyCode) {
        VectorConfig.pushToTalkKey = keyCode;
        if (pushToTalkKey != null) {
            pushToTalkKey.setBoundKey(InputUtil.Type.KEYSYM.createFromCode(keyCode));
            KeyBinding.updateKeysByCode();
        }
        VectorConfig.save();
    }

    public static void rebindMenu(int keyCode) {
        VectorConfig.menuKey = keyCode;
        if (menuKey != null) {
            menuKey.setBoundKey(InputUtil.Type.KEYSYM.createFromCode(keyCode));
            KeyBinding.updateKeysByCode();
        }
        VectorConfig.save();
    }

    /** Current binding from Minecraft's Options controls, not the cached VECTOR config value. */
    public static String getPhoneKeyLabel() {
        return phoneKey == null ? "P" : phoneKey.getBoundKeyLocalizedText().getString();
    }

    public static String getPushToTalkKeyLabel() {
        return pushToTalkKey == null ? "V" : pushToTalkKey.getBoundKeyLocalizedText().getString();
    }

    public static String getMenuKeyLabel() {
        return menuKey == null ? "K" : menuKey.getBoundKeyLocalizedText().getString();
    }

    public static void rebindPhone(int keyCode) {
        VectorConfig.phoneKey = keyCode;
        if (phoneKey != null) {
            phoneKey.setBoundKey(InputUtil.Type.KEYSYM.createFromCode(keyCode));
            KeyBinding.updateKeysByCode();
        }
        VectorConfig.save();
    }

    @Override
    public void onInitializeClient() {
        VectorConfig.load(FabricLoader.getInstance().getConfigDir());
        VectorLawDatabase.initialize(FabricLoader.getInstance().getConfigDir());
        Path gameDirectory = FabricLoader.getInstance().getGameDir();
        VectorPermissionStore.initialize(gameDirectory);
        VectorExtensionStore.initialize(gameDirectory);
        VectorExtensionDraftStore.initialize(gameDirectory);
        VectorExtensionManager.initialize(gameDirectory);
        VectorExtensionWorkerRuntime.initialize(gameDirectory);
        VectorAutomationRuntime.initialize();
        // The declarative chat watcher receives only messages already delivered
        // to this client. Matching is local; raw text is never sent to an AI provider.
        ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, receptionTimestamp) -> {
            MinecraftClient current = MinecraftClient.getInstance();
            if (current.player == null) return;
            if (sender != null && sender.getId().equals(current.player.getUuid())) return;
            VectorAutomationRuntime.enqueueChatMessage(message.getString());
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) VectorAutomationRuntime.enqueueChatMessage(message.getString());
        });
        VectorMemoryStore.initialize(gameDirectory);
        VectorPhoneChatStore.initialize(gameDirectory);
        VectorConversationStore.initialize(gameDirectory);
        VectorStorageMemory.initialize(gameDirectory);
        VectorWorldTrackers.initialize(gameDirectory);
        VectorReminderManager.initialize(gameDirectory);
        VoiceOutput.refreshVoices();
        // Load the selected local model in the background before the first request.
        LocalQwenRuntime.warmupAsync();

        pushToTalkKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.vector.push_to_talk",
                InputUtil.Type.KEYSYM,
                VectorConfig.pushToTalkKey,
                "category.vector"
        ));
        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.vector.open_menu",
                InputUtil.Type.KEYSYM,
                VectorConfig.menuKey,
                "category.vector"
        ));
        phoneKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.vector.open_phone",
                InputUtil.Type.KEYSYM,
                VectorConfig.phoneKey,
                "category.vector"
        ));
        toolsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.vector.open_tools",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                "category.vector"
        ));

        Path modelPath = FabricLoader.getInstance().getConfigDir()
                .resolve("vector").resolve("vosk-model-ru");
        voiceInput = new VoiceInput(modelPath,
                text -> MinecraftClient.getInstance().execute(() -> {
                    recording = false;
                    MinecraftClient client = MinecraftClient.getInstance();
                    if (client.player != null) {
                        GameAgent.start(client, text);
                    }
                }),
                error -> MinecraftClient.getInstance().execute(() -> {
                    recording = false;
                    MinecraftClient client = MinecraftClient.getInstance();
                    if (client.player != null) {
                        VectorHud.setResponse("Ошибка распознавания: " + error);
                    }
                }));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            VectorPhoneChatStore.beginSession();
            VectorSessionContext.beginSession();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            GameAgent.onSessionEnded();
            VectorAutomationRuntime.onSessionEnded();
            VectorPhoneScreen.onSessionEnded();
            VectorAutoEatManager.onSessionEnded();
            VectorPhoneChatStore.archiveSession();
            VectorSessionContext.archiveSession();
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            GameAgent.tick(client);
            VectorPhoneScreen.tickPendingGameAgent();
            VectorStorageMemory.tick(client);
            VectorWorldTrackers.tick(client);
            VectorReminderManager.tick(client);
            VectorAutoEatManager.tick(client);
            VectorExtensionManager.tick(client);
            VectorExtensionWorkerRuntime.tick(client);
            VectorAutomationRuntime.tick(client);
            PoisonNoticeHud.tick(client);
            // Only consume the phone shortcut when no screen owns keyboard input.
            // Otherwise a typed character matching the shortcut could close the chat.
            while (phoneKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new VectorPhoneScreen());
                }
            }
            while (menuKey.wasPressed()) {
                if (client.currentScreen == null) client.setScreen(new VectorScreen());
                else if (client.currentScreen instanceof VectorScreen) client.setScreen(null);
            }
            while (toolsKey.wasPressed()) {
                if (client.currentScreen == null) client.setScreen(new VectorToolsScreen());
                else if (client.currentScreen instanceof VectorToolsScreen) client.setScreen(null);
            }

            // The phone owns text input; a held push-to-talk key must never start
            // microphone capture while the dedicated chat screen is active.
            boolean pressed = VectorConfig.voiceEnabled && client.currentScreen == null
                    && !VectorPhoneScreen.isOpen() && !VectorPhoneScreen.isRequestPending()
                    && pushToTalkKey.isPressed();
            if (pressed && !pushToTalkWasPressed && !recording) {
                VoiceOutput.stop();
                VectorHud.clear();
                recording = voiceInput.start();
                if (recording) VectorHud.playVoiceStart();
            } else if (!pressed && recording) {
                recording = false;
                voiceInput.stop();
            }
            pushToTalkWasPressed = pressed;
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            GameAgent.onSessionEnded();
            VectorAutomationRuntime.onSessionEnded();
            VectorPhoneScreen.onSessionEnded();
            VectorAutoEatManager.onSessionEnded();
            VectorPhoneChatStore.archiveSession();
            VectorSessionContext.archiveSession();
            VectorExtensionWorkerRuntime.shutdown();
            VectorExtensionManager.shutdown();
            voiceInput.close();
            PoisonNoticeHud.reset();
            VoiceOutput.stop();
            LocalQwenRuntime.shutdown();
        });

        HudRenderCallback.EVENT.register((drawContext, tickDelta) -> {
            VectorHud.render(drawContext);
            VectorToastHud.render(drawContext);
            PoisonNoticeHud.render(drawContext);
            VectorPhoneHud.render(drawContext);
            if (recording && VectorConfig.showHud) {
                long now = System.currentTimeMillis();
                int pulse = 145 + (int)(65 * (0.5 + 0.5 * Math.sin(now / 240.0)));
                int width = 136, height = 29;
                int x = (drawContext.getScaledWindowWidth() - width) / 2, y = 18;
                drawRounded(drawContext, x, y, width, height, 0xF5070C13);
                drawRounded(drawContext, x + 1, y + 1, width - 2, height - 2, 0xF51A2A38);
                drawRounded(drawContext, x + 6, y + 6, 17, 17, (pulse << 24) | 0x007A3446);
                drawRounded(drawContext, x + 12, y + 9, 5, 8, 0xFFFF788D);
                drawContext.fill(x + 10, y + 12, x + 11, y + 16, 0xFFFF788D);
                drawContext.fill(x + 18, y + 12, x + 19, y + 16, 0xFFFF788D);
                drawContext.fill(x + 10, y + 16, x + 19, y + 17, 0xFFFF788D);
                drawContext.fill(x + 14, y + 17, x + 15, y + 20, 0xFFFF788D);
                drawContext.fill(x + 12, y + 20, x + 17, y + 21, 0xFFFF788D);
                drawContext.drawText(MinecraftClient.getInstance().textRenderer,
                        Text.literal("ЗАПИСЬ"), x + 28, y + 10, 0xFFF1F6FA, false);
                drawRounded(drawContext, x + 75, y + 8, 54, 13, 0x55213C4D);
                int barsX = x + 80;
                for (int i = 0; i < 8; i++) {
                    int barHeight = 3 + (int)(Math.abs(Math.sin(now / 100.0 + i * 0.72)) * 10);
                    drawContext.fill(barsX + i * 5, y + 14 - barHeight / 2,
                            barsX + i * 5 + 2, y + 14 + (barHeight + 1) / 2,
                            i < 3 ? 0xFFFF8496 : 0xFF63D8F2);
                }
            }
        });
    }

    private static void drawRounded(net.minecraft.client.gui.DrawContext context, int x, int y,
                                    int width, int height, int color) {
        int radius = Math.min(7, height / 2);
        context.fill(x + radius, y, x + width - radius, y + height, color);
        for (int row = 0; row < radius; row++) {
            int inset = radius - 1 - (int)Math.floor(Math.sqrt(radius * radius - (radius - row - 0.5) * (radius - row - 0.5)));
            context.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
            context.fill(x + inset, y + height - row - 1, x + width - inset, y + height - row, color);
        }
    }
}
