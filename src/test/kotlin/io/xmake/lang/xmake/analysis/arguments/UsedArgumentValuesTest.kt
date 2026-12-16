package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import io.xmake.lang.XMakeTestCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame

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

    fun testRepeatedLookupsReuseCachedValues() {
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

            val first = UsedArgumentValues.collect(place, "set_warnings", "target", 0)
            val second = UsedArgumentValues.collect(place, "set_warnings", "target", 0)
            assertSame(first, second)
        }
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
