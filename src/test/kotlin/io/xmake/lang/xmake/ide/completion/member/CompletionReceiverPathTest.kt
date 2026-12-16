package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.ide.completion.CompletionLookupContextResolver
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.language.XMakeFile

/** The receiver is split before type inference: its first segment names a binding, later
 *  segments are qualifiers, and the completion path keeps the semantic qualifier after a
 *  module binding. */
class CompletionReceiverPathTest : XMakeTestCase() {

    fun testSplitsABindingFromItsQualifiers() {
        val corePath = CompletionReceiverResolver.receiverPathOf(candidate("core.base.json"))
        assertEquals("core", corePath.bindingName)
        assertEquals(listOf("base", "json"), corePath.qualifierSegments)

        val importedPath = CompletionReceiverResolver.receiverPathOf(candidate("j.module"))
        assertEquals("j", importedPath.bindingName)
        assertEquals(listOf("module"), importedPath.qualifierSegments)
    }

    fun testABareBuiltinModuleCompletesItsOwnMembers() {
        val result = detectMemberContext("os.<caret>")

        assertNotNull(result)
        assertEquals("os", result?.receiverPath)
        assertEquals(MemberCallKind.MODULE_MEMBER, result?.memberCallKind)
        assertFalse(result?.allowImportedModuleApiFallback == true)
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

    private fun candidate(receiverPath: String) = CompletionMemberAccessCandidate(
        receiverPath = receiverPath,
        memberAccess = io.xmake.lang.xmake.analysis.resolution.MemberAccess.DOT,
    )

    private fun detectMemberContext(code: String): CompletionContext.MemberAccess? {
        configureXMakeLua(code)
        return CompletionMemberAccessAnalyzer.detectContext(
            position = elementAtCaret(),
            editor = myFixture.editor,
            originalFile = myFixture.file as XMakeFile,
            apiContext = CompletionLookupContextResolver.inferLookupView(myFixture.file as XMakeFile, myFixture.caretOffset),
        )
    }
}
