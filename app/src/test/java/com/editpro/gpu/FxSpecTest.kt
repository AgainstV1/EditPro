package com.editpro.gpu

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FxSpecTest {
    @Test
    fun parsesAndRejects() {
        val errors = mutableListOf<String>()
        val ok = FxSpec.parse(JSONObject("""{"shape":"tear","edge":{"width":0.02,"color":"#FFF8EC"}}"""), errors)
        assertNotNull(ok)
        assertTrue(errors.isEmpty())
        assertEquals(0f, ok!!.ease(0.0), 0f)
        assertEquals(1f, ok.ease(1.0), 0f)
        assertNull(FxSpec.parse(JSONObject("""{"shape":"banana","typo":1}"""), errors))
        assertEquals(2, errors.size)
    }
}
