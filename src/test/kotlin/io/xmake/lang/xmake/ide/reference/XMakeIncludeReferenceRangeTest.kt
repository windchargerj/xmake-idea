package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiReference
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaString

/**
 * The reference range inside an include string must cover exactly the path
 * content — quote pairs for short strings, opener/closer pairs for long-bracket
 * strings — and must agree with [getCanonicalText].
 */
class XMakeIncludeReferenceRangeTest : XMakeTestCase() {

    fun testQuotedIncludeRangeCoversPathContent() {
        myFixture.addFileToProject("refs/first.lua", "return true")
        configureSource("refs/xmake.lua", "includes(\"first.lua\")")

        val string = requireNotNull(singleString())
        val reference = requireNotNull(referenceOnString(string))

        assertEquals("first.lua", reference.canonicalText)
        assertEquals(
            TextRange(1, string.textLength - 1),
            reference.rangeInElement,
        )
    }

    fun testLongBracketIncludeRangeCoversPathContent() {
        myFixture.addFileToProject("refs/first.lua", "return true")
        configureSource("refs/xmake.lua", "includes([[first.lua]])")

        val string = requireNotNull(singleString())
        val reference = requireNotNull(referenceOnString(string))

        assertEquals("first.lua", reference.canonicalText)
        assertEquals(
            TextRange(2, string.textLength - 2),
            reference.rangeInElement,
        )
    }

    fun testLeveledLongBracketIncludeRangeCoversPathContent() {
        myFixture.addFileToProject("refs/first.lua", "return true")
        configureSource("refs/xmake.lua", "includes([=[first.lua]=])")

        val string = requireNotNull(singleString())
        val reference = requireNotNull(referenceOnString(string))

        assertEquals("first.lua", reference.canonicalText)
        assertEquals(
            TextRange(3, string.textLength - 3),
            reference.rangeInElement,
        )
    }

    fun testLongBracketRangeSkipsLeadingNewlineLikeCanonicalText() {
        myFixture.addFileToProject("refs/first.lua", "return true")
        configureSource(
            "refs/xmake.lua",
            """
            includes([[
            first.lua]])
            """.trimIndent(),
        )

        val string = requireNotNull(singleString())
        val reference = requireNotNull(referenceOnString(string))

        assertEquals("first.lua", reference.canonicalText)
        assertEquals(
            TextRange(3, string.textLength - 2),
            reference.rangeInElement,
        )
    }

    private fun configureSource(path: String, text: String) {
        val source = myFixture.addFileToProject(path, text)
        myFixture.configureFromExistingVirtualFile(source.virtualFile)
    }

    private fun singleString(): LuaString? =
        PsiTreeUtil.findChildrenOfType(myFixture.file, LuaString::class.java).singleOrNull()

    /**
     * The include reference is registered on the inner literal leaf of the
     * string rule node, so resolve it the way caret-based lookup does.
     */
    private fun referenceOnString(string: LuaString): PsiReference? =
        PsiTreeUtil.getDeepestFirst(string).references.singleOrNull()
}
