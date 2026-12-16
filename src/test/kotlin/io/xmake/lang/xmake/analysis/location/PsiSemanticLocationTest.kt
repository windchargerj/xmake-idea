package io.xmake.lang.xmake.analysis.location

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.language.source.FileIdentity
import java.lang.reflect.Proxy

class PsiSemanticLocationTest : XMakeTestCase() {

    fun testProjectsPhysicalPsiToExactHostNeutralLocation() {
        val file = configureXMakeLua("target(\"demo\")")
        val identifier = requireNotNull(PsiTreeUtil.findChildOfType(file, LuaIdentifier::class.java))
        val virtualFilePath = requireNotNull(identifier.containingFile.virtualFile).path

        val location = identifier.toRequiredSemanticLocation()

        assertEquals(FileIdentity(virtualFilePath), location.fileIdentity)
        assertEquals(identifier.textOffset, location.offset)
        assertEquals(identifier.textRange.startOffset, location.rangeStartOffset)
        assertEquals(identifier.textRange.endOffset, location.rangeEndOffset)
        assertEquals(location, identifier.toSemanticLocation())
        assertEquals(FileIdentity(virtualFilePath), identifier.semanticFileIdentity())
    }

    fun testNullableElementHasNoSemanticLocation() {
        val element: PsiElement? = null

        assertNull(element.toSemanticLocation())
    }

    fun testMissingTextRangeGivesNoLocation() {
        val element = proxy<PsiElement> { _, _, _ -> null }
        assertNull(element.toSemanticLocation())
    }

    fun testMissingTextOffsetFallsBackToTheStartOfTheRange() {
        val element = proxy<PsiElement> { _, method, _ ->
            when (method.name) {
                "getTextRange" -> TextRange(12, 17)
                "getTextOffset" -> -1
                else -> null
            }
        }
        val location = element.toRequiredSemanticLocation()
        assertEquals(12, location.offset)
        assertEquals(17, location.rangeEndOffset)
        assertEquals(location, element.toSemanticLocation())
    }

    fun testFileIdentityFallsBackToPsiFileNameWithoutVirtualFile() {
        val file = proxy<PsiFile> { proxy, method, arguments ->
            when (method.name) {
                "getVirtualFile" -> null
                "getName" -> "detached.lua"
                "toString" -> "detached.lua"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === arguments?.firstOrNull()
                else -> null
            }
        }
        val element = proxy<PsiElement> { proxy, method, arguments ->
            when (method.name) {
                "getContainingFile" -> file
                "toString" -> "detached element"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === arguments?.firstOrNull()
                else -> null
            }
        }

        assertEquals(FileIdentity("detached.lua"), element.semanticFileIdentity())
    }

    fun testFileIdentityAnswersUnknownWhenNoPathAndNoName() {
        val file = proxy<PsiFile> { proxy, method, arguments ->
            when (method.name) {
                "getVirtualFile" -> null
                "getName" -> null
                "toString" -> "nameless.lua"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === arguments?.firstOrNull()
                else -> null
            }
        }
        val element = proxy<PsiElement> { proxy, method, arguments ->
            when (method.name) {
                "getContainingFile" -> file
                "toString" -> "nameless element"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === arguments?.firstOrNull()
                else -> null
            }
        }

        assertNull(element.semanticFileIdentityOrNull())
        assertEquals(FileIdentity("<unknown>"), element.semanticFileIdentity())
    }

    private inline fun <reified T> proxy(
        crossinline invocation: (Any, java.lang.reflect.Method, Array<out Any?>?) -> Any?,
    ): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java),
    ) { proxy, method, arguments -> invocation(proxy, method, arguments) } as T
}
