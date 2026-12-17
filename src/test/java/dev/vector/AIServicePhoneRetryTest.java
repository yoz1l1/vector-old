package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AIServicePhoneRetryTest {
    @Test
    void retriesTransientTransportDisconnects() {
        assertTrue(AIService.shouldRetryPhoneConnection(
                new AIService.ProviderTransportException("connection lost", new java.io.IOException("reset"))));
    }

    @Test
    void doesNotRetryPermanentApplicationErrorsAsTransportFailures() {
        assertFalse(AIService.shouldRetryPhoneConnection(
                new IllegalStateException("invalid API key")));
    }
}
