package com.editpro.gpu

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FxAssetTest {
    @Test
    fun allBundledTransitionsParse() {
        val dir = listOf(File("src/main/assets/transitions"), File("app/src/main/assets/transitions")).first { it.isDirectory }
        for (file in dir.listFiles().orEmpty()) {
            val result = SimpleTransitionLibrary.parse(file.readText())
            assertTrue("${file.name}: $result", result is SimpleTransitionLibrary.Result.Ok)
        }
    }
}
