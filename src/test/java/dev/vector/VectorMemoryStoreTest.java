package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VectorMemoryStoreTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void recordTurnAndMemoryBoundPersistedText() throws Exception {
        long originalHistoryLimit = VectorConfig.historyMaxBytes;
        long originalMemoryLimit = VectorConfig.memoryMaxBytes;
        try {
            VectorConfig.historyMaxBytes = 1024 * 1024;
            VectorConfig.memoryMaxBytes = 1024 * 1024;
            VectorMemoryStore.initialize(temporaryDirectory);
            String oversized = "слово ".repeat(20_000);

            VectorMemoryStore.recordTurn(oversized, oversized);
            List<JsonObject> history = VectorMemoryStore.recentHistory(5);

            assertEquals(1, history.size());
            assertEquals(7_000, history.get(0).get("user").getAsString().codePointCount(0,
                    history.get(0).get("user").getAsString().length()));
            assertTrue(VectorMemoryStore.addMemory("test", oversized, 3, false));
            List<JsonObject> memories = VectorMemoryStore.searchMemories("слово", 5);
            assertEquals(1, memories.size());
            assertEquals(7_000, memories.get(0).get("content").getAsString().codePointCount(0,
                    memories.get(0).get("content").getAsString().length()));
        } finally {
            VectorConfig.historyMaxBytes = originalHistoryLimit;
            VectorConfig.memoryMaxBytes = originalMemoryLimit;
        }
    }

    @Test
    void historySearchMatchesInflectedRussianTermsForRememberRequests() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        VectorMemoryStore.recordTurn(
                "Напоминай мне, если здоровье станет низким.",
                "Хорошо, предупрежу о низком здоровье.");

        List<JsonObject> found = VectorMemoryStore.searchHistory(
                "помнишь, я просил оповещать меня когда у меня мало здоровья?", 4);

        assertEquals(1, found.size());
    }

    @Test
    void appendRepairsInterruptedTrailingRecordBeforeWritingNewTurn() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        Path history = VectorMemoryStore.getRoot().resolve("history.jsonl");
        Files.writeString(history, "{\"user\":\"complete\",\"assistant\":\"preserved reply\"}\n{\"user\":\"torn");
        VectorMemoryStore.recordTurn("new turn", "reply");

        List<JsonObject> records = VectorMemoryStore.recentHistory(10);
        assertEquals(2, records.size());
        assertEquals("complete", records.get(0).get("user").getAsString());
        assertEquals("new turn", records.get(1).get("user").getAsString());
    }

    @Test
    void memoryAppendRepairsInterruptedTrailingRecordBeforeWritingNewFact() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        Path memories = VectorMemoryStore.getRoot().resolve("memories.jsonl");
        Files.writeString(memories, "{\"content\":\"complete\"}\n{\"content\":\"torn");

        assertTrue(VectorMemoryStore.addMemory("test", "new fact", 2, false));

        List<JsonObject> records = VectorMemoryStore.recentMemories(10);
        assertEquals(2, records.size());
        assertEquals("new fact", records.get(0).get("content").getAsString());
        assertEquals("complete", records.get(1).get("content").getAsString());
    }

    @Test
    void interruptedMemoryTailDoesNotConsumeConfiguredStorageBudget() throws Exception {
        long originalLimit = VectorConfig.memoryMaxBytes;
        try {
            VectorConfig.memoryMaxBytes = 1024 * 1024;
            VectorMemoryStore.initialize(temporaryDirectory);
            assertTrue(VectorMemoryStore.addMemory("test", "preserved fact", 2, false));
            Path memories = VectorMemoryStore.getRoot().resolve("memories.jsonl");
            Files.writeString(memories, Files.readString(memories) + "{\"content\":\"" + "x".repeat(5_000));

            VectorConfig.memoryMaxBytes = 1024;
            assertTrue(VectorMemoryStore.addMemory("test", "new fact", 2, false));

            List<JsonObject> records = VectorMemoryStore.recentMemories(10);
            assertEquals(2, records.size());
            assertEquals("new fact", records.get(0).get("content").getAsString());
            assertEquals("preserved fact", records.get(1).get("content").getAsString());
        } finally {
            VectorConfig.memoryMaxBytes = originalLimit;
        }
    }

    @Test
    void recentHistorySkipsValidJsonWithNonStringDialogueFields() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        Path history = VectorMemoryStore.getRoot().resolve("history.jsonl");
        Files.writeString(history, """
                {"user":{"text":"wrong type"},"assistant":"must be skipped"}
                {"user":"wrong assistant type","assistant":["not a string"]}
                {"user":"valid user","assistant":"valid assistant"}
                """);

        List<JsonObject> records = VectorMemoryStore.recentHistory(10);

        assertEquals(1, records.size());
        assertEquals("valid user", records.get(0).get("user").getAsString());
        assertEquals("valid assistant", records.get(0).get("assistant").getAsString());
    }

    @Test
    void recentHistoryFillsRequestedTurnCountAfterSkippingInvalidTailRecords() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        Path history = VectorMemoryStore.getRoot().resolve("history.jsonl");
        Files.writeString(history, """
                {"user":"older valid turn","assistant":"older reply"}
                {"user":"newer valid turn","assistant":"newer reply"}
                {"user":{"text":"invalid user type"},"assistant":"ignored"}
                {"user":"invalid assistant type","assistant":["ignored"]}
                """);

        List<JsonObject> records = VectorMemoryStore.recentHistory(2);

        assertEquals(2, records.size());
        assertEquals("older valid turn", records.get(0).get("user").getAsString());
        assertEquals("newer valid turn", records.get(1).get("user").getAsString());
    }

    @Test
    void recentHistoryDoesNotScanBeyondConfiguredTail() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        Path history = VectorMemoryStore.getRoot().resolve("history.jsonl");
        Files.writeString(history, "x".repeat(9 * 1024 * 1024) + "\n"
                + "{\"user\":\"latest\",\"assistant\":\"latest reply\"}\n");

        List<JsonObject> records = VectorMemoryStore.recentHistory(10);

        assertEquals(1, records.size());
        assertEquals("latest", records.get(0).get("user").getAsString());
    }

    @Test
    void duplicateDetectionUsesThePersistedTruncatedContent() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        String longFact = "a".repeat(7_000) + "first suffix";
        String samePersistedFact = "a".repeat(7_000) + "different suffix";

        assertTrue(VectorMemoryStore.addMemory("test", longFact, 2, false));
        assertTrue(VectorMemoryStore.addMemory("test", samePersistedFact, 5, true));
        assertEquals(1, VectorMemoryStore.recentMemories(10).size());
    }

    @Test
    void fullMemoryBudgetRejectsNewFactsWithoutEvictingPinnedEntries() throws Exception {
        long originalLimit = VectorConfig.memoryMaxBytes;
        try {
            VectorConfig.memoryMaxBytes = 1024 * 1024;
            VectorMemoryStore.initialize(temporaryDirectory);
            assertTrue(VectorMemoryStore.addMemory("test", "important pinned fact", 5, true));
            VectorConfig.memoryMaxBytes = 1;

            assertEquals(false, VectorMemoryStore.addMemory("test", "new fact", 1, false));
            assertEquals(1, VectorMemoryStore.searchMemories("important", 10).size());
        } finally {
            VectorConfig.memoryMaxBytes = originalLimit;
        }
    }

    @Test
    void explicitRemovalCanDeletePinnedFactAndPreservesOtherFacts() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        assertTrue(VectorMemoryStore.addMemory("test", "pinned fact", 5, true));
        assertTrue(VectorMemoryStore.addMemory("test", "ordinary fact", 2, false));

        assertTrue(VectorMemoryStore.removeMemory("  PINNED   fact "));
        assertEquals(1, VectorMemoryStore.searchMemories("ordinary", 10).size());
        assertEquals(0, VectorMemoryStore.searchMemories("pinned", 10).size());
        assertEquals(false, VectorMemoryStore.removeMemory("missing fact"));
    }

    @Test
    void memoryRemovalIgnoresBlankLinesButRejectsOversizedRecords() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        assertTrue(VectorMemoryStore.addMemory("test", "target fact", 2, false));
        Path memories = VectorMemoryStore.getRoot().resolve("memories.jsonl");
        Files.writeString(memories, "\n" + Files.readString(memories) + "\n");

        assertTrue(VectorMemoryStore.removeMemory("target fact"));
        assertEquals(0, VectorMemoryStore.recentMemories(10).size());
    }

    @Test
    void memoryRemovalRefusesToDiscardMalformedRecords() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        assertTrue(VectorMemoryStore.addMemory("test", "target fact", 2, false));
        Path memories = VectorMemoryStore.getRoot().resolve("memories.jsonl");
        Files.writeString(memories, Files.readString(memories) + "{malformed record}\n");
        String original = Files.readString(memories);

        assertEquals(false, VectorMemoryStore.removeMemory("target fact"));

        assertEquals(original, Files.readString(memories));
        assertEquals(false, Files.exists(memories.resolveSibling("memories.tmp")));
    }

    @Test
    void historyCompactionLeavesOriginalUntouchedWhenARecordIsMalformed() throws Exception {
        long originalLimit = VectorConfig.historyMaxBytes;
        try {
            VectorConfig.historyMaxBytes = 1024 * 1024;
            VectorMemoryStore.initialize(temporaryDirectory);
            Path history = VectorMemoryStore.getRoot().resolve("history.jsonl");
            Files.writeString(history, "{\"user\":\"preserve me\"}\n{malformed record}\n");
            String beforeAppend = Files.readString(history);
            VectorConfig.historyMaxBytes = 1;

            VectorMemoryStore.recordTurn("new turn", "reply");

            String afterAppend = Files.readString(history);
            assertTrue(afterAppend.startsWith(beforeAppend));
            assertTrue(afterAppend.contains("\"user\":\"new turn\""));
            assertEquals(false, Files.exists(history.resolveSibling("history.tmp")));
        } finally {
            VectorConfig.historyMaxBytes = originalLimit;
        }
    }


    @Test
    void malformedMemoryFieldsDoNotBreakSearchOrRecentListing() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        Path memories = VectorMemoryStore.getRoot().resolve("memories.jsonl");
        Files.writeString(memories, """
                {"content":{"nested":true},"timestamp":{}}
                {"content":"bad importance","importance":"high","timestamp":"yesterday"}
                {"content":"valid fact","importance":3,"timestamp":123}
                """);

        List<JsonObject> recent = VectorMemoryStore.recentMemories(10);
        List<JsonObject> matches = VectorMemoryStore.searchMemories("valid fact", 10);

        assertEquals(2, recent.size());
        assertEquals("valid fact", recent.get(0).get("content").getAsString());
        assertEquals(1, matches.size());
        assertEquals("valid fact", matches.get(0).get("content").getAsString());
    }


    @Test
    void memorySearchUsesWholeTokensInsteadOfSubstrings() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        assertTrue(VectorMemoryStore.addMemory("test", "catalog contains useful entries", 5, false));
        assertTrue(VectorMemoryStore.addMemory("test", "a cat is an animal", 3, false));

        List<JsonObject> results = VectorMemoryStore.searchMemories("cat", 10);

        assertEquals(1, results.size());
        assertEquals("a cat is an animal", results.get(0).get("content").getAsString());
    }

    @Test
    void repeatedQueryTermsDoNotInflateMemoryMatchScore() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        assertTrue(VectorMemoryStore.addMemory("test", "alpha beta gamma", 2, false));

        List<JsonObject> results = VectorMemoryStore.searchMemories("alpha alpha alpha beta", 10);

        assertEquals(1, results.size());
        assertEquals(2, results.get(0).get("_matchScore").getAsInt());
    }

    @Test
    void memorySearchIgnoresQueriesWithoutMeaningfulTokens() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        assertTrue(VectorMemoryStore.addMemory("test", "ordinary saved fact", 2, false));

        assertEquals(0, VectorMemoryStore.searchMemories("a b c", 10).size());
    }

    @Test
    void recentMemoriesReturnsNewestFirstAndHonorsBoundedLimit() throws Exception {
        VectorMemoryStore.initialize(temporaryDirectory);
        for (int i = 0; i < 105; i++) {
            assertTrue(VectorMemoryStore.addMemory("test", "fact-" + i, 2, false));
            Thread.sleep(2L);
        }

        List<JsonObject> recent = VectorMemoryStore.recentMemories(100);

        assertEquals(100, recent.size());
        assertEquals("fact-104", recent.get(0).get("content").getAsString());
        assertEquals("fact-5", recent.get(99).get("content").getAsString());
        assertEquals(0, VectorMemoryStore.recentMemories(0).size());
    }

    @Test
    void oversizedCorruptLineIsSkippedWithoutConsumingTheNextRecord() throws IOException {
        String input = "x".repeat(70_000) + "\n{\"content\":\"valid\"}\n";
        try (BufferedReader reader = new BufferedReader(new StringReader(input))) {
            assertEquals("\\0", VectorMemoryStore.readBoundedLine(reader));
            assertEquals("{\"content\":\"valid\"}", VectorMemoryStore.readBoundedLine(reader));
            assertEquals(null, VectorMemoryStore.readBoundedLine(reader));
        }
    }

    @Test
    void boundedSearchRetainsOnlyBestMatchesAndReturnsStableRanking() {
        Comparator<JsonObject> order = Comparator
                .comparingInt((JsonObject item) -> item.get("_matchScore").getAsInt()).reversed()
                .thenComparing(Comparator.comparingInt(
                        (JsonObject item) -> item.get("importance").getAsInt()).reversed())
                .thenComparing(Comparator.comparingLong(
                        (JsonObject item) -> item.get("timestamp").getAsLong()).reversed());
        PriorityQueue<JsonObject> best = new PriorityQueue<>(2, order.reversed());

        VectorMemoryStore.retainBestMatch(best, entry("low", 1, 5, 100), 2);
        VectorMemoryStore.retainBestMatch(best, entry("high", 3, 1, 100), 2);
        VectorMemoryStore.retainBestMatch(best, entry("middle", 2, 5, 100), 2);
        VectorMemoryStore.retainBestMatch(best, entry("best", 3, 5, 200), 2);

        List<JsonObject> result = new ArrayList<>(best);
        result.sort(order);

        assertEquals(2, result.size());
        assertEquals(List.of("best", "high"),
                result.stream().map(item -> item.get("content").getAsString()).toList());
    }

    @Test
    void boundedSearchIgnoresNonPositiveLimit() {
        PriorityQueue<JsonObject> best = new PriorityQueue<>(1, Comparator.comparingInt(
                (JsonObject item) -> item.get("_matchScore").getAsInt()).reversed());
        VectorMemoryStore.retainBestMatch(best, entry("ignored", 5, 5, 1), 0);
        assertEquals(0, best.size());
    }

    private static JsonObject entry(String content, int score, int importance, long timestamp) {
        JsonObject item = new JsonObject();
        item.addProperty("content", content);
        item.addProperty("_matchScore", score);
        item.addProperty("importance", importance);
        item.addProperty("timestamp", timestamp);
        return item;
    }
}
