package dev.vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * In-memory dialogue memory for the active Minecraft server session.
 * It is shared by voice and phone chat, then archived into durable history
 * when the player disconnects.
 */
public final class VectorSessionContext {
    private static final int MAX_TURNS = 32;
    private static final int MAX_USER_CHARS = 4000;
    private static final int MAX_ASSISTANT_CHARS = 6000;
    private static volatile List<Turn> turns = List.of();

    public record Turn(long timestamp, String user, String assistant) {}

    private VectorSessionContext() {}

    public static synchronized void beginSession() {
        turns = List.of();
    }

    public static synchronized void recordTurn(String user, String assistant) {
        if (user == null || user.isBlank() || assistant == null || assistant.isBlank()) return;
        Turn turn = new Turn(System.currentTimeMillis(),
                limit(user, MAX_USER_CHARS), limit(assistant, MAX_ASSISTANT_CHARS));
        List<Turn> updated = new ArrayList<>(turns);
        if (!updated.isEmpty()) {
            Turn last = updated.get(updated.size() - 1);
            if (last.user().equals(turn.user()) && last.assistant().equals(turn.assistant())) return;
        }
        updated.add(turn);
        if (updated.size() > MAX_TURNS) {
            updated = new ArrayList<>(updated.subList(updated.size() - MAX_TURNS, updated.size()));
        }
        turns = List.copyOf(updated);
    }

    public static synchronized List<Turn> recentTurns(int limit) {
        if (limit <= 0) return List.of();
        List<Turn> snapshot = turns;
        int start = Math.max(0, snapshot.size() - Math.min(MAX_TURNS, limit));
        return Collections.unmodifiableList(new ArrayList<>(snapshot.subList(start, snapshot.size())));
    }

    public static synchronized String buildRecentContext(int maxTurns, int maxChars) {
        if (maxChars <= 0) return "";
        List<String> lines = new ArrayList<>();
        int total = 0;
        for (Turn turn : recentTurns(Math.max(1, Math.min(MAX_TURNS, maxTurns)))) {
            String pair = "Пользователь: " + turn.user() + "\nVECTOR: " + turn.assistant() + "\n";
            lines.add(pair);
            total += pair.length();
        }
        while (lines.size() > 1 && total > maxChars) {
            total -= lines.remove(0).length();
        }
        String result = String.join("", lines);
        return result.length() <= maxChars ? result : result.substring(result.length() - maxChars);
    }

    /** Persists only the just-finished session, then forgets its transient copy. */
    public static void archiveSession() {
        List<Turn> snapshot;
        synchronized (VectorSessionContext.class) {
            snapshot = turns;
            turns = List.of();
        }
        for (Turn turn : snapshot) {
            VectorMemoryStore.recordTurn(turn.user(), turn.assistant());
        }
    }

    private static String limit(String value, int maximum) {
        String clean = value.replace("\u0000", "").trim();
        return clean.length() <= maximum ? clean : clean.substring(0, maximum);
    }
}
