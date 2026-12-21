package com.morogoyo.ideavault

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Sprint2ReviewFixTest {
    @Test
    fun libraryAndWidgetLoaderRecordPromptSurfaces() {
        val library = File("src/main/java/com/morogoyo/ideavault/ui/LibraryScreen.kt").readText()
        val loader = File("src/main/java/com/morogoyo/ideavault/widget/EncryptedWidgetContentLoader.kt").readText()
        assertTrue(library.contains("PromptSurfacePaths.library"))
        assertTrue(loader.contains("PromptSurfacePaths.widgetLoader"))
        assertFalse(library.contains("peekVisible()"))
        assertFalse(loader.contains("peekVisible()"))
    }
}
