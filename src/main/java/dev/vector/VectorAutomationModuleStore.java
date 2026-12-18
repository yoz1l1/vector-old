package dev.vector;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Set;

/**
 * Validates and stores a deliberately small declarative automation format.
 * No generated source code, reflection, scripts, commands, or class loading.
 */
public final class VectorAutomationModuleStore {
    private static final int MAX_SPEC_BYTES = 8192;

    private VectorAutomationModuleStore() {}

    public static synchronized String createPendingModule(String modelResponse) throws IOException {
        JsonObject model = parseObject(modelResponse);
        if (model.has("triggers")) {
            return createPendingMultiTriggerModule(model);
        }
        if (model.has("error") && model.has("reason")
                && model.get("error").isJsonPrimitive() && model.get("reason").isJsonPrimitive()) {
            throw new IOException("Запрос не поддерживается текущим конструктором: "
                    + sanitizeMessage(model.get("reason").getAsString()));
        }
        boolean operationFormat = model.has("operations");
        if (operationFormat) {
            requireKeys(model, Set.of("displayName", "trigger", "permissions", "operations"), "корневого объекта");
        } else if (model.has("permissions")) {
            requireKeys(model, Set.of("displayName", "trigger", "action", "permissions"), "корневого объекта");
        } else {
            requireKeys(model, Set.of("displayName", "trigger", "action"), "корневого объекта");
        }
        String displayName = sanitizeMessage(requiredString(model, "displayName", 48));
        if (displayName.isBlank()) throw new IOException("Название модуля пустое после очистки.");
        JsonObject trigger = requiredObject(model, "trigger");
        JsonObject action = operationFormat ? null : requiredObject(model, "action");
        requireKeys(trigger, Set.of("type", "threshold", "cooldownSeconds"), "trigger");
        if (!operationFormat) requireKeys(action, Set.of("type", "message"), "action");

        String triggerType = requiredString(trigger, "type", 32);
        VectorExtensionSdk.TriggerDescriptor triggerDescriptor = VectorExtensionSdk.getTrigger(triggerType);
        if (triggerDescriptor == null) {
            throw new IOException("Неизвестное событие SDK: " + triggerType + ".");
        }
        int threshold = requiredInt(trigger, "threshold");
        if (threshold < triggerDescriptor.minimumThreshold()
                || threshold > triggerDescriptor.maximumThreshold()) {
            throw new IOException("Порог события должен быть от " + triggerDescriptor.minimumThreshold()
                    + " до " + triggerDescriptor.maximumThreshold() + " " + triggerDescriptor.thresholdUnit() + ".");
        }
        int cooldown = requiredInt(trigger, "cooldownSeconds");
        if (cooldown < VectorExtensionSdk.MIN_COOLDOWN_SECONDS
                || cooldown > VectorExtensionSdk.MAX_COOLDOWN_SECONDS) {
            throw new IOException("Пауза уведомлений должна быть от "
                    + VectorExtensionSdk.MIN_COOLDOWN_SECONDS + " до "
                    + VectorExtensionSdk.MAX_COOLDOWN_SECONDS + " секунд.");
        }

        String actionType = null;
        VectorExtensionSdk.ActionDescriptor actionDescriptor = null;
        java.util.List<VectorOperationRegistry.OperationCall> operationCalls;
        if (operationFormat) {
            if (!model.get("operations").isJsonArray()) {
                throw new IOException("Поле operations должно быть массивом операций.");
            }
            operationCalls = VectorOperationRegistry.parseOperations(model.getAsJsonArray("operations"));
        } else {
            actionType = requiredString(action, "type", 24);
            actionDescriptor = VectorExtensionSdk.getAction(actionType);
            if (actionDescriptor == null) throw new IOException("Неизвестное действие SDK: " + actionType + ".");
            String message = sanitizeMessage(requiredString(action, "message", actionDescriptor.maximumTextLength()));
            if (message.isBlank()) throw new IOException("Текст действия пуст.");
            if ("chat_send".equals(actionType) && message.startsWith("/")) {
                throw new IOException("Действие chat_send не может отправлять slash-команды.");
            }
            String operationId = "notify".equals(actionType) ? "hud.notify" : "chat.send";
            operationCalls = java.util.List.of(new VectorOperationRegistry.OperationCall(operationId, message));
        }

        String id = "auto_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        JsonObject spec = new JsonObject();
        spec.addProperty("schemaVersion", operationFormat ? 2 : 1);
        spec.addProperty("id", id);
        spec.addProperty("trigger", triggerType);
        spec.addProperty("threshold", threshold);
        spec.addProperty("cooldownSeconds", cooldown);
        if (operationFormat) {
            com.google.gson.JsonArray storedOperations = new com.google.gson.JsonArray();
            for (VectorOperationRegistry.OperationCall call : operationCalls) {
                JsonObject stored = new JsonObject();
                stored.addProperty("id", call.id());
                JsonObject arguments = new JsonObject();
                arguments.addProperty("message", call.message());
                stored.add("arguments", arguments);
                storedOperations.add(stored);
            }
            spec.add("operations", storedOperations);
        } else {
            spec.addProperty("action", actionType);
            spec.addProperty("message", operationCalls.get(0).message());
        }

        Map<String, String> permissions = new LinkedHashMap<>();
        if (model.has("permissions")) {
            if (!model.get("permissions").isJsonArray()) {
                throw new IOException("Поле permissions должно быть массивом ID разрешений.");
            }
            var declared = model.getAsJsonArray("permissions");
            if (declared.size() > VectorExtensionSdk.getPermissionCatalog().size()) {
                throw new IOException("Слишком много разрешений в модуле.");
            }
            for (var permissionElement : declared) {
                if (!permissionElement.isJsonPrimitive()
                        || !permissionElement.getAsJsonPrimitive().isString()) {
                    throw new IOException("Каждое разрешение должно быть строковым ID из каталога SDK.");
                }
                String permissionId = permissionElement.getAsString();
                String description = VectorExtensionSdk.getPermissionCatalog().get(permissionId);
                if (description == null) {
                    throw new IOException("Неизвестное разрешение SDK: " + permissionId + ".");
                }
                if (permissions.putIfAbsent(permissionId, description) != null) {
                    throw new IOException("Повторяющееся разрешение SDK: " + permissionId + ".");
                }
            }
        } else {
            // Backward compatibility for existing model responses.
            permissions.put(actionDescriptor.requiredPermission(),
                    VectorExtensionSdk.getPermissionCatalog().get(actionDescriptor.requiredPermission()));
        }
        // Every declarative player-state trigger requires its own read permission.
        // This is inferred by the host rather than trusted to model-generated JSON.
        String triggerPermission = triggerDescriptor.requiredPermission();
        String triggerPermissionDescription = VectorExtensionSdk.getPermissionCatalog().get(triggerPermission);
        if (triggerPermission == null || triggerPermissionDescription == null) {
            throw new IOException("Для события " + triggerType + " не найдено разрешение чтения.");
        }
        permissions.put(triggerPermission, triggerPermissionDescription);
        if (operationFormat) {
            for (VectorOperationRegistry.OperationCall call : operationCalls) {
                String permissionId = VectorOperationRegistry.getRequiredPermission(call.id());
                if (permissionId == null || !permissions.containsKey(permissionId)) {
                    throw new IOException("Для операции " + call.id()
                            + " обязательно отдельное разрешение " + permissionId + ".");
                }
            }
        } else if (!permissions.containsKey(actionDescriptor.requiredPermission())) {
            throw new IOException("Для выбранного действия обязательно разрешение "
                    + actionDescriptor.requiredPermission() + ".");
        }
        if (!VectorExtensionStore.registerPendingExtension(id, displayName, "1.0.0", permissions)) {
            throw new IOException("Не удалось зарегистрировать расширение в постоянном реестре.");
        }

        // Register first: the registry owns creation of the extension directory.
        // The module remains pending and disabled if writing its spec fails.
        Path extensionDirectory = VectorExtensionStore.getExtensionDirectory(id);
        Path specFile = extensionDirectory.resolve("automation.json").normalize();
        try {
            Files.createDirectories(extensionDirectory);
            Path realExtensionDirectory = extensionDirectory.toRealPath();
            Path realExtensionsRoot = VectorExtensionStore.getExtensionsDirectory().toRealPath();
            if (!realExtensionDirectory.startsWith(realExtensionsRoot)) {
                throw new IOException("Каталог расширения выходит за пределы vector-data/extensions.");
            }
            writeAtomic(realExtensionDirectory.resolve("automation.json"), spec.toString());
            if (!VectorExtensionStore.recordPackageFileIntegrity(id, "automation.json")) {
                throw new IOException("Не удалось записать SHA-256 контрольную сумму automation.json.");
            }
        } catch (IOException | RuntimeException exception) {
            VectorPermissionStore.setExtensionEnabled(id, false);
            VectorExtensionStore.setStatus(id, "failed");
            try { Files.deleteIfExists(specFile); } catch (IOException ignored) {}
            throw new IOException("Расширение зарегистрировано, но запись automation.json не удалась; "
                    + "оно оставлено отключённым со статусом failed. Причина: "
                    + (exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()),
                    exception);
        }
        VectorAutomationRuntime.invalidate(id);
        return id;
    }

