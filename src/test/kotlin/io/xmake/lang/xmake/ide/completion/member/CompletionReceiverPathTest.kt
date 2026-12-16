package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.completionParametersAt
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.site.CompletionSite
import io.xmake.lang.xmake.ide.completion.site.MemberAccessSyntax

/** The receiver is split before type inference: its first segment names a binding, later
 *  segments are qualifiers, and the completion path keeps the semantic qualifier after a
 *  module binding. */
class CompletionReceiverPathTest : XMakeTestCase() {

    fun testSplitsABindingFromItsQualifiers() {
        val corePath = MemberAccessSyntax("core.base.json", MemberAccess.DOT)
        assertEquals("core", corePath.bindingName)
        assertEquals(listOf("base", "json"), corePath.qualifierSegments)

        val importedPath = MemberAccessSyntax("j.module", MemberAccess.DOT)
        assertEquals("j", importedPath.bindingName)
        assertEquals(listOf("module"), importedPath.qualifierSegments)
    }

    fun testABareBuiltinModuleCompletesItsOwnMembers() {
        val result = detectMemberContext("os.<caret>")

        val module = assertInstanceOf(result, CompletionContext.MemberAccess.Module::class.java)
        assertEquals("os", module.modulePath)
        assertFalse(module.hasUnknownMembers)
    }

    /** `core.base` is not a directly visible bare module here. Returning no context is safer
     *  than reducing it to `core`; an imported canonical path is the way dotted module access
     *  is resolved. */
    fun testADottedBuiltinPathIsNotReducedToItsRootModule() {
        assertNull(detectMemberContext("core.base.<caret>"))
    }

    fun testAnUnknownColonReceiverHasNoInstanceFallback() {
        assertNull(detectMemberContext("target:<caret>"))
    }

    private fun detectMemberContext(code: String): CompletionContext.MemberAccess? {
        var result: CompletionContext.MemberAccess? = null
        this.code { code }.editor {
            val parameters = completionParametersAt(position, file, caretOffset, editor)
            result = CompletionMemberAccessAnalyzer.detect(requireNotNull(CompletionSite.from(parameters)))
        }
        return result
    }
}
