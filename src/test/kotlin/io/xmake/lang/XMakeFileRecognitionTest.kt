package io.xmake.lang

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class XMakeFileRecognitionTest : BasePlatformTestCase() {

    /** Use identical content so a detector can't mistake an ordinary Lua module for a project. */
    fun testOnlyProjectDescriptionsGetTheXmakeLanguage() {
        fun languageOf(path: String) = myFixture.addFileToProject(path, "target(\"app\")\n").language.id

        assertEquals("xmake.lua", languageOf("src/xmake.lua"))
        assertEquals("xmake.lua", languageOf("lib/XMake.Lua"))
        for (name in listOf("build.lua", "modules/xmake_helper.lua", "other.xmake.lua", "xmake.lua.txt")) {
            assertFalse("$name must not be a project description", languageOf(name) == "xmake.lua")
        }
    }
}