    /** Returns a validated, integrity-checked specification for the natural-language editor. */
    public static synchronized String readEditableSpec(String id) throws IOException {
        if (!VectorExtensionStore.isRegistered(id)
                || "pending_approval".equals(VectorExtensionStore.getStatus(id))) {
            throw new IOException("Сначала одобри установку модуля.");
        }
        loadRule(id);
        Path directory = VectorExtensionStore.getExtensionDirectory(id);
        Path extensionsRoot = VectorExtensionStore.getExtensionsDirectory().toRealPath();
        Path realDirectory = directory.toRealPath();
        if (!realDirectory.startsWith(extensionsRoot)
                || !realDirectory.equals(directory.toAbsolutePath().normalize())) {
            throw new IOException("Каталог модуля находится вне хранилища расширений.");
        }
        Path realFile = realDirectory.resolve("automation.json").toRealPath();
        if (!realFile.startsWith(realDirectory) || !Files.isRegularFile(realFile)
                || Files.size(realFile) > MAX_SPEC_BYTES) {
            throw new IOException("Спецификация модуля отсутствует или превышает допустимый размер.");
        }
        return Files.readString(realFile, StandardCharsets.UTF_8);
    }

    /** Applies a complete v3 specification to an existing module while preserving its ID and grants. */
    public static synchronized String updateExistingModule(String id, String modelResponse) throws IOException {
        if (!VectorExtensionStore.isRegistered(id)
                || "pending_approval".equals(VectorExtensionStore.getStatus(id))) {
            throw new IOException("Редактировать можно только одобренный модуль.");
        }
        loadRule(id);
        JsonObject model = parseObject(modelResponse);
        if (!model.has("triggers")) {
            throw new IOException("Редактор должен вернуть полную спецификацию модуля схемы v3.");
        }
        return createPendingMultiTriggerModule(model, id);
    }

    private static String createPendingMultiTriggerModule(JsonObject model) throws IOException {
        return createPendingMultiTriggerModule(model, null);
    }

