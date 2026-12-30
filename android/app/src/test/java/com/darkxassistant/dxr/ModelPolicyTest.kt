package com.darkxassistant.dxr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPolicyTest {
    @Test fun freeModelsNeedNoPaidConfirmation() {
        assertFalse(ModelPolicy.requiresConfirmation("openrouter/free", null))
        assertFalse(ModelPolicy.requiresConfirmation("provider/free", true))
    }
    @Test fun unknownAndPaidModelsRequireConfirmation() {
        assertTrue(ModelPolicy.requiresConfirmation("provider/unknown", null))
        assertTrue(ModelPolicy.requiresConfirmation("provider/paid", false))
    }
}
