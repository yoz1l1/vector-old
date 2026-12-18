package dev.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VectorModuleRequestServiceTest {
    @Test
    void recognizesRequestsToEditExistingModules() {
        assertTrue(VectorModuleRequestService.isModuleEditIntent("измени модуль наблюдения за чатом"));
        assertTrue(VectorModuleRequestService.isModuleEditIntent("переделай уведомления этого модуля на русском"));
        assertTrue(VectorModuleRequestService.isModuleEditIntent("добавь условие в него"));
    }

    @Test
    void editingDoesNotRouteIntoNewModuleCreation() {
        assertFalse(VectorModuleRequestService.isModuleIntent("измени модуль наблюдения за чатом"));
        assertTrue(VectorModuleRequestService.isModuleIntent("создай модуль для уведомлений о голоде"));
    }
}
