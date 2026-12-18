package dev.vector;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Hand;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.screen.slot.Slot;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.Identifier;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.sound.SoundCategory;

public final class GameAgent {
    private static boolean waiting;
    private static PendingBagTransfer pendingBag;
    private static final java.util.Set<String> ALLOWED_GAME_BINDINGS = java.util.Set.of(
            "key.togglePerspective", "key.inventory", "key.chat", "key.command", "key.drop",
            "key.screenshot", "key.fullscreen", "key.advancements", "key.swapOffhand",
            "key.hotbar.1", "key.hotbar.2", "key.hotbar.3", "key.hotbar.4", "key.hotbar.5",
            "key.hotbar.6", "key.hotbar.7", "key.hotbar.8", "key.hotbar.9"
    );

    static boolean isAllowedGameBinding(String bindingId) {
        return bindingId != null && ALLOWED_GAME_BINDINGS.contains(bindingId);
    }

    private static final class PendingBagTransfer {
        final String itemName; final int targetSlot; final boolean toHand; final int originalSlot; final int hotbarSlot; int ticks;
        PendingBagTransfer(String itemName, int targetSlot, boolean toHand, int originalSlot, int hotbarSlot) {
            this.itemName=itemName; this.targetSlot=targetSlot; this.toHand=toHand;
            this.originalSlot=originalSlot; this.hotbarSlot=hotbarSlot;
        }
    }

    private GameAgent() {}

    public static boolean isBusy() {
        return waiting || pendingBag != null;
    }

    public static boolean shouldRouteFromPhone(String request) {
        return request != null && (GameActions.shouldHandleFromPhone(request)
                || isSimpleInventoryOverviewRequest(request)
                || isInventoryRelatedRequest(request)
                || isSettingsRelatedRequest(request));
    }

