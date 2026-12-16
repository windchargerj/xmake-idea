package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.language.xmakeCatalogSource

class UsedArgumentValuesTest : XMakeTestCase() {

    fun testCollectWalksEveryDescriptionFileTheProjectLoads() {
        code {
            file("sub/xmake.lua", """target("app") set_warnings("none") target_end()""")
            """
            includes("sub")
            target("demo")
                set_warnings("all")
            target_end()
            """.trimIndent()
        }.editor {
            val place = identifiers("set_warnings").first()

            assertEquals(
                listOf("all", "none"),
                UsedArgumentValues.collect(place, "set_warnings", "target", 0),
            )
        }
    }

    fun testValuesAreIsolatedByScope() {
        code {
            """
            target("demo")
                set_kind("binary")
            target_end()
            package("pkg")
                set_kind("library")
            package_end()
            """.trimIndent()
        }.editor {
            val place = identifiers("set_kind").first()

            assertEquals(listOf("binary"), UsedArgumentValues.collect(place, "set_kind", "target", 0))
            assertEquals(listOf("library"), UsedArgumentValues.collect(place, "set_kind", "package", 0))
        }
    }

    fun testRepeatedLookupsSeeNewIncludesFromBothFiles() {
        code {
            """
            includes("sub")
            target("demo")
                set_warnings("all")
            target_end()
            """.trimIndent()
        }.editor {
            val place = identifiers("set_warnings").single()
            fun warnings() = UsedArgumentValues.collect(place, "set_warnings", "target", 0)

            repeat(2) { assertEquals(listOf("all"), warnings()) }
            val sub = addFile("sub/xmake.lua", """target("app") set_warnings("none") set_warnings("all") target_end()""")
            val expected = listOf("all", "none")
            assertEquals(expected, warnings())
            assertEquals(expected, UsedArgumentValues.collect(sub, "set_warnings", "target", 0))
            assertEquals(expected, warnings())
        }
    }

    fun testRepeatedArgumentQueriesDoNotReadTheCatalogForEveryMatchingCall() {
        val calls = List(32) { "set_warnings('none')" }
        val sub = "target('app')\n${calls.joinToString("\n")}\ntarget_end()"
        myFixture.addFileToProject("sub/xmake.lua", sub)
        val root = configureXMakeLua("includes('sub')\ntarget('demo') set_warnings('all') target_end()")
        val catalog = project.xmakeCatalogSource
        var reads = 0
        val source = object : XMakeCatalogSource by catalog {
            override fun apiSnapshot() = catalog.apiSnapshot().also { reads++ }
            override fun apiCatalog() = catalog.apiCatalog().also { reads++ }
        }
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, source, testRootDisposable)

        fun warnings() = UsedArgumentValues.collect(root, "set_warnings", "target", 0)
        val expected = listOf("all", "none")
        assertEquals(expected, warnings())
        reads = 0
        repeat(5) { assertEquals(expected, warnings()) }
        assertTrue("Repeated argument queries read the API catalog $reads times", reads < calls.size)
    }

    fun testVariadicParameterIncludesTrailingArguments() {
        code {
            file("sub/xmake.lua", """target("app") set_languages("cxx17", "c99") target_end()""")
            """
            includes("sub")
            target("demo")
                set_languages("c", "c++")
            target_end()
            """.trimIndent()
        }.editor {
            val place = identifiers("set_languages").first()

            assertEquals(
                listOf("c", "c++", "cxx17", "c99"),
                UsedArgumentValues.collect(place, "set_languages", "target", 0),
            )
        }
    }

    fun testCollectSeesAnEditToAnIncludedDescriptionFile() {
        code {
            file("sub/xmake.lua", """target("app") set_warnings("none") target_end()""")
            """
            includes("sub")
            target("demo")
                set_warnings("all")
            target_end()
            """.trimIndent()
        }.editor {
            val place = identifiers("set_warnings").first()
            assertEquals(listOf("all", "none"), UsedArgumentValues.collect(place, "set_warnings", "target", 0))

            val included = projectFile("sub/xmake.lua")
            val document = requireNotNull(PsiDocumentManager.getInstance(project).getDocument(included))
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText("""target("app") set_warnings("verbose") target_end()""")
            }
            PsiDocumentManager.getInstance(project).commitDocument(document)

            assertEquals(
                listOf("all", "verbose"),
                UsedArgumentValues.collect(place, "set_warnings", "target", 0),
            )
        }
    }
}