    private static String createPendingMultiTriggerModule(JsonObject model, String existingId) throws IOException {
        if (existingId != null) {
            if (!VectorExtensionStore.isRegistered(existingId)
                    || "pending_approval".equals(VectorExtensionStore.getStatus(existingId))) {
                throw new IOException("Сначала одобри установку модуля; черновики редактировать нельзя.");
            }
            loadRule(existingId);
        }
        java.util.Set<String> allowedKeys = new java.util.HashSet<>(
                Set.of("displayName", "triggers", "cooldownSeconds", "operations"));
        if (model.has("matchMode")) allowedKeys.add("matchMode");
        if (model.has("fireMode")) allowedKeys.add("fireMode");
        // These are harmless model metadata. In particular, never trust the model's
        // permissions list: the host derives required grants from the trigger and
        // operation registries and keeps every grant disabled until player approval.
        for (String ignoredMetadata : Set.of("permissions", "id", "schemaVersion", "description")) {
            if (model.has(ignoredMetadata)) allowedKeys.add(ignoredMetadata);
        }
        requireKeys(model, allowedKeys, "корневого объекта");
        String matchMode = model.has("matchMode") ? requiredString(model, "matchMode", 8) : "any";
        if (!"any".equals(matchMode) && !"all".equals(matchMode)) {
            throw new IOException("matchMode должен быть any или all.");
        }
        String fireMode = model.has("fireMode") ? requiredString(model, "fireMode", 16) : "repeat";
        if (!"repeat".equals(fireMode) && !"on_enter".equals(fireMode)) {
            throw new IOException("fireMode должен быть repeat или on_enter.");
        }
        String displayName = sanitizeMessage(requiredString(model, "displayName", 48));
        if (displayName.isBlank()) throw new IOException("Название модуля пустое после очистки.");
        int cooldown = requiredInt(model, "cooldownSeconds");
        if (cooldown < VectorExtensionSdk.MIN_COOLDOWN_SECONDS
                || cooldown > VectorExtensionSdk.MAX_COOLDOWN_SECONDS) {
            throw new IOException("Пауза уведомлений должна быть от "
                    + VectorExtensionSdk.MIN_COOLDOWN_SECONDS + " до "
                    + VectorExtensionSdk.MAX_COOLDOWN_SECONDS + " секунд.");
        }
        if (!model.get("triggers").isJsonArray()) throw new IOException("Поле triggers должно быть массивом условий.");
        var sourceTriggers = model.getAsJsonArray("triggers");
        if (sourceTriggers.isEmpty() || sourceTriggers.size() > 8) {
            throw new IOException("Модуль должен содержать от 1 до 8 условий.");
        }
        java.util.List<TriggerCondition> triggers = new java.util.ArrayList<>();
        for (var element : sourceTriggers) {
            if (!element.isJsonObject()) throw new IOException("Каждое условие должно быть объектом.");
            JsonObject trigger = element.getAsJsonObject();
            String type = requiredString(trigger, "type", 32);
            VectorExtensionSdk.TriggerDescriptor descriptor = VectorExtensionSdk.getTrigger(type);
            if (descriptor == null) throw new IOException("Неизвестное событие SDK: " + type + ".");
            boolean needsItemId = VectorExtensionSdk.requiresItemId(type);
            boolean needsBlockId = VectorExtensionSdk.requiresBlockId(type);
            boolean needsStatusEffectId = VectorExtensionSdk.requiresStatusEffectId(type);
            boolean needsChatPhrase = VectorExtensionSdk.requiresChatPhrase(type);
            java.util.Set<String> triggerKeys = new java.util.HashSet<>(Set.of("type", "threshold"));
            if (needsItemId) triggerKeys.add("itemId");
            if (needsBlockId) triggerKeys.add("blockId");
            if (needsStatusEffectId) triggerKeys.add("statusEffectId");
            if (needsChatPhrase) triggerKeys.add("phrase");
            requireKeys(trigger, triggerKeys, "условия");
            String itemId = needsItemId
                    ? requiredString(trigger, "itemId", VectorInventorySnapshot.MAX_ITEM_ID_LENGTH) : null;
            if (needsItemId && !VectorExtensionSdk.isValidItemId(itemId)) {
                throw new IOException("Для item-триггера требуется корректный namespaced itemId, например minecraft:diamond.");
            }
            String blockId = needsBlockId ? requiredString(trigger, "blockId", 128) : null;
            if (needsBlockId && !VectorExtensionSdk.isValidBlockId(blockId)) {
                throw new IOException("Для block_below_is требуется корректный namespaced blockId, например minecraft:stone.");
            }
            String statusEffectId = needsStatusEffectId
                    ? requiredString(trigger, "statusEffectId", VectorStatusEffectSnapshot.MAX_EFFECT_ID_LENGTH) : null;
            if (needsStatusEffectId && !VectorExtensionSdk.isValidStatusEffectId(statusEffectId)) {
                throw new IOException("Для статус-эффекта требуется корректный namespaced statusEffectId, например minecraft:speed.");
            }
            String phrase = needsChatPhrase
                    ? requiredString(trigger, "phrase", VectorExtensionSdk.MAX_CHAT_PHRASE_LENGTH) : null;
            if (needsChatPhrase && !VectorExtensionSdk.isValidChatPhrase(phrase)) {
                throw new IOException("Для chat_message_contains требуется буквальная фраза длиной от 2 до 100 символов.");
            }
            int threshold = requiredInt(trigger, "threshold");
            if (threshold < descriptor.minimumThreshold() || threshold > descriptor.maximumThreshold()) {
                throw new IOException("Порог события " + type + " должен быть от "
                        + descriptor.minimumThreshold() + " до " + descriptor.maximumThreshold()
                        + " " + descriptor.thresholdUnit() + ".");
            }
            triggers.add(new TriggerCondition(type, threshold, itemId, blockId, statusEffectId, phrase));
        }
        boolean containsChatTrigger = triggers.stream()
                .anyMatch(condition -> VectorExtensionSdk.requiresChatPhrase(condition.type()));
        if (containsChatTrigger && triggers.stream()
                .anyMatch(condition -> !VectorExtensionSdk.requiresChatPhrase(condition.type()))) {
            throw new IOException("Мониторинг чата должен быть отдельным модулем: нельзя смешивать chat_message_contains с условиями игрока или мира.");
        }
        if (containsChatTrigger && "on_enter".equals(fireMode)) {
            throw new IOException("Для мониторинга чата используй fireMode=repeat и cooldownSeconds.");
        }
        if (!model.has("operations") || !model.get("operations").isJsonArray()) {
            throw new IOException("Поле operations должно быть массивом операций.");
        }
        java.util.List<VectorOperationRegistry.OperationCall> operationCalls =
                VectorOperationRegistry.parseOperations(model.getAsJsonArray("operations"));

        // Permissions are inferred from the requested triggers and operations.
        // They are still default-off and must be explicitly enabled by the player.
        Map<String, String> permissions = new LinkedHashMap<>();
        for (TriggerCondition condition : triggers) {
            String permissionId = VectorExtensionSdk.getRequiredPermission(condition.type());
            String description = VectorExtensionSdk.getPermissionCatalog().get(permissionId);
            if (permissionId == null || description == null) {
                throw new IOException("Для события " + condition.type() + " не найдено разрешение чтения.");
            }
            permissions.put(permissionId, description);
        }
        for (VectorOperationRegistry.OperationCall call : operationCalls) {
            String permissionId = VectorOperationRegistry.getRequiredPermission(call.id());
            String description = VectorExtensionSdk.getPermissionCatalog().get(permissionId);
            if (permissionId == null || description == null) {
                throw new IOException("Для операции " + call.id() + " не найдено разрешение.");
            }
            permissions.put(permissionId, description);
        }

        String id = existingId == null
                ? "auto_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                : existingId;
        JsonObject spec = new JsonObject();
        spec.addProperty("schemaVersion", 3);
        spec.addProperty("id", id);
        spec.addProperty("cooldownSeconds", cooldown);
        spec.addProperty("matchMode", matchMode);
        if (!"repeat".equals(fireMode)) spec.addProperty("fireMode", fireMode);
        com.google.gson.JsonArray storedTriggers = new com.google.gson.JsonArray();
        for (TriggerCondition condition : triggers) {
            JsonObject stored = new JsonObject();
            stored.addProperty("type", condition.type());
            stored.addProperty("threshold", condition.threshold());
            if (condition.itemId() != null) stored.addProperty("itemId", condition.itemId());
            if (condition.blockId() != null) stored.addProperty("blockId", condition.blockId());
            if (condition.statusEffectId() != null) stored.addProperty("statusEffectId", condition.statusEffectId());
            if (condition.phrase() != null) stored.addProperty("phrase", condition.phrase());
            storedTriggers.add(stored);
        }
        spec.add("triggers", storedTriggers);
        com.google.gson.JsonArray storedOperations = new com.google.gson.JsonArray();
        for (VectorOperationRegistry.OperationCall call : operationCalls) {
            JsonObject stored = new JsonObject();
            stored.addProperty("id", call.id());
            JsonObject arguments = new JsonObject();
            arguments.addProperty("message", call.message());
            stored.add("arguments", arguments);
            storedOperations.add(stored);
        }
        spec.add("operations", storedOperations);

        if (existingId == null) {
            if (!VectorExtensionStore.registerPendingExtension(id, displayName, "1.0.0", permissions)) {
                throw new IOException("Не удалось зарегистрировать расширение в постоянном реестре.");
            }
            Path extensionDirectory = VectorExtensionStore.getExtensionDirectory(id);
            Path specFile = extensionDirectory.resolve("automation.json").normalize();
            try {
                Files.createDirectories(extensionDirectory);
                Path realExtensionDirectory = extensionDirectory.toRealPath();
                Path realExtensionsRoot = VectorExtensionStore.getExtensionsDirectory().toRealPath();
                if (!realExtensionDirectory.startsWith(realExtensionsRoot)) {
                    throw new IOException("Каталог расширения выходит за пределы vector-data/extensions.");
                }
                writeAtomic(realExtensionDirectory.resolve("automation.json"), spec.toString());
                if (!VectorExtensionStore.recordPackageFileIntegrity(id, "automation.json")) {
                    throw new IOException("Не удалось записать SHA-256 контрольную сумму automation.json.");
                }
            } catch (IOException | RuntimeException exception) {
                VectorPermissionStore.setExtensionEnabled(id, false);
                VectorExtensionStore.setStatus(id, "failed");
                try { Files.deleteIfExists(specFile); } catch (IOException ignored) {}
                throw new IOException("Модуль зарегистрирован, но не удалось записать его спецификацию: "
                        + (exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()),
                        exception);
            }
        } else {
            Path extensionDirectory = VectorExtensionStore.getExtensionDirectory(id);
            Path realExtensionsRoot = VectorExtensionStore.getExtensionsDirectory().toRealPath();
            Path realExtensionDirectory = extensionDirectory.toRealPath();
            if (!realExtensionDirectory.startsWith(realExtensionsRoot)
                    || !realExtensionDirectory.equals(extensionDirectory.toAbsolutePath().normalize())) {
                throw new IOException("Каталог модуля выходит за пределы vector-data/extensions.");
            }
            Path realSpecFile = realExtensionDirectory.resolve("automation.json").toRealPath();
            if (!realSpecFile.startsWith(realExtensionDirectory) || !Files.isRegularFile(realSpecFile)
                    || Files.size(realSpecFile) > MAX_SPEC_BYTES) {
                throw new IOException("Файл automation.json отсутствует или имеет недопустимый путь/размер.");
            }
            String previousSpec = Files.readString(realSpecFile, StandardCharsets.UTF_8);
            try {
                writeAtomic(realSpecFile, spec.toString());
                if (!VectorExtensionStore.recordPackageFileIntegrity(id, "automation.json")) {
                    throw new IOException("Не удалось обновить SHA-256 контрольную сумму automation.json.");
                }
                String nextVersion = incrementPatchVersion(VectorExtensionStore.getVersion(id));
                if (!VectorExtensionStore.updateExtension(id, displayName, nextVersion, permissions)) {
                    throw new IOException("Не удалось обновить manifest и разрешения существующего модуля.");
                }
            } catch (Exception exception) {
                boolean restored = false;
                try {
                    writeAtomic(realSpecFile, previousSpec);
                    restored = VectorExtensionStore.recordPackageFileIntegrity(id, "automation.json");
                } catch (Exception rollbackError) {
                    VectorExtensionManager.log(id, "ОШИБКА отката редактора модулей: " + rollbackError.getMessage());
                }
                if (!restored) {
                    VectorExtensionStore.disableExtension(id);
                    VectorExtensionManager.log(id, "Модуль отключён: не удалось гарантированно восстановить прежнюю спецификацию.");
                }
                throw new IOException("Не удалось обновить модуль; прежняя конфигурация "
                        + (restored ? "восстановлена." : "не подтверждена, модуль отключён.")
                        + " Причина: " + (exception.getMessage() == null
                        ? exception.getClass().getSimpleName() : exception.getMessage()), exception);
            }
        }
        VectorAutomationRuntime.invalidate(id);
        return id;
    }

