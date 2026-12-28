package com.storyweaver.app.data

import org.junit.Assert.*
import org.junit.Test

class ModelSelectionTest {
    private val provider = ModelProvider("p", "服务商", "https://example.invalid", "test", listOf("手动"))

    @Test fun refreshKeepsEnabledAndLeavesNewModelsUnchecked() {
        val refreshed = provider.withDiscoveredModels(listOf("在线", "新模型", "在线"))
        assertEquals(listOf("手动"), refreshed.models)
        assertEquals(listOf("手动", "在线", "新模型"), refreshed.availableModels)
    }

    @Test fun deselectedTaskAndDefaultModelsCannotBeCalled() {
        val routes = mapOf(TaskType.STORY to TaskRoute("p", "旧模型"), TaskType.DEFAULT to TaskRoute("p", "旧模型"))
        assertEquals("手动", selectEndpoint(TaskType.STORY, listOf(provider), routes)?.model)
        assertNull(selectEndpoint(TaskType.STORY, listOf(provider.copy(models = emptyList())), routes))
    }
}
