package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage

class LocalModuleTextPsiParserTest : XMakeTestCase() {

    fun testParsesExactTextWithExplicitProject() {
        val text = "local function exported()\nend"

        val file = requireNotNull(LocalModuleTextPsiParser.parse(text, project))

        assertEquals(project, file.project)
        assertEquals("module.lua", file.name)
        assertSame(XMakeLanguage, file.language)
        assertEquals(text, file.text)
    }

    fun testParsingAlwaysUsesTheCallerProject() {
        val text = "return {}"

        val file = requireNotNull(LocalModuleTextPsiParser.parse(text, project))

        assertEquals(project, file.project)
        assertEquals("module.lua", file.name)
        assertSame(XMakeLanguage, file.language)
        assertEquals(text, file.text)
    }
}