    public static synchronized Rule loadRule(String id) throws IOException {
        if (!VectorExtensionStore.isRegistered(id)) throw new IOException("Расширение не зарегистрировано.");
        if (!VectorExtensionStore.verifyPackageIntegrity(id)) {
            throw new IOException("Контрольная сумма пакета не совпадает; файл автоматизации мог быть изменён.");
        }
        Path file = VectorExtensionStore.getExtensionDirectory(id).resolve("automation.json").normalize();
        if (!file.startsWith(VectorExtensionStore.getExtensionsDirectory()) || !Files.isRegularFile(file)) {
            throw new IOException("Файл автоматизации отсутствует.");
        }
        Path realFile = file.toRealPath();
        Path realRoot = VectorExtensionStore.getExtensionsDirectory().toRealPath();
        if (!realFile.startsWith(realRoot) || Files.size(realFile) > MAX_SPEC_BYTES) {
            throw new IOException("Недопустимый путь или размер файла автоматизации.");
        }
        JsonObject spec = JsonParser.parseString(Files.readString(realFile, StandardCharsets.UTF_8)).getAsJsonObject();
        int schemaVersion = requiredInt(spec, "schemaVersion");
        if (schemaVersion == 1) {
            requireKeys(spec, Set.of("schemaVersion", "id", "trigger", "threshold", "cooldownSeconds", "action", "message"), "automation");
        } else if (schemaVersion == 2) {
            requireKeys(spec, Set.of("schemaVersion", "id", "trigger", "threshold", "cooldownSeconds", "operations"), "automation");
        } else if (schemaVersion == 3) {
            java.util.Set<String> allowedKeys = new java.util.HashSet<>(
                    Set.of("schemaVersion", "id", "cooldownSeconds", "triggers", "operations"));
            if (spec.has("matchMode")) allowedKeys.add("matchMode");
            if (spec.has("fireMode")) allowedKeys.add("fireMode");
            requireKeys(spec, allowedKeys, "automation");
        } else {
            throw new IOException("Неподдерживаемая версия автоматизации.");
        }
        if (!id.equals(requiredString(spec, "id", 64))) throw new IOException("ID автоматизации не совпадает с реестром.");
        String trigger = schemaVersion <= 2 ? requiredString(spec, "trigger", 32) : null;
        VectorExtensionSdk.TriggerDescriptor triggerDescriptor = schemaVersion <= 2
                ? VectorExtensionSdk.getTrigger(trigger) : null;
        if (schemaVersion <= 2 && triggerDescriptor == null) {
            throw new IOException("Файл содержит неподдерживаемое событие SDK.");
        }
        java.util.List<VectorOperationRegistry.OperationCall> operationCalls;
        if (schemaVersion == 1) {
            String action = requiredString(spec, "action", 24);
            VectorExtensionSdk.ActionDescriptor actionDescriptor = VectorExtensionSdk.getAction(action);
            if (actionDescriptor == null) throw new IOException("Файл содержит неподдерживаемое действие SDK.");
            operationCalls = java.util.List.of(new VectorOperationRegistry.OperationCall(
                    "notify".equals(action) ? "hud.notify" : "chat.send",
                    sanitizeMessage(requiredString(spec, "message", actionDescriptor.maximumTextLength()))));
        } else {
            operationCalls = VectorOperationRegistry.parseOperations(spec.getAsJsonArray("operations"));
        }
        int cooldown = requiredInt(spec, "cooldownSeconds");
        if (cooldown < VectorExtensionSdk.MIN_COOLDOWN_SECONDS
                || cooldown > VectorExtensionSdk.MAX_COOLDOWN_SECONDS) {
            throw new IOException("Параметры автоматизации вне допустимого диапазона SDK.");
        }
        if (schemaVersion == 3) {
            if (!spec.get("triggers").isJsonArray() || spec.getAsJsonArray("triggers").isEmpty()
                    || spec.getAsJsonArray("triggers").size() > 8) {
                throw new IOException("Недопустимый список условий автоматизации.");
            }
            java.util.List<TriggerCondition> triggers = new java.util.ArrayList<>();
            for (var element : spec.getAsJsonArray("triggers")) {
                if (!element.isJsonObject()) throw new IOException("Условие автоматизации должно быть объектом.");
                JsonObject condition = element.getAsJsonObject();
                String type = requiredString(condition, "type", 32);
                VectorExtensionSdk.TriggerDescriptor descriptor = VectorExtensionSdk.getTrigger(type);
                boolean needsItemId = VectorExtensionSdk.requiresItemId(type);
                boolean needsBlockId = VectorExtensionSdk.requiresBlockId(type);
                boolean needsStatusEffectId = VectorExtensionSdk.requiresStatusEffectId(type);
                boolean needsChatPhrase = VectorExtensionSdk.requiresChatPhrase(type);
                java.util.Set<String> conditionKeys = new java.util.HashSet<>(Set.of("type", "threshold"));
                if (needsItemId) conditionKeys.add("itemId");
                if (needsBlockId) conditionKeys.add("blockId");
                if (needsStatusEffectId) conditionKeys.add("statusEffectId");
                if (needsChatPhrase) conditionKeys.add("phrase");
                requireKeys(condition, conditionKeys, "условия автоматизации");
                String itemId = needsItemId
                        ? requiredString(condition, "itemId", VectorInventorySnapshot.MAX_ITEM_ID_LENGTH) : null;
                if (needsItemId && !VectorExtensionSdk.isValidItemId(itemId)) {
                    throw new IOException("Недопустимый itemId в условии автоматизации.");
                }
                String blockId = needsBlockId ? requiredString(condition, "blockId", 128) : null;
                if (needsBlockId && !VectorExtensionSdk.isValidBlockId(blockId)) {
                    throw new IOException("Недопустимый blockId в условии автоматизации.");
                }
                String statusEffectId = needsStatusEffectId
                        ? requiredString(condition, "statusEffectId", VectorStatusEffectSnapshot.MAX_EFFECT_ID_LENGTH) : null;
                if (needsStatusEffectId && !VectorExtensionSdk.isValidStatusEffectId(statusEffectId)) {
                    throw new IOException("Недопустимый statusEffectId в условии автоматизации.");
                }
                String phrase = needsChatPhrase
                        ? requiredString(condition, "phrase", VectorExtensionSdk.MAX_CHAT_PHRASE_LENGTH) : null;
                if (needsChatPhrase && !VectorExtensionSdk.isValidChatPhrase(phrase)) {
                    throw new IOException("Недопустимая фраза в условии мониторинга чата.");
                }
                int value = requiredInt(condition, "threshold");
                if (descriptor == null || value < descriptor.minimumThreshold()
                        || value > descriptor.maximumThreshold()) {
                    throw new IOException("Недопустимое условие автоматизации: " + type + ".");
                }
                triggers.add(new TriggerCondition(type, value, itemId, blockId, statusEffectId, phrase));
            }
            boolean containsChatTrigger = triggers.stream()
                    .anyMatch(condition -> VectorExtensionSdk.requiresChatPhrase(condition.type()));
            if (containsChatTrigger && triggers.stream()
                    .anyMatch(condition -> !VectorExtensionSdk.requiresChatPhrase(condition.type()))) {
                throw new IOException("Нельзя смешивать условия мониторинга чата с условиями игрока или мира.");
            }
            String matchMode = spec.has("matchMode") ? requiredString(spec, "matchMode", 8) : "any";
            if (!"any".equals(matchMode) && !"all".equals(matchMode)) {
                throw new IOException("Режим условий автоматизации недопустим.");
            }
            String fireMode = spec.has("fireMode") ? requiredString(spec, "fireMode", 16) : "repeat";
            if (!"repeat".equals(fireMode) && !"on_enter".equals(fireMode)) {
                throw new IOException("Режим срабатывания автоматизации недопустим.");
            }
            if (containsChatTrigger && "on_enter".equals(fireMode)) {
                throw new IOException("Мониторинг чата должен использовать fireMode=repeat.");
            }
            java.util.Set<String> requiredReadPermissions = new java.util.LinkedHashSet<>();
            for (TriggerCondition condition : triggers) {
                String permissionId = VectorExtensionSdk.getRequiredPermission(condition.type());
                if (permissionId == null) throw new IOException("Для события не найдено разрешение чтения.");
                requiredReadPermissions.add(permissionId);
            }
            return new Rule(triggers, operationCalls, cooldown, requiredReadPermissions, "all".equals(matchMode), "on_enter".equals(fireMode));
        }
        int threshold = requiredInt(spec, "threshold");
        if (threshold < triggerDescriptor.minimumThreshold()
                || threshold > triggerDescriptor.maximumThreshold()) {
            throw new IOException("Порог автоматизации вне допустимого диапазона SDK.");
        }
        return new Rule(trigger, operationCalls, threshold, cooldown,
                java.util.Set.of(triggerDescriptor.requiredPermission()));
    }

