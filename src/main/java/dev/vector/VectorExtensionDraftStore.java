package dev.vector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.UUID;

/** Stores inert AI-generated extension proposals. Proposal files are never executed. */
public final class VectorExtensionDraftStore {
    private static Path draftsDirectory;

    private VectorExtensionDraftStore() {}

    public static synchronized void initialize(Path gameDirectory) {
        draftsDirectory = gameDirectory.resolve("vector-data").resolve("drafts").normalize();
        try {
            Files.createDirectories(draftsDirectory);
            draftsDirectory = draftsDirectory.toRealPath();
        } catch (IOException exception) {
            System.err.println("[VECTOR] Не удалось подготовить каталог черновиков расширений: " + exception.getMessage());
            draftsDirectory = null;
        }
    }

    public static synchronized Path saveProposal(String userRequest, String proposal) throws IOException {
        if (draftsDirectory == null) throw new IOException("Каталог черновиков недоступен.");
        if (userRequest == null || userRequest.isBlank()) throw new IOException("Пустое описание расширения.");
        if (proposal == null || proposal.isBlank()) throw new IOException("ИИ не вернул описание расширения.");

        String safeRequest = limit(userRequest.trim(), 4000);
        String safeProposal = limit(proposal.trim(), 12000);
        String id = UUID.randomUUID().toString();
        String document = "# Черновик расширения VECTOR\n\n"
                + "- ID черновика: " + id + "\n"
                + "- Статус: awaiting_review\n"
                + "- Исполняемый код: отсутствует\n\n"
                + "## Запрос\n\n" + safeRequest + "\n\n"
                + "## Предложение ИИ\n\n" + safeProposal + "\n";

        Path destination = draftsDirectory.resolve(id + ".md").normalize();
        if (!destination.startsWith(draftsDirectory)) throw new IOException("Недопустимый путь черновика.");
        Path temporary = draftsDirectory.resolve(id + ".tmp");
        Files.writeString(temporary, document, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
        return destination;
    }

    public static synchronized java.util.List<Path> listDrafts() throws IOException {
        if (draftsDirectory == null) throw new IOException("Каталог черновиков недоступен.");
        try (var files = Files.list(draftsDirectory)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".md"))
                    .sorted((left, right) -> {
                        try {
                            return Files.getLastModifiedTime(right).compareTo(Files.getLastModifiedTime(left));
                        } catch (IOException ignored) {
                            return right.getFileName().toString().compareTo(left.getFileName().toString());
                        }
                    }).limit(50).toList();
        }
    }

    public static synchronized String readDraft(Path draft) throws IOException {
        if (draftsDirectory == null || draft == null) throw new IOException("Черновик недоступен.");
        Path normalized = draft.toAbsolutePath().normalize();
        if (!normalized.startsWith(draftsDirectory) || !normalized.getFileName().toString().endsWith(".md")
                || !Files.isRegularFile(normalized)) {
            throw new IOException("Недопустимый путь черновика.");
        }
        Path realDraft = normalized.toRealPath();
        if (!realDraft.startsWith(draftsDirectory) || Files.size(realDraft) > 16000) {
            throw new IOException("Недопустимое расположение или размер черновика.");
        }
        return Files.readString(realDraft, StandardCharsets.UTF_8);
    }

    public static synchronized Path getDraftsDirectory() {
        return draftsDirectory;
    }

    private static String limit(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
