package io.xmake.lang.xmake.language

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFile

class XMakeLanguageWiringTest : XMakeTestCase() {

    fun testGenericAndConcreteWiringShareLanguageIdentity() {
        val parserDefinition = XMakeParserDefinition()
        val file = configureXMakeLua("local value = 1")

        assertSame(XMakeLanguage, XMakeLanguage.INSTANCE)
        assertSame(XMakeLanguage, XMakeFileType.language)
        assertSame(XMakeLanguage, parserDefinition.fileNodeType.language)
        assertTrue(LuaFile::class.java.isAssignableFrom(XMakeFile::class.java))
        assertSame(XMakeFile::class.java, file.javaClass)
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
            assertSame(name, XMakeFile::class.java, file.javaClass)
        }
    }

    fun testEpWrappersHavePublicNoArgConstructors() {
        assertNotNull(XMakeASTFactory::class.java.getConstructor().newInstance())
        assertNotNull(XMakeParserDefinition::class.java.getConstructor().newInstance())
        assertSame(XMakeFileType, XMakeFileType.INSTANCE)
    }
}