    private static JsonObject parseObject(String response) throws IOException {
        if (response == null || response.isBlank()) throw new IOException("ИИ вернул пустой ответ.");
        if (response.length() > MAX_SPEC_BYTES * 2) {
            throw new IOException("Ответ конструктора слишком большой.");
        }
        String json = extractFirstJsonObject(response);
        if (json == null || json.getBytes(StandardCharsets.UTF_8).length > MAX_SPEC_BYTES) {
            throw new IOException("В ответе ИИ не найден один JSON-объект размером не более "
                    + MAX_SPEC_BYTES + " байт в UTF-8.");
        }
        try {
            var parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) throw new IOException("Корнем ответа должен быть JSON-объект.");
            return parsed.getAsJsonObject();
        } catch (IOException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IOException("Некорректный JSON: " + exception.getMessage(), exception);
        }
    }

    /**
     * Models sometimes wrap valid JSON in Markdown fences or a short preamble.
     * Extract only the first balanced object; the closed schema validator still
     * rejects every unsupported key and value after extraction.
     */
    private static String extractFirstJsonObject(String response) {
        int start = response.indexOf('{');
        if (start < 0) return null;
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < response.length(); i++) {
            char current = response.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '{') {
                depth++;
            } else if (current == '}') {
                depth--;
                if (depth == 0) return response.substring(start, i + 1).trim();
                if (depth < 0) return null;
            }
        }
        return null;
    }

    private static JsonObject requiredObject(JsonObject source, String key) throws IOException {
        if (!source.has(key) || !source.get(key).isJsonObject()) throw new IOException("Отсутствует объект " + key + ".");
        return source.getAsJsonObject(key);
    }

    private static String requiredString(JsonObject source, String key, int maxLength) throws IOException {
        if (!source.has(key) || !source.get(key).isJsonPrimitive()
                || !source.get(key).getAsJsonPrimitive().isString()) {
            throw new IOException("Отсутствует строковое поле " + key + ".");
        }
        String value = source.get(key).getAsString().trim();
        if (value.isBlank() || value.length() > maxLength) throw new IOException("Недопустимое значение поля " + key + ".");
        return value;
    }

    private static int requiredInt(JsonObject source, String key) throws IOException {
        try {
            if (!source.has(key) || !source.get(key).isJsonPrimitive()
                    || !source.get(key).getAsJsonPrimitive().isNumber()) throw new NumberFormatException();
            String number = source.get(key).getAsString();
            if (!number.matches("-?\\d+")) throw new NumberFormatException();
            return Integer.parseInt(number);
        } catch (RuntimeException exception) {
            throw new IOException("Поле " + key + " должно быть целым числом.");
        }
    }

    private static void requireKeys(JsonObject object, java.util.Set<String> allowed, String label) throws IOException {
        if (!object.keySet().equals(allowed)) {
            throw new IOException("Недопустимый набор полей в " + label + ".");
        }
    }

    private static String sanitizeMessage(String value) {
        return value.replaceAll("[\\p{Cntrl}§]", " ").replaceAll("\\s+", " ").trim();
    }

    private static String incrementPatchVersion(String version) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^(\\d+)\\.(\\d+)\\.(\\d+)$")
                .matcher(version == null ? "" : version);
        if (!matcher.matches()) return "1.0.1";
        try {
            long patch = Long.parseLong(matcher.group(3));
            if (patch == Long.MAX_VALUE) return matcher.group(1) + "." + matcher.group(2) + ".1";
            return matcher.group(1) + "." + matcher.group(2) + "." + (patch + 1);
        } catch (NumberFormatException exception) {
            return "1.0.1";
        }
    }

    private static void writeAtomic(Path destination, String content) throws IOException {
        Path temporary = destination.resolveSibling(destination.getFileName() + ".tmp");
        Files.writeString(temporary, content, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public record TriggerCondition(String type, int threshold, String itemId, String blockId,
                                   String statusEffectId, String phrase) {
        public TriggerCondition(String type, int threshold) {
            this(type, threshold, null, null, null, null);
        }

        public TriggerCondition(String type, int threshold, String itemId) {
            this(type, threshold, itemId, null, null, null);
        }

        public TriggerCondition(String type, int threshold, String itemId, String blockId) {
            this(type, threshold, itemId, blockId, null, null);
        }

        public TriggerCondition(String type, int threshold, String itemId, String blockId,
                                String statusEffectId) {
            this(type, threshold, itemId, blockId, statusEffectId, null);
        }

        public boolean matchesChatMessage(String message) {
            if (!VectorExtensionSdk.requiresChatPhrase(type)
                    || !VectorExtensionSdk.isValidChatPhrase(phrase)) return false;
            String normalizedMessage = VectorExtensionSdk.normalizeChatMatchText(message);
            String normalizedPhrase = VectorExtensionSdk.normalizeChatMatchText(phrase);
            return !normalizedMessage.isBlank()
                    && (" " + normalizedMessage + " ").contains(" " + normalizedPhrase + " ");
        }

        public boolean matches(VectorExtensionSnapshot snapshot) {
            return matches(snapshot, null, null, null);
        }

        public boolean matches(VectorExtensionSnapshot snapshot, VectorInventorySnapshot inventory) {
            return matches(snapshot, inventory, null, null);
        }

        public boolean matches(VectorExtensionSnapshot snapshot, VectorInventorySnapshot inventory,
                               VectorWorldSnapshot world) {
            return matches(snapshot, inventory, world, null);
        }

        public boolean matches(VectorExtensionSnapshot snapshot, VectorInventorySnapshot inventory,
                               VectorWorldSnapshot world, VectorStatusEffectSnapshot statusEffects) {
            if (VectorExtensionSdk.requiresStatusEffectSnapshot(type)) {
                if (statusEffects == null || !VectorExtensionSdk.isValidStatusEffectId(statusEffectId)) return false;
                boolean active = statusEffects.contains(statusEffectId);
                return switch (type) {
                    case "status_effect_active" -> threshold == 1 && active;
                    case "status_effect_absent" -> threshold == 1 && !active;
                    case "status_effect_duration_below" -> {
                        int duration = statusEffects.durationTicks(statusEffectId);
                        yield duration >= 0 && duration < threshold;
                    }
                    case "status_effect_level_at_least" ->
                            statusEffects.effectLevel(statusEffectId) >= threshold;
                    default -> false;
                };
            }
            if (VectorExtensionSdk.requiresItemId(type)) {
                if (inventory == null || !VectorExtensionSdk.isValidItemId(itemId)) return false;
                return switch (type) {
                    case "selected_hotbar_item_is" -> threshold == 1 && inventory.selectedItemIs(itemId);
                    case "offhand_item_is" -> threshold == 1 && inventory.offhandItemIs(itemId);
                    case "armor_item_equipped" -> threshold == 1 && inventory.armorItemEquipped(itemId);
                    case "inventory_item_count_below" -> inventory.countItem(itemId) < threshold;
                    case "inventory_item_count_at_least" -> inventory.countItem(itemId) >= threshold;
                    default -> false;
                };
            }
            if (VectorExtensionSdk.requiresWorldSnapshot(type)) {
                if (world == null) return false;
                return switch (type) {
                    case "block_below_is" -> threshold == 1
                            && VectorExtensionSdk.isValidBlockId(blockId)
                            && blockId.equals(world.blockBelowId());
                    case "block_light_below" -> world.blockLight() != VectorWorldSnapshot.NO_LIGHT_DATA
                            && world.blockLight() < threshold;
                    case "sky_light_below" -> world.skyLight() != VectorWorldSnapshot.NO_LIGHT_DATA
                            && world.skyLight() < threshold;
                    default -> false;
                };
            }
            return snapshot != null && snapshot.matchesTrigger(type, threshold);
        }
    }

    public static final class Rule {
        public final String trigger;
        public final java.util.List<TriggerCondition> triggers;
        public final boolean requiresPlayerStatusPermission;
        public final java.util.Set<String> requiredReadPermissions;
        public final boolean matchAllTriggers;
        public final boolean fireOnEnter;

        public boolean matchesChatMessage(String message) {
            return !triggers.isEmpty() && matchAllTriggers
                    ? triggers.stream().allMatch(condition -> condition.matchesChatMessage(message))
                    : !triggers.isEmpty() && triggers.stream().anyMatch(condition -> condition.matchesChatMessage(message));
        }

        public boolean isChatOnly() {
            return !triggers.isEmpty()
                    && triggers.stream().allMatch(condition -> VectorExtensionSdk.requiresChatPhrase(condition.type()));
        }

        public boolean matches(VectorExtensionSnapshot snapshot) {
            return matches(snapshot, null, null);
        }

        public boolean matches(VectorExtensionSnapshot snapshot, VectorInventorySnapshot inventory) {
            return matches(snapshot, inventory, null);
        }

        public boolean matches(VectorExtensionSnapshot snapshot, VectorInventorySnapshot inventory,
                               VectorWorldSnapshot world) {
            return matches(snapshot, inventory, world, null);
        }

        public boolean matches(VectorExtensionSnapshot snapshot, VectorInventorySnapshot inventory,
                               VectorWorldSnapshot world, VectorStatusEffectSnapshot statusEffects) {
            if (snapshot == null) return false;
            if (!triggers.isEmpty()) return matchAllTriggers
                    ? triggers.stream().allMatch(condition -> condition.matches(snapshot, inventory, world, statusEffects))
                    : triggers.stream().anyMatch(condition -> condition.matches(snapshot, inventory, world, statusEffects));
            return snapshot.matchesTrigger(trigger, threshold);
        }
        public final java.util.List<VectorOperationRegistry.OperationCall> operations;
        /** Compatibility view for callers that inspect legacy one-action modules. */
        public final String action;
        /** Compatibility view for callers that inspect legacy one-action modules. */
        public final String message;
        public final int threshold;
        public final int cooldownSeconds;

        private Rule(String trigger, java.util.List<VectorOperationRegistry.OperationCall> operations,
                     int threshold, int cooldownSeconds, java.util.Set<String> requiredReadPermissions) {
            this.trigger = trigger;
            this.triggers = java.util.List.of(new TriggerCondition(trigger, threshold));
            this.matchAllTriggers = false;
            this.fireOnEnter = false;
            this.requiredReadPermissions = java.util.Set.copyOf(requiredReadPermissions);
            this.requiresPlayerStatusPermission = this.requiredReadPermissions.contains("player_status_read");
            this.operations = java.util.List.copyOf(operations);
            this.action = operations.size() == 1
                    ? ("hud.notify".equals(operations.get(0).id()) ? "notify"
                    : "chat.send".equals(operations.get(0).id()) ? "chat_send" : null) : null;
            this.message = operations.size() == 1 ? operations.get(0).message() : null;
            this.threshold = threshold;
            this.cooldownSeconds = cooldownSeconds;
        }

        private Rule(java.util.List<TriggerCondition> triggers,
                     java.util.List<VectorOperationRegistry.OperationCall> operations,
                     int cooldownSeconds, java.util.Set<String> requiredReadPermissions,
                     boolean matchAllTriggers, boolean fireOnEnter) {
            this.trigger = null;
            this.triggers = java.util.List.copyOf(triggers);
            this.matchAllTriggers = matchAllTriggers;
            this.fireOnEnter = fireOnEnter;
            this.requiredReadPermissions = java.util.Set.copyOf(requiredReadPermissions);
            this.requiresPlayerStatusPermission = this.requiredReadPermissions.contains("player_status_read");
            this.operations = java.util.List.copyOf(operations);
            this.action = null;
            this.message = null;
            this.threshold = 0;
            this.cooldownSeconds = cooldownSeconds;
        }
    }
}