    public static void start(MinecraftClient client, String request) {
        // The phone appends its user and assistant messages itself; voice requests are archived here.
        boolean phoneConversation = VectorPhoneScreen.isOpen();
        String conversationId = VectorConversationStore.activeConversationId();
        if (VectorModuleRequestService.isModuleEditIntent(request)) {
            if (waiting) {
                VectorHud.setResponse("Предыдущий запрос ещё обрабатывается. Подожди его завершения.");
                return;
            }
            waiting = true;
            VectorHud.setRequest(request);
            VectorHud.setResponse("Обновляю существующий модуль. Новые разрешения не включатся автоматически.");
            boolean started = VectorModuleRequestService.edit(client, request,
                    message -> {
                        waiting = false;
                        if (!phoneConversation) recordTurnAsync(request, message, conversationId, false);
                        VectorHud.setResponse(message);
                    },
                    error -> {
                        waiting = false;
                        if (!phoneConversation) recordTurnAsync(request, error, conversationId, false);
                        VectorHud.setResponse(error);
                    });
            if (!started) waiting = false;
            return;
        }
        if (VectorModuleRequestService.isModuleIntent(request)) {
            if (waiting) {
                VectorHud.setResponse("Предыдущий запрос ещё обрабатывается. Подожди его завершения.");
                return;
            }
            waiting = true;
            VectorHud.setRequest(request);
            VectorHud.setResponse("Подготавливаю модуль. Он не включится без твоего подтверждения.");
            boolean started = VectorModuleRequestService.create(client, request,
                    client == null ? null : client.currentScreen,
                    id -> {
                        waiting = false;
                        String result = "Модуль «" + VectorExtensionStore.getDisplayName(id)
                                + "» подготовлен. Проверь список разрешений и нажми «ПРИНЯТЬ».";
                        if (!phoneConversation) recordTurnAsync(request, result, conversationId, false);
                        VectorHud.setResponse(result);
                    },
                    error -> {
                        waiting = false;
                        if (!phoneConversation) recordTurnAsync(request, error, conversationId, false);
                        VectorHud.setResponse(error);
                    });
            if (!started) waiting = false;
            return;
        }
        if (GameActions.tryHandle(client, request)) {
            String reply = VectorHud.getCurrentMessage();
            if (!phoneConversation && reply != null && !reply.isBlank())
                recordTurnAsync(request, reply, conversationId, false);
            return;
        }
        if (waiting) {
            VectorHud.setResponse("Предыдущий запрос ещё обрабатывается. Подожди его завершения.");
            return;
        }
        waiting = true;
        VectorHud.setRequest(request);
        if (isSimpleInventoryOverviewRequest(request) && VectorConfig.permissionInventory) {
            String overview = buildInventoryOverview(client);
            waiting = false;
            if (!phoneConversation) recordTurnAsync(request, overview, conversationId, false);
            VectorHud.setResponse(overview);
            return;
        }
        boolean inventoryRelated = isInventoryRelatedRequest(request);
        boolean settingsRelated = isSettingsRelatedRequest(request);
        if (inventoryRelated && !VectorConfig.permissionInventory) {
            VectorHud.setResponse("Доступ к инвентарю отключён в настройках VECTOR → Доступ."); waiting = false; return;
        }
        if (settingsRelated && !VectorConfig.permissionSettings) {
            VectorHud.setResponse("Изменение настроек игры запрещено переключателем в VECTOR → Доступ."); waiting = false; return;
        }
        String context = "ПОЛ ИГРОКА: " + ("female".equalsIgnoreCase(VectorConfig.voiceGender) ? "женский" : "мужской")
                + "\nОБРАЩЕНИЕ К ИГРОКУ: " + VectorConfig.addressTitle()
                + ". Используй это обращение уместно и не вставляй его в каждую фразу."
                + "\nЗАПРОС ИГРОКА: " + request;
        if (inventoryRelated) {
            context += "\n\n" + inventorySnapshot(client, request)
                    + "\nДля перемещения внутри личного инвентаря используй move_stack с screen_slot из снимка. "
                    + "Для быстрого переноса между личным инвентарём и уже открытым контейнером используй quick_move. "
                    + "Чтобы взять найденный предмет в основную руку, используй swap_to_hand с slot, равным его player_slot. "
                    + "Если предмет уже находится в хотбаре, можно использовать select_slot с его индексом 0..8. "
                    + "Не отвечай инструкцией для игрока, если запрос можно выполнить разрешённым действием. "
                    + "Если игрок говорит «любой», «в любой слот», «куда угодно», «на своё усмотрение» или «сам выбери», не спрашивай номер слота: выбери свободное подходящее место самостоятельно. Для move_stack можно опустить to_screen_slot, для open_bag — target_slot; исполнитель подберёт свободный слот. "
                    + "Не выдумывай индексы слотов.";
        }
        if (settingsRelated) context += "\n\n" + settingsSnapshot(client);
        context += "\n\nОпредели: это разговор, разрешённое действие с инвентарём или изменение игровой настройки. "
                + "Используй mode=chat, mode=inventory или mode=settings. Выполняй только разрешённые действия.";
        java.util.concurrent.atomic.AtomicReference<VoiceOutput.StreamingSession> speechSession =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean speechStarted = new java.util.concurrent.atomic.AtomicBoolean();
        AIService.ask(context,
                partial -> {
                    // With TTS enabled, the HUD is driven by actual audio playback progress.
                    // Without TTS, keep the normal live text stream.
                    if (!VectorConfig.ttsEnabled && partial != null && !partial.isBlank())
                        MinecraftClient.getInstance().execute(() -> VectorHud.setStreamingResponse(partial));
                },
                partial -> {
                    if (!VectorConfig.ttsEnabled || partial == null) return;
                    VoiceOutput.StreamingSession session = speechSession.get();
                    if (session == null) {
                        VoiceOutput.StreamingSession created = VoiceOutput.startStreaming();
                        if (!speechSession.compareAndSet(null, created)) {
                            created.cancel();
                            session = speechSession.get();
                        } else {
                            session = created;
                        }
                    }
                    if (!partial.isBlank()) {
                        if (speechStarted.compareAndSet(false, true))
                            MinecraftClient.getInstance().execute(VectorHud::markSpeechStarted);
                        session.append(partial);
                    }
                },
                answer -> MinecraftClient.getInstance().execute(() -> {
                    VoiceOutput.StreamingSession session = speechSession.get();
                    if (session != null) session.finish();
                    waiting = false;
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc.player == null) return;
                    String savedReply = extractAssistantMessage(answer);
                    if (!savedReply.isBlank() && (!phoneConversation || !VectorPhoneScreen.isOpen()))
                        recordTurnAsync(request, savedReply, conversationId, phoneConversation);
                    try {
                        acceptResponse(mc, answer);
                    } catch (Exception ex) {
                        VectorHud.setResponse("Не удалось обработать ответ: " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()));
                    }
                }),
                error -> MinecraftClient.getInstance().execute(() -> {
                    VoiceOutput.StreamingSession session = speechSession.get();
                    if (session != null) session.cancel();
                    waiting = false;
                    String failureReply = "Ошибка ИИ: " + error;
                    if (!phoneConversation || !VectorPhoneScreen.isOpen())
                        recordTurnAsync(request, failureReply, conversationId, phoneConversation);
                    VectorHud.setResponse(failureReply);
                    VectorHud.markSpeechFinished();
                }));
    }

    private static void recordTurnAsync(String request, String reply, String conversationId,
                                         boolean userAlreadyRecorded) {
        VectorSessionContext.recordTurn(request, reply);
        if (!userAlreadyRecorded)
            VectorConversationStore.appendMessageToConversation(conversationId, "user", request);
        VectorConversationStore.appendMessageToConversation(conversationId, "assistant", reply);
    }

    private static boolean isSimpleInventoryOverviewRequest(String request) {
        if (request == null) return false;
        String value = request.toLowerCase(java.util.Locale.ROOT);
        if (!value.contains("инвентар")) return false;
        String[] actionTerms = {"полож", "перелож", "перемест", "перенес", "достань", "вытащи",
                "возьми", "убери", "сложи", "сортир", "экип", "надень", "выброс",
                "в руку", "самый", "дорог", "гос", "цен", "свобод", "мест", "шалкер", "сумк", "сундук", "контейнер"};
        for (String term : actionTerms) if (value.contains(term)) return false;
        return value.contains("что") || value.contains("какие") || value.contains("покажи")
                || value.contains("перечисли") || value.contains("сколько");
    }

    /** Instant local answer for read-only inventory overview requests. */
    private static String buildInventoryOverview(MinecraftClient client) {
        if (client.player == null) return "Инвентарь сейчас недоступен.";
        StringBuilder out = new StringBuilder("В инвентаре: ");
        int stacks = 0;
        int totalItems = 0;
        int shown = 0;
        int remaining = 0;
        for (int i = 0; i < client.player.getInventory().size(); i++) {
            ItemStack stack = client.player.getInventory().getStack(i);
            if (stack.isEmpty()) continue;
            stacks++;
            totalItems += stack.getCount();
            if (shown < 10) {
                if (shown > 0) out.append(", ");
                out.append(stack.getName().getString());
                if (stack.getCount() > 1) out.append(" — ").append(stack.getCount());
                shown++;
            } else {
                remaining++;
            }
        }
        if (stacks == 0) return "Инвентарь пуст.";
        if (remaining > 0) out.append(" и ещё ").append(remaining).append(" стеков");
        out.append(". Всего ").append(totalItems).append(" предметов в ").append(stacks).append(" занятых слотах.");
        return out.toString();
    }

    private static boolean isInventoryRelatedRequest(String request) {
        if (request == null) return false;
        String value = request.toLowerCase(java.util.Locale.ROOT);
        String[] terms = {
                "инвентар", "предмет", "вещ", "слот", "хотбар", "сундук", "контейнер",
                "шалкер", "сумк", "полож", "перелож", "перемест", "перенес", "достань",
                "вытащи", "возьми", "убери", "сложи", "сортир", "экип", "надень",
                "выброс", "держи", "в руку", "в руке", "стак", "брон"
        };
        for (String term : terms) if (value.contains(term)) return true;
        return false;
    }

    private static boolean mentionsExternalContainer(String value) {
        String[] terms = {"сундук", "контейнер", "шалкер", "сумк", "мешок"};
        for (String term : terms) if (value.contains(term)) return true;
        return false;
    }

    private static boolean isContainerRelatedRequest(String value) {
        String[] terms = {"сундук", "контейнер", "шалкер", "сумк", "перелож", "перемест",
                "перенес", "полож", "достань", "вытащи", "возьми из", "забери из"};
        for (String term : terms) if (value.contains(term)) return true;
        return false;
    }

    private static boolean isSettingsRelatedRequest(String request) {
        if (request == null) return false;
        String value = request.toLowerCase(java.util.Locale.ROOT);
        String[] terms = {"громк", "звук", "клавиш", "кнопк", "бинд", "назнач", "перспектив"};
        for (String term : terms) if (value.contains(term)) return true;
        return false;
    }

    private static String settingsSnapshot(MinecraftClient client) {
        StringBuilder out = new StringBuilder("НАСТРОЙКИ ИГРЫ (можно менять только разрешённые параметры):\n");
        out.append("master_volume=").append(client.options.getSoundVolume(SoundCategory.MASTER)).append('\n');
        out.append("sound_categories=MASTER, MUSIC, RECORDS, WEATHER, BLOCKS, HOSTILE, NEUTRAL, PLAYERS, AMBIENT, VOICE\n");
        out.append("РАЗРЕШЁННЫЕ БИНДЫ (можно менять назначенную клавишу, но не нажимать её):\n");
        java.util.Set<String> allowedBindings = ALLOWED_GAME_BINDINGS;
        for (KeyBinding binding : client.options.allKeys) if (allowedBindings.contains(binding.getTranslationKey())) out.append(binding.getTranslationKey()).append('=').append(binding.getBoundKeyLocalizedText().getString()).append('\n');
        return out.toString();
    }

    private static String inventorySnapshot(MinecraftClient client, String request) {
        if (client.player == null) return "Инвентарь недоступен.";
        String value = request == null ? "" : request.toLowerCase(java.util.Locale.ROOT);
        boolean inspectBags = value.contains("сумк") || value.contains("шалкер") || value.contains("мешок");
        boolean mentionsContainer = mentionsExternalContainer(value);
        boolean inspectContainer = isContainerRelatedRequest(value)
                && (mentionsContainer || client.player.currentScreenHandler != client.player.playerScreenHandler);
        StringBuilder out = new StringBuilder(inspectBags
                ? "ИНВЕНТАРЬ И СОДЕРЖИМОЕ УКАЗАННЫХ СУМОК:\n"
                : "ЛИЧНЫЙ ИНВЕНТАРЬ ИГРОКА:\n");
        for (int i = 0; i < client.player.getInventory().size(); i++) {
            ItemStack stack = client.player.getInventory().getStack(i);
            if (stack.isEmpty()) continue;
            int screenSlot = findPlayerScreenSlot(client, i);
            appendStack(out, stack, "player_slot=" + i + "; screen_slot=" + screenSlot, inspectBags && isServerBag(stack));
        }

        if (inspectContainer && client.player.currentScreenHandler != client.player.playerScreenHandler) {
            out.append("\nОТКРЫТЫЙ ЭКРАН КОНТЕЙНЕРА (только просмотр, игрок открыл его сам):\n");
            int containerSlot = 0;
            for (int screenIndex = 0; screenIndex < client.player.currentScreenHandler.slots.size(); screenIndex++) {
                Slot slot = client.player.currentScreenHandler.slots.get(screenIndex);
                ItemStack stack = slot.getStack();
                if (slot.inventory == client.player.getInventory()) {
                    if (!stack.isEmpty()) appendStack(out, stack, "player_slot=" + slot.getIndex() + "; screen_slot=" + screenIndex, inspectBags && isServerBag(stack));
                    continue;
                }
                if (!stack.isEmpty()) appendStack(out, stack, "container_slot=" + containerSlot + "; screen_slot=" + screenIndex, inspectBags && isServerBag(stack));
                containerSlot++;
            }
            if (containerSlot == 0) out.append("Внешние слоты контейнера не обнаружены.\n");
        } else if (mentionsContainer) {
            out.append("\nКонтейнер не открыт. Я не открываю сундуки самостоятельно.\n");
        }
        out.append("Выбранный слот хотбара: ").append(client.player.getInventory().selectedSlot).append('\n');
        return out.toString();
    }

    private static void appendStack(StringBuilder out, ItemStack stack, String location, boolean inspectNested) {
        out.append(location)
                .append("; id=").append(Registries.ITEM.getId(stack.getItem()))
                .append("; name=").append(stack.getName().getString())
                .append("; count=").append(stack.getCount())
                .append("; rarity=").append(stack.getRarity().name())
                .append("; damage=").append(stack.getDamage()).append("/").append(stack.getMaxDamage())
                .append("; enchanted=").append(stack.hasEnchantments());
        if (stack.hasCustomName()) out.append("; custom_name=true");
        out.append('\n');
        if (stack.hasNbt()) {
            NbtCompound nbt = stack.getNbt();
            if (nbt != null) {
                NbtCompound publicValues = nbt.getCompound("PublicBukkitValues");
                if (publicValues.contains("bags:bag-name")) out.append("; bag_name=").append(publicValues.getString("bags:bag-name"));
                if (publicValues.contains("bags:bag-size")) out.append("; bag_size=").append(publicValues.getInt("bags:bag-size"));
                if (nbt.contains("CustomModelData")) out.append("; custom_model_data=").append(nbt.getInt("CustomModelData"));
                appendLoreMetadata(out, nbt);
                out.append('\n');
                if (inspectNested) appendNestedItems(out, nbt, location + "/contents", 0);
            }
        } else out.append('\n');
    }

    private static void appendLoreMetadata(StringBuilder out, NbtCompound itemNbt) {
        if (!itemNbt.contains("display", NbtElement.COMPOUND_TYPE)) return;
        NbtCompound display = itemNbt.getCompound("display");
        if (display.contains("Lore", NbtElement.LIST_TYPE))
            appendLoreList(out, display.getList("Lore", NbtElement.STRING_TYPE));
    }

    private static void appendLoreList(StringBuilder out, NbtList lore) {
        for (int i = 0; i < lore.size(); i++) {
            String raw = lore.getString(i);
            String plain = extractJsonText(raw);
            if (plain.isBlank()) plain = raw.replaceAll("[{}\\[\\]\"\\\\]", " ").replaceAll("\\s+", " ").trim();
            String lower = plain.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("стандартная цена") || lower.contains("гос цена") || lower.contains("государственная цена")) {
                out.append("; lore=").append(plain);
                java.util.regex.Matcher price = java.util.regex.Pattern
                        .compile("(?i)(?:стандартная\\s+цена|гос(?:ударственная)?\\s+цена)[^0-9]*([0-9][0-9 .,_]*)")
                        .matcher(plain);
                if (price.find()) out.append("; standard_price=").append(price.group(1).replaceAll("[^0-9]", ""));
            }
        }
    }

    private static String extractJsonText(String json) {
        if (json == null || json.isBlank()) return "";
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String part = matcher.group(1).replace("\\\\n", " ").replace("\\\"", "\"").replace("\\\\", "\\");
            if (!part.isBlank()) {
                if (result.length() > 0) result.append(' ');
                result.append(part);
            }
        }
        return result.toString().trim();
    }

    private static void appendNestedItems(StringBuilder out, NbtElement element, String path, int depth) {
        if (depth > 8) return;
        if (element instanceof NbtCompound compound) {
            if (compound.contains("id", NbtElement.STRING_TYPE)
                    && (compound.contains("Count", NbtElement.BYTE_TYPE)
                    || compound.contains("count"))) {
                String rawId = compound.getString("id");
                Identifier id = Identifier.tryParse(rawId);
                if (id != null && Registries.ITEM.containsId(id)) {
                    int count = compound.contains("Count", NbtElement.BYTE_TYPE)
                            ? compound.getByte("Count") & 0xFF : compound.getInt("count");
                    out.append("  nested_item at ").append(path)
                            .append("; id=").append(id)
                            .append("; name=").append(Registries.ITEM.get(id).getName().getString())
                            .append("; count=").append(count);
                    if (compound.contains("tag", NbtElement.COMPOUND_TYPE)) {
                        NbtCompound itemTag = compound.getCompound("tag");
                        if (itemTag.contains("CustomModelData")) out.append("; custom_model_data=").append(itemTag.getInt("CustomModelData"));
                        if (itemTag.contains("display", NbtElement.COMPOUND_TYPE)) {
                            NbtCompound display = itemTag.getCompound("display");
                            String customName = extractJsonText(display.getString("Name"));
                            if (!customName.isBlank()) out.append("; custom_name=").append(customName);
                            if (display.contains("Lore", NbtElement.LIST_TYPE))
                                appendLoreList(out, display.getList("Lore", NbtElement.STRING_TYPE));
                        }
                    }
                    out.append('\n');
                }
            }
            for (String key : compound.getKeys()) {
                NbtElement child = compound.get(key);
                if (child != null) appendNestedItems(out, child, path + "/" + key, depth + 1);
            }
        } else if (element instanceof NbtList list) {
            for (int i = 0; i < list.size(); i++) {
                appendNestedItems(out, list.get(i), path + "[" + i + "]", depth + 1);
            }
        }
    }

    private static void acceptResponse(MinecraftClient client, String raw) {
        String source = raw == null ? "" : raw.trim();
        if (source.isEmpty()) {
            VectorHud.setResponse("Нейросеть вернула пустой ответ. Попробуй ещё раз.");
            return;
        }

        // Accept JSON wrapped in Markdown fences, but do not fail the whole
        // voice interaction if a provider unexpectedly returns plain text.
        String json = source;
        if (json.startsWith("```")) {
            int firstLine = json.indexOf('\n');
            if (firstLine >= 0) json = json.substring(firstLine + 1);
            int fence = json.lastIndexOf("```");
            if (fence >= 0) json = json.substring(0, fence);
            json = json.trim();
        }
        int firstBrace = json.indexOf('{');
        int lastBrace = json.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) json = json.substring(firstBrace, lastBrace + 1);

        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                VectorHud.setResponse(source);
                return;
            }
            root = parsed.getAsJsonObject();
        } catch (Exception parseError) {
            VectorHud.setResponse(isCompletionClaim(source)
                    ? "Нейросеть не сформировала ответ. Повтори запрос."
                    : source);
            return;
        }

        String mode = root.has("mode") && root.get("mode").isJsonPrimitive()
                ? root.get("mode").getAsString() : "chat";
        String message = "";
        for (String field : new String[]{"message", "reply", "response", "text"}) {
            if (root.has(field) && root.get(field).isJsonPrimitive()) {
                message = root.get(field).getAsString().trim();
                if (!message.isBlank()) break;
            }
        }
        // The model may use the configured form of address naturally.
        // Do not inject a title into every streamed/final response.

        if (message.length() > 600) {
            int cut = message.lastIndexOf(' ', 597);
            if (cut < 300) cut = 597;
            message = message.substring(0, cut).trim() + "…";
        }

        if ("chat".equalsIgnoreCase(mode)) {
            VectorHud.setResponse(message.isBlank() || isCompletionClaim(message)
                    ? "Нейросеть не сформировала содержательный ответ. Повтори запрос."
                    : message);
            return;
        }

        boolean settings = "settings".equalsIgnoreCase(mode);
        boolean inventory = "inventory".equalsIgnoreCase(mode);
        if (settings && !VectorConfig.permissionSettings) { VectorHud.setResponse("Доступ к настройкам игры отключён."); return; }
        if (inventory && !VectorConfig.permissionInventory) { VectorHud.setResponse("Доступ к инвентарю отключён."); return; }
        if (!settings && !inventory) {
            VectorHud.setResponse(message.isBlank()
                    ? "Не удалось определить тип ответа. Попробуй сформулировать запрос иначе."
                    : message);
            return;
        }

        JsonArray actions = root.has("actions") && root.get("actions").isJsonArray()
                ? root.getAsJsonArray("actions") : null;
        if (actions == null || actions.isEmpty() || actions.size() > 4) {
            if (!message.isBlank() && !isCompletionClaim(message)) {
                VectorHud.setResponse(message);
            } else {
                VectorHud.setResponse("Не выполнено: нейросеть не прислала корректную команду. Скажи запрос ещё раз.");
            }
            return;
        }

        try {
            for (JsonElement element : actions) {
                if (!element.isJsonObject()) throw new IllegalArgumentException("Элемент команды имеет неверный формат.");
                JsonObject action = element.getAsJsonObject();
                if (settings) {
                    applyGameSetting(client, action);
                    continue;
                }

                if (!action.has("action") || !action.get("action").isJsonPrimitive())
                    throw new IllegalArgumentException("В команде не указан тип действия.");
                String type = action.get("action").getAsString();
                int slot = action.has("slot") ? action.get("slot").getAsInt() : -1;
                if ("drop_slot".equals(type)) {
                    if (!VectorConfig.permissionDrop) throw new IllegalArgumentException("Выбрасывание предметов отключено в VECTOR → Доступ.");
                    int playerSlot = action.get("slot").getAsInt();
                    boolean wholeStack = action.has("whole_stack") && action.get("whole_stack").getAsBoolean();
                    if (!dropPlayerSlot(client, playerSlot, wholeStack)) throw new IllegalArgumentException("Слот личного инвентаря должен быть в диапазоне 0..35 и содержать предмет.");
                } else if ("drop_hand".equals(type)) {
                    if (!VectorConfig.permissionDrop) throw new IllegalArgumentException("Выбрасывание предметов отключено в VECTOR → Доступ.");
                    boolean wholeStack = action.has("whole_stack") && action.get("whole_stack").getAsBoolean();
                    if (!dropPlayerSlot(client, client.player.getInventory().selectedSlot, wholeStack)) throw new IllegalArgumentException("В активной руке нет предмета.");
                } else if ("open_bag".equals(type)) {
                    int bagSlot = action.get("bag_slot").getAsInt();
                    String itemName = action.get("item_name").getAsString();
                    boolean toHand = action.has("to_hand") && action.get("to_hand").getAsBoolean();
                    int targetSlot = action.has("target_slot") ? action.get("target_slot").getAsInt() : -1;
                    beginBagTransfer(client, bagSlot, itemName, targetSlot, toHand);
                    return;
                } else if ("select_slot".equals(type)) {
                    if (slot < 0 || slot > 8) throw new IllegalArgumentException("Индекс хотбара вне диапазона 0..8.");
                    client.player.getInventory().selectedSlot = slot;
                } else if ("swap_to_hand".equals(type)) {
                    if (slot < 0 || slot > 35) throw new IllegalArgumentException("Индекс инвентаря вне диапазона 0..35.");
                    int screenSlot = -1;
                    for (int i = 0; i < client.player.currentScreenHandler.slots.size(); i++) {
                        Slot candidate = client.player.currentScreenHandler.slots.get(i);
                        if (candidate.inventory == client.player.getInventory() && candidate.getIndex() == slot) {
                            screenSlot = i;
                            break;
                        }
                    }
                    if (screenSlot < 0) throw new IllegalArgumentException("Не удалось найти слот предмета в открытом интерфейсе.");
                    client.interactionManager.clickSlot(client.player.currentScreenHandler.syncId, screenSlot,
                            client.player.getInventory().selectedSlot, SlotActionType.SWAP, client.player);
                } else if ("quick_move".equals(type)) {
                    requireOpenContainer(client);
                    int screenSlot = requireScreenSlot(client, action.get("screen_slot").getAsInt());
                    if (client.player.currentScreenHandler.slots.get(screenSlot).getStack().isEmpty())
                        throw new IllegalArgumentException("Слот пуст.");
                    click(client, screenSlot, 0, SlotActionType.QUICK_MOVE);
                } else if ("move_stack".equals(type)) {
                    int from = requireScreenSlot(client, action.get("from_screen_slot").getAsInt());
                    Slot fromSlot = client.player.currentScreenHandler.slots.get(from);
                    if (fromSlot.getStack().isEmpty()) throw new IllegalArgumentException("Исходный слот пуст.");
                    int to = action.has("to_screen_slot") && action.get("to_screen_slot").isJsonPrimitive()
                            ? action.get("to_screen_slot").getAsInt() : -1;
                    if (to < 0) to = findAnyEmptyPlayerScreenSlot(client, fromSlot.getStack());
                    if (to < 0) throw new IllegalArgumentException("Нет свободного подходящего слота в инвентаре.");
                    to = requireScreenSlot(client, to);
                    if (from == to) throw new IllegalArgumentException("Исходный и целевой слоты совпадают.");
                    Slot toSlot = client.player.currentScreenHandler.slots.get(to);
                    if (client.player.currentScreenHandler == client.player.playerScreenHandler
                            && (fromSlot.inventory != client.player.getInventory()
                            || toSlot.inventory != client.player.getInventory())) {
                        throw new IllegalArgumentException("В личном инвентаре можно перемещать только собственные предметы.");
                    }
                    if (fromSlot.getStack().isEmpty()) throw new IllegalArgumentException("Исходный слот пуст.");
                    click(client, from, 0, SlotActionType.PICKUP);
                    click(client, to, 0, SlotActionType.PICKUP);
                    if (!client.player.currentScreenHandler.getCursorStack().isEmpty())
                        click(client, from, 0, SlotActionType.PICKUP);
                } else if ("drop_item".equals(type)) {
                    if (!VectorConfig.permissionDrop) throw new IllegalArgumentException("Выбрасывание предметов отключено в VECTOR → Доступ.");
                    String requestedName = action.get("item_name").getAsString().trim();
                    if (requestedName.isEmpty()) throw new IllegalArgumentException("Не указано название предмета.");
                    String scope = action.has("scope") ? action.get("scope").getAsString() : "inventory";
                    if (!"inventory".equals(scope)) {
                        throw new IllegalArgumentException("Выбрасывать можно только из личного инвентаря. Сумки и контейнеры не затрагиваются.");
                    }
                    boolean wholeStack = action.has("whole_stack") && action.get("whole_stack").getAsBoolean();
                    int dropped = dropNamedItems(client, requestedName, wholeStack);
                    if (dropped == 0) throw new IllegalArgumentException("Предмет с таким названием не найден в личном инвентаре или совпадение неоднозначно.");
                } else {
                    throw new IllegalArgumentException("Неизвестное действие: " + type);
                }
            }
            VectorHud.setResponse(message.isBlank() ? "Выполнено." : message);
        } catch (Exception actionError) {
            VectorHud.setResponse("Не выполнено: " + (actionError.getMessage() == null
                    ? actionError.getClass().getSimpleName() : actionError.getMessage()));
        }
    }

    private static String extractAssistantMessage(String answer) {
        try {
            JsonObject root = JsonParser.parseString(answer).getAsJsonObject();
            if (root.has("message") && root.get("message").isJsonPrimitive()) {
                return root.get("message").getAsString().trim();
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static boolean isCompletionClaim(String message) {
        String normalized = message.toLowerCase(java.util.Locale.ROOT).replaceAll("[!?.\\s]+", " ").trim();
        return normalized.equals("готово") || normalized.equals("выполнено")
                || normalized.equals("сделано") || normalized.equals("успешно");
    }

    private static void applyGameSetting(MinecraftClient client, JsonObject action) {
        String type = action.get("action").getAsString();
        if ("set_sound_volume".equals(type)) {
            String categoryName = action.has("category") ? action.get("category").getAsString() : "MASTER";
            SoundCategory category;
            try { category = SoundCategory.valueOf(categoryName.toUpperCase(java.util.Locale.ROOT)); }
            catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Неизвестная категория звука: " + categoryName); }
            double volume = action.get("volume").getAsDouble();
            if (!Double.isFinite(volume) || volume < 0.0 || volume > 1.0) throw new IllegalArgumentException("Громкость должна быть от 0 до 1.");
            client.options.getSoundVolumeOption(category).setValue(volume);
            client.options.write();
            return;
        }
        if ("set_keybind".equals(type)) {
            String bindingId = action.get("binding").getAsString();
            String keyName = action.get("key").getAsString().trim().toLowerCase(java.util.Locale.ROOT);
            java.util.Set<String> allowed = ALLOWED_GAME_BINDINGS;
            if (!allowed.contains(bindingId)) throw new IllegalArgumentException("Эту клавишу VECTOR менять не может: " + bindingId);
            java.util.Set<String> namedKeys = java.util.Set.of("space", "tab", "escape", "enter", "backspace", "left_shift", "right_shift", "left_control", "right_control", "left_alt", "right_alt", "caps_lock", "grave", "minus", "equals", "left_bracket", "right_bracket", "backslash", "semicolon", "apostrophe", "comma", "period", "slash");
            if (!keyName.matches("[a-z0-9]") && !keyName.matches("f([1-9]|1[0-2])") && !namedKeys.contains(keyName)) throw new IllegalArgumentException("Неизвестная клавиша: " + keyName);
            KeyBinding target = null;
            for (KeyBinding binding : client.options.allKeys) if (bindingId.equals(binding.getTranslationKey())) { target = binding; break; }
            if (target == null) throw new IllegalArgumentException("Бинд не найден в этой версии Minecraft.");
            InputUtil.Key key = InputUtil.fromTranslationKey("key.keyboard." + keyName);
            if (key == InputUtil.UNKNOWN_KEY) throw new IllegalArgumentException("Не удалось распознать клавишу.");
            client.options.setKeyCode(target, key);
            KeyBinding.updateKeysByCode();
            client.options.write();
            return;
        }
        throw new IllegalArgumentException("Недопустимая настройка: " + type);
    }
    private static void requireOpenContainer(MinecraftClient client) {
        if (client.player.currentScreenHandler == client.player.playerScreenHandler)
            throw new IllegalArgumentException("Сначала самостоятельно открой контейнер.");
    }

    private static int requireScreenSlot(MinecraftClient client, int index) {
        if (index < 0 || index >= client.player.currentScreenHandler.slots.size())
            throw new IllegalArgumentException("Индекс слота интерфейса вне диапазона.");
        return index;
    }

    // Automatic destination selection for user requests such as «любой слот».
    private static int findAnyEmptyPlayerScreenSlot(MinecraftClient client, ItemStack stack) {
        for (int i = 0; i < client.player.currentScreenHandler.slots.size(); i++) {
            Slot candidate = client.player.currentScreenHandler.slots.get(i);
            if (candidate.inventory != client.player.getInventory()) continue;
            if (candidate.getStack().isEmpty() && candidate.canInsert(stack)
                    && candidate.getMaxItemCount(stack) >= stack.getCount()) return i;
        }
        return -1;
    }

    private static void click(MinecraftClient client, int slot, int button, SlotActionType type) {
        client.interactionManager.clickSlot(client.player.currentScreenHandler.syncId,
                slot, button, type, client.player);
    }

    private static boolean dropPlayerSlot(MinecraftClient client, int playerSlot, boolean wholeStack) {
        if (playerSlot < 0 || playerSlot > 35) return false;
        for (int screenSlot = 0; screenSlot < client.player.currentScreenHandler.slots.size(); screenSlot++) {
            Slot slot = client.player.currentScreenHandler.slots.get(screenSlot);
            if (slot.inventory == client.player.getInventory() && slot.getIndex() == playerSlot) {
                if (slot.getStack().isEmpty()) return false;
                click(client, screenSlot, wholeStack ? 1 : 0, SlotActionType.THROW);
                return true;
            }
        }
        return false;
    }

    private static int dropNamedItems(MinecraftClient client, String requestedName, boolean wholeStack) {
        String wanted = normalizeItemName(requestedName);
        if (wanted.isBlank()) return 0;

        int exactSlot = -1;
        int partialSlot = -1;
        int partialMatches = 0;
        for (int i = 0; i < client.player.currentScreenHandler.slots.size(); i++) {
            Slot slot = client.player.currentScreenHandler.slots.get(i);
            if (slot.inventory != client.player.getInventory()) continue;
            int inventoryIndex = slot.getIndex();
            if (inventoryIndex < 0 || inventoryIndex > 35) continue;
            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) continue;

            String display = normalizeItemName(stack.getName().getString());
            String custom = stack.hasCustomName()
                    ? normalizeItemName(stack.getName().getString()) : "";
            String id = normalizeItemName(Registries.ITEM.getId(stack.getItem()).toString());
            if (wanted.equals(display) || wanted.equals(custom) || wanted.equals(id)) {
                exactSlot = i;
                break;
            }
            if (wanted.length() >= 3 && display.contains(wanted)) {
                partialSlot = i;
                partialMatches++;
            }
        }

        int target = exactSlot >= 0 ? exactSlot : (partialMatches == 1 ? partialSlot : -1);
        if (target < 0) return 0;
        click(client, target, wholeStack ? 1 : 0, SlotActionType.THROW);
        return 1;
    }

    private static String normalizeItemName(String value) {
        if (value == null) return "";
        return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
                .replaceAll("§.", "")
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}:_ ]", " ")
                .replaceAll("\\s+", " ").trim();
    }

    private static boolean isServerBag(ItemStack stack) {
        if (stack == null || stack.isEmpty()
                || !"minecraft:iron_horse_armor".equals(Registries.ITEM.getId(stack.getItem()).toString())
                || !stack.hasNbt()) return false;
        NbtCompound nbt = stack.getNbt();
        if (nbt == null || !nbt.contains("PublicBukkitValues")) return false;
        NbtCompound values = nbt.getCompound("PublicBukkitValues");
        return values.contains("bags:bag-size") && values.getInt("bags:bag-size") > 0
                && values.contains("bags:bag-storage");
    }

    private static void beginBagTransfer(MinecraftClient client, int inventorySlot,
                                         String itemName, int targetSlot, boolean toHand) {
        if (pendingBag != null)
            throw new IllegalArgumentException("VECTOR уже выполняет операцию с контейнером.");
        if (client.player.currentScreenHandler != client.player.playerScreenHandler)
            throw new IllegalArgumentException("Сначала закрой открытый интерфейс.");
        if (inventorySlot < 0 || inventorySlot > 35)
            throw new IllegalArgumentException("Слот сумки должен быть в диапазоне 0..35.");
        if (itemName == null || itemName.isBlank())
            throw new IllegalArgumentException("Не указано название предмета для извлечения.");
        ItemStack bag = client.player.getInventory().getStack(inventorySlot);
        if (!isServerBag(bag))
            throw new IllegalArgumentException("В выбранном слоте нет поддерживаемой сумки bags (iron_horse_armor).");
        int sourceScreenSlot = findPlayerScreenSlot(client, inventorySlot);
        if (sourceScreenSlot < 0) throw new IllegalArgumentException("Не удалось найти слот сумки.");
        int hotbar = client.player.getInventory().selectedSlot;
        if (inventorySlot != hotbar) click(client, sourceScreenSlot, hotbar, SlotActionType.SWAP);
        client.interactionManager.interactItem(client.player, Hand.MAIN_HAND);
        pendingBag = new PendingBagTransfer(itemName.trim(), targetSlot, toHand, inventorySlot, hotbar);
        VectorHud.setResponse("Открываю сумку через правый клик...");
    }

    private static int findPlayerScreenSlot(MinecraftClient client, int inventorySlot) {
        for (int i = 0; i < client.player.currentScreenHandler.slots.size(); i++) {
            Slot candidate = client.player.currentScreenHandler.slots.get(i);
            if (candidate.inventory == client.player.getInventory() && candidate.getIndex() == inventorySlot) return i;
        }
        return -1;
    }

    private static void restoreBagSlot(MinecraftClient client, PendingBagTransfer task) {
        if (task.originalSlot == task.hotbarSlot) return;
        int originalScreen = findPlayerScreenSlot(client, task.originalSlot);
        if (originalScreen >= 0) click(client, originalScreen, task.hotbarSlot, SlotActionType.SWAP);
    }

    private static void finishBagTransfer(MinecraftClient client) {
        PendingBagTransfer task = pendingBag;
        if (task == null) return;
        if (client.player.currentScreenHandler == client.player.playerScreenHandler) {
            if (++task.ticks > 40) {
                restoreBagSlot(client, task);
                pendingBag = null;
                VectorHud.setResponse("Сервер не открыл интерфейс сумки. Сумка возвращена в исходный слот.");
            }
            return;
        }
        int sourceScreenSlot = -1;
        if ("*".equals(task.itemName) || "all".equalsIgnoreCase(task.itemName)
                || "всё".equalsIgnoreCase(task.itemName) || "все".equalsIgnoreCase(task.itemName)) {
            int moved = 0;
            for (int i = 0; i < client.player.currentScreenHandler.slots.size(); i++) {
                Slot slot = client.player.currentScreenHandler.slots.get(i);
                if (slot.inventory == client.player.getInventory() || slot.getStack().isEmpty()) continue;
                click(client, i, 0, SlotActionType.QUICK_MOVE);
                if (slot.getStack().isEmpty()) moved++;
            }
            restoreBagSlot(client, task);
            client.player.closeHandledScreen();
            pendingBag = null;
            VectorHud.setResponse("Перенос из сумки завершён. Обработано слотов: " + moved + ".");
            return;
        }
        String wanted = normalizeItemName(task.itemName);
        int exactBagMatch = -1;
        int partialBagMatch = -1;
        int partialBagMatches = 0;
        for (int i = 0; i < client.player.currentScreenHandler.slots.size(); i++) {
            Slot slot = client.player.currentScreenHandler.slots.get(i);
            if (slot.inventory == client.player.getInventory() || slot.getStack().isEmpty()) continue;
            ItemStack stack = slot.getStack();
            String display = normalizeItemName(stack.getName().getString());
            String id = normalizeItemName(Registries.ITEM.getId(stack.getItem()).toString());
            if (wanted.equals(display) || wanted.equals(id)) { exactBagMatch = i; break; }
            if (wanted.length() >= 3 && display.contains(wanted)) {
                partialBagMatch = i;
                partialBagMatches++;
            }
        }
        sourceScreenSlot = exactBagMatch >= 0 ? exactBagMatch
                : partialBagMatches == 1 ? partialBagMatch : -1;
        if (sourceScreenSlot < 0) {
            restoreBagSlot(client, task);
            client.player.closeHandledScreen(); pendingBag = null;
            VectorHud.setResponse("Предмет с таким точным именем не найден в открытой сумке.");
            return;
        }
        if (task.toHand) {
            int hotbar = client.player.getInventory().selectedSlot;
            boolean occupied = !client.player.getInventory().getStack(hotbar).isEmpty();
            int spare = -1;
            if (occupied) {
                for (int i=0;i<36;i++) if (i != hotbar && client.player.getInventory().getStack(i).isEmpty()) { spare=i; break; }
                if (spare < 0) {
                    restoreBagSlot(client, task);
                    client.player.closeHandledScreen(); pendingBag=null;
                    VectorHud.setResponse("Нет свободного места, чтобы сохранить предмет из активной руки.");
                    return;
                }
            }
            click(client, sourceScreenSlot, hotbar, SlotActionType.SWAP);
            if (occupied) {
                int spareScreen = findPlayerScreenSlot(client, spare);
                if (spareScreen >= 0) {
                    click(client, sourceScreenSlot, 0, SlotActionType.PICKUP);
                    click(client, spareScreen, 0, SlotActionType.PICKUP);
                }
            }
        } else {
            int destination = task.targetSlot;
            if (destination < 0) {
                destination = -1;
                for (int i=0;i<36;i++) if (client.player.getInventory().getStack(i).isEmpty()) { destination=i; break; }
            }
            int destinationScreen = destination < 0 ? -1 : findPlayerScreenSlot(client, destination);
            if (destination < 0 || destination > 35 || destinationScreen < 0
                    || !client.player.currentScreenHandler.slots.get(destinationScreen).getStack().isEmpty()) {
                restoreBagSlot(client, task);
                client.player.closeHandledScreen(); pendingBag=null;
                VectorHud.setResponse("Нет свободного или доступного целевого слота в инвентаре.");
                return;
            }
            click(client, sourceScreenSlot, 0, SlotActionType.PICKUP);
            click(client, destinationScreen, 0, SlotActionType.PICKUP);
        }
        restoreBagSlot(client, task);
        client.player.closeHandledScreen();
        pendingBag = null;
        VectorHud.setResponse("Предмет извлечён из сумки. Сама сумка осталась в исходном слоте.");
    }

    public static void tick(MinecraftClient client) {
        if (client.player == null || client.interactionManager == null || pendingBag == null) return;
        finishBagTransfer(client);
    }

    public static void cancel(MinecraftClient client) {
        waiting = false;
        // An in-progress container operation is not interrupted mid-click.
    }
}
