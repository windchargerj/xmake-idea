package io.xmake.lang.xmake.language

import com.intellij.lang.Language
import com.intellij.lang.LanguageParserDefinitions
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStringLiteral

class XMakeLanguageWiringTest : XMakeTestCase() {

    fun testRegisteredParserAndFileTypeShareTheXMakeLanguage() {
        val file = myFixture.addFileToProject("xmake.lua", "local value = 1")
        val parser = requireNotNull(LanguageParserDefinitions.INSTANCE.forLanguage(file.language))

        assertSame(XMakeLanguage, Language.findLanguageByID("xmake.lua"))
        assertSame(XMakeLanguage, XMakeFileType.language)
        assertSame(XMakeLanguage, parser.fileNodeType.language)
        assertSame(parser.fileNodeType, file.node.elementType)
        assertTrue(file is XMakeFile)
        assertSame(XMakeLanguage, file.language)
        assertSame(XMakeFileType, file.fileType)
    }

    /** xmake gives a file its role by loading it: as the project description, through `includes`
     *  or `add_subdirs`, or as a module a script imports. The analysis reads every file of the
     *  XMake language as one whole description scope, so only the file named `xmake.lua` carries
     *  the language; another `.lua` file stays out of it until the analysis knows a file's role. */
    fun testOnlyTheFileNamedXmakeLuaCarriesTheLanguage() {
        val included = myFixture.addFileToProject("build.lua", "target(\"included\")\ntarget_end()\n")
        val module = myFixture.addFileToProject("modules/hello.lua", "function greet()\nend\n")
        val description = configureXMakeLua("includes(\"build\")\n")

        assertEquals(XMakeFileType, description.fileType)
        listOf(included, module).forEach { file ->
            assertTrue("${file.name} must stay out of the XMake language", file.fileType !== XMakeFileType)
        }
    }

    /** xmake looks for `xmake.lua` through the file system (`core/main.lua`, `main._find_root`),
     *  which finds it whatever its case where the file system ignores the case. */
    fun testTheFileNamedXmakeLuaCarriesTheLanguageWhateverItsCase() {
        listOf("XMAKE.LUA", "Xmake.Lua", "xmake.LUA").forEach { name ->
            val file = myFixture.addFileToProject("$name/$name", "target(\"demo\")\ntarget_end()\n")

            assertEquals(name, XMakeFileType, file.fileType)
            assertSame(name, XMakeLanguage, file.language)
            assertTrue(name, file is XMakeFile)
        }
    }

    fun testRegisteredAstFactoryCreatesIdentifierAndStringLeaves() {
        val file = configureXMakeLua("""target("app")""")

        assertTrue(file.findElementAt(0) is LuaIdentifier)
        assertTrue(file.findElementAt(file.text.indexOf("app")) is LuaStringLiteral)
    }
}
