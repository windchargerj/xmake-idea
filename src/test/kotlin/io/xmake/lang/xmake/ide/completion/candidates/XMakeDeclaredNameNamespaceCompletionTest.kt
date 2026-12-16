package io.xmake.lang.xmake.ide.completion.candidates

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemantic
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.ide.completion.CompletionLookupContextResolver
import io.xmake.lang.xmake.language.XMakeFile

/** Declared-name completion follows the same namespace rule as resolution: a short name is
 *  global or belongs to the current namespace, never to an unrelated namespace. */
class XMakeDeclaredNameNamespaceCompletionTest : XMakeTestCase() {

    fun testCurrentAndGlobalNamesResolveButAnotherNamespaceDoesNot() {
        configureXMakeLua(
            """
            target("global")
            target_end()
            namespace("other")
                target("other-target")
                target_end()
            namespace_end()
            namespace("current")
                target("current-target")
                target_end()
                add_deps("<caret>")
            namespace_end()
            """.trimIndent(),
        )
        val file = myFixture.file as XMakeFile
        val offset = myFixture.caretOffset
        val place = file.findElementAt(offset)
        val context = CompletionLookupContextResolver.inferLookupView(file, offset)
        val values = XMakeCompletionCandidateCollector.visibleDeclaredNameValues(
            place = place,
            semantic = ArgumentSemantic.TARGET_NAME,
            apiContext = context,
            allValues = listOf("builtin-target", "global", "current-target", "other-target"),
        )
        assertEquals("current namespace candidates", listOf("builtin-target", "current-target", "global"), values)
    }

    fun testAnUnknownCallingScopeKeepsOnlyGlobalShortNames() {
        configureXMakeLua(
            """
            target("global")
            target_end()
            namespace("nested")
                target("nested")
                target_end()
            namespace_end()
            """.trimIndent(),
        )
        val file = myFixture.file as XMakeFile
        val place = file.findElementAt(0)
        val context = CompletionLookupContextResolver.inferLookupView(file, 0).copy(
            root = DomainRoot.Unknown,
            callersUnknown = true,
        )
        val values = XMakeCompletionCandidateCollector.visibleDeclaredNameValues(
            place = place,
            semantic = ArgumentSemantic.TARGET_NAME,
            apiContext = context,
            allValues = listOf("global", "nested"),
        )
        assertEquals("unknown callers keep global candidates", listOf("global"), values)
    }
}
