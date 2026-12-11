package dev.vector;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VectorMemoryStoreTest {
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
