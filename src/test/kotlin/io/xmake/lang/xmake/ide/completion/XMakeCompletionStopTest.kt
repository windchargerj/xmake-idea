package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.completionAnswer

/** Where the plugin's completion stops the result: where its values are all there is, no other
 *  contributor follows; outside a string the names of the scope still follow the values. */
class XMakeCompletionStopTest : XMakeTestCase() {

    fun testThePathValuesStopTheResultInsideAString() {
        publishRuntimeApiTypes("target.add_files" to "paths")
        code {
            file("src/main.c", "int main() {}")
            """add_files("s<caret>")"""
        }.editor {
            val answer = completionAnswer()

            assertEquals(listOf("src/"), answer.unfilteredValues)
            assertTrue("the result must stop inside a string", answer.stopped)
        }
    }

    fun testThePathValuesLeaveTheResultOpenOutsideAString() {
        publishRuntimeApiTypes("target.add_files" to "paths")
        code {
            file("src/main.c", "int main() {}")
            """add_files(s<caret>)"""
        }.editor {
            val answer = completionAnswer()

            assertTrue("the path values must be offered, got ${answer.unfilteredValues}", "src/" in answer.unfilteredValues)
            assertFalse("the names still follow outside a string", answer.stopped)
            completeBasic().shows("src/", "set_kind").hides("target")
        }
    }

    fun testStoppingInsideAStringDoesNotBypassTheEditorsPrefixMatcher() {
        code { """set_kind("s<caret>")""" }.editor {
            val answer = completionAnswer()
            assertTrue(answer.stopped)
            assertTrue("binary" in answer.unfilteredValues)
            completeBasic().shows("shared", "static").hides("binary", "phony", "set_kind")
        }
    }
}
