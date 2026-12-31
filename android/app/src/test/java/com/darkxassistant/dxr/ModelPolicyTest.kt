package com.darkxassistant.dxr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPolicyTest {
    @Test fun selectionUsesOnlyAvailableFreeModels() {
        val auto = AiModel("openrouter/free", "Auto", "openrouter", true, false)
        val free = AiModel("test/free", "Free", "test", true, true)
        val paid = AiModel("test/paid", "Paid", "test", false, false)
        assertEquals(free.id, ModelPolicy.preferredFree(listOf(auto, free, paid), free.id))
        assertEquals(auto.id, ModelPolicy.preferredFree(listOf(auto, free, paid), paid.id))
        assertEquals(free.id, ModelPolicy.preferredFree(listOf(free), "missing"))
        assertEquals("", ModelPolicy.preferredFree(listOf(paid), "missing"))
        assertEquals("", ModelPolicy.preferredFree(emptyList(), "missing"))
    }
    @Test fun freeModelsNeedNoPaidConfirmation() {
        assertFalse(ModelPolicy.requiresConfirmation("openrouter/free", null))
        assertFalse(ModelPolicy.requiresConfirmation("provider/free", true))
    }
    @Test fun unknownAndPaidModelsRequireConfirmation() {
        assertTrue(ModelPolicy.requiresConfirmation("provider/unknown", null))
        assertTrue(ModelPolicy.requiresConfirmation("provider/paid", false))
    }
}
