package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import io.xmake.lang.XMakeTestCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame

/** The values a project's description files pass to an argument: read from every file the
 *  description loads, in the order xmake loads them, one walk per question. */
class XMakeUsedArgumentValuesTest : XMakeTestCase() {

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
                XMakeUsedArgumentValues.collect(place, "set_warnings", "target", 0),
            )
        }
    }

    fun testQuestionForOneScopeIgnoresCallsInAnotherScope() {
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

            assertEquals(listOf("binary"), XMakeUsedArgumentValues.collect(place, "set_kind", "target", 0))
            assertEquals(listOf("library"), XMakeUsedArgumentValues.collect(place, "set_kind", "package", 0))
        }
    }

    fun testTheSameQuestionWalksTheDescriptionFilesOnce() {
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

            val first = XMakeUsedArgumentValues.collect(place, "set_warnings", "target", 0)
            val second = XMakeUsedArgumentValues.collect(place, "set_warnings", "target", 0)
            assertSame(first, second)
        }
    }

    fun testEveryValueARestParameterTakesIsReadFromItsPositionOn() {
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
                XMakeUsedArgumentValues.collect(place, "set_languages", "target", 0),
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
            assertEquals(listOf("all", "none"), XMakeUsedArgumentValues.collect(place, "set_warnings", "target", 0))

            val included = projectFile("sub/xmake.lua")
            val document = requireNotNull(PsiDocumentManager.getInstance(project).getDocument(included))
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText("""target("app") set_warnings("verbose") target_end()""")
            }
            PsiDocumentManager.getInstance(project).commitDocument(document)

            assertEquals(
                listOf("all", "verbose"),
                XMakeUsedArgumentValues.collect(place, "set_warnings", "target", 0),
            )
        }
    }
}
