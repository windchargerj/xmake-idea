package io.xmake.lang.xmake.analysis.description.policy

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaString

class PsiDescriptionPolicyNameExtractorTest : XMakeTestCase() {

    fun testExtractsExactStaticNameFromPlainFirstArgumentAndItsLeaf() {
        val string = policyString("set_policy(\"Build.C++.Mode\", true)")

        assertTrue(PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(string))
        assertEquals("Build.C++.Mode", PsiDescriptionPolicyNameExtractor.staticPolicyName(string))
        assertEquals(
            "Build.C++.Mode",
            PsiDescriptionPolicyNameExtractor.staticPolicyName(requireNotNull(string.firstChild)),
        )
    }

    fun testReadsALongBracketNameAsItsContent() {
        assertEquals(
            "strict",
            PsiDescriptionPolicyNameExtractor.staticPolicyName(policyString("set_policy([[strict]], true)")),
        )
        assertEquals(
            "strict",
            PsiDescriptionPolicyNameExtractor.staticPolicyName(policyString("set_policy([==[strict]==], true)")),
        )
    }

    fun testPreservesSingleQuotedWhitespaceAndEscapesWithoutDecoding() {
        assertEquals(
            " policy.name ",
            PsiDescriptionPolicyNameExtractor.staticPolicyName(policyString("set_policy(' policy.name ', true)")),
        )
        assertEquals(
            "line\\\\nname",
            PsiDescriptionPolicyNameExtractor.staticPolicyName(policyString("set_policy(\"line\\\\nname\", true)")),
        )
    }

    fun testRejectsBlankStaticNames() {
        assertNull(PsiDescriptionPolicyNameExtractor.staticPolicyName(policyString("set_policy('', true)")))
        assertNull(PsiDescriptionPolicyNameExtractor.staticPolicyName(policyString("set_policy('   ', true)")))
    }

    fun testRejectsNonFirstMissingDynamicAndOtherCalls() {
        assertFalse(
            PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(
                policyString("set_policy(true, 'second')"),
            ),
        )
        assertFalse(PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(policyString("other('name')")))

        for (code in listOf("set_policy()", "set_policy(name, true)")) {
            val callee = identifierAtCaret(code.replace("set_policy", "set_<caret>policy"))
            assertTrue(PsiTreeUtil.findChildrenOfType(myFixture.file, LuaString::class.java).isEmpty())
            assertNull(PsiDescriptionPolicyNameExtractor.staticPolicyName(callee))
        }
    }

    fun testStringInsideADynamicArgumentIsNotAStaticPolicyName() {
        for (code in listOf("set_policy(prefix .. 'part', true)", "set_policy({'part'}, true)")) {
            val part = policyString(code)
            assertFalse(code, PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(part))
            assertNull(code, PsiDescriptionPolicyNameExtractor.staticPolicyName(part))
        }
    }

    fun testRejectsLexicallyShadowedCalls() {
        assertFalse(
            PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(
                policyString("local function set_policy(name) end\nset_policy('shadowed')"),
            ),
        )
        assertFalse(
            PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(
                policyString("local set_policy = function(name) end\nset_policy('shadowed')"),
            ),
        )
    }

    fun testRejectsDotAndColonMemberCalls() {
        assertFalse(
            PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(policyString("helper.set_policy('member')")),
        )
        assertFalse(
            PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(policyString("helper:set_policy('member')")),
        )
    }

    fun testRejectsACallWithARecoveryErrorBeforeIt() {
        assertFalse(
            PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(
                policyString("x = = 1\nset_policy('recovered')"),
            ),
        )
    }

    fun testRejectsACallWithTwoArgumentLists() {
        assertFalse(
            PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(
                policyString("set_policy('first')('second')"),
            ),
        )
    }

    fun testRejectsACallFollowedByAParenthesis() {
        assertFalse(
            PsiDescriptionPolicyNameExtractor.isFirstPolicyNameArgument(
                policyString("set_policy('first') ("),
            ),
        )
    }

    private fun policyString(code: String): LuaString {
        val file = configureXMakeLua(code)
        return requireNotNull(PsiTreeUtil.findChildOfType(file, LuaString::class.java))
    }
}
