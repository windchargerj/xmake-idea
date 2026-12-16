package io.xmake.lang.lua.psi

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase

class LuaIdentifierRolesTest : XMakeTestCase() {

    fun testRecognizesLocalFunctionDeclarationName() {
        val identifier = configureAndFindIdentifier(
            """
            local function gre<caret>et(name)
                return name
            end
            """.trimIndent()
        )

        assertTrue(LuaIdentifierRoles.isFunctionDeclarationName(identifier))
        assertTrue(LuaIdentifierRoles.isBindableFunctionDeclarationName(identifier))
    }

    fun testRecognizesLocalVariableBeforeAssignmentBoundary() {
        val identifier = configureAndFindIdentifier(
            """
            local al<caret>ias, other = path, os
            """.trimIndent()
        )

        assertTrue(LuaIdentifierRoles.isLocalVariable(identifier))
    }

    fun testDoesNotTreatLocalAttributesAsLocalVariables() {
        configureXMakeLua(
            """
            local x <const>, y <close> = path, io
            print(x, y, const, close)
            """.trimIndent()
        )

        val identifiers = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .groupBy { it.text }

        val x = identifiers.getValue("x").first()
        val y = identifiers.getValue("y").first()
        val const = identifiers.getValue("const").first()
        val close = identifiers.getValue("close").first()

        assertTrue(LuaIdentifierRoles.isLocalVariable(x))
        assertTrue(LuaIdentifierRoles.isLocalVariable(y))
        assertFalse(LuaIdentifierRoles.isLocalVariable(const))
        assertFalse(LuaIdentifierRoles.isLocalVariable(close))
        assertFalse(LuaIdentifierRoles.isBindingName(const))
        assertFalse(LuaIdentifierRoles.isBindingName(close))
        assertFalse(LuaIdentifierRoles.isUnresolvedVariableCandidate(const))
        assertFalse(LuaIdentifierRoles.isUnresolvedVariableCandidate(close))
    }

    fun testRecognizesAssignmentTarget() {
        val identifier = configureAndFindIdentifier(
            """
            ali<caret>as = path
            """.trimIndent()
        )

        assertTrue(LuaIdentifierRoles.isAssignmentTarget(identifier))
    }

    fun testAssignmentTargetIsTheBareVariableOnly() {
        configureXMakeLua(
            """
            local t = {}
            t.x, y = 1, 2
            """.trimIndent()
        )
        val identifiers = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java).groupBy { it.text }
        val fieldX = identifiers.getValue("x").first()
        val bareY = identifiers.getValue("y").first()

        assertFalse(LuaIdentifierRoles.isAssignmentTarget(fieldX))
        assertTrue(LuaIdentifierRoles.isAssignmentTarget(bareY))
        assertTrue(LuaIdentifierRoles.isMemberName(fieldX))
    }

    fun testMemberNameAndTableKeyDoNotResolveLexicalDeclarations() {
        configureXMakeLua(
            """
            local x = 1
            local t = { x = 2 }
            t.x = 3
            """.trimIndent()
        )
        val identifiers = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .filter { it.text == "x" }
            .toList()
        assertEquals(3, identifiers.size)

        assertNull(io.xmake.lang.lua.analysis.LuaNameVisibility.resolveBinding(identifiers[1]))
        assertNull(io.xmake.lang.lua.analysis.LuaNameVisibility.resolveBinding(identifiers[2]))
    }

    fun testTableKeyIsTheDirectFieldNameOnly() {
        configureXMakeLua(
            """
            local t = { key = function() x = 1 end, list = { inner = 2 } }
            """.trimIndent()
        )
        val identifiers = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java).groupBy { it.text }
        val key = identifiers.getValue("key").first()
        val list = identifiers.getValue("list").first()
        val inner = identifiers.getValue("inner").first()
        val nested = identifiers.getValue("x").first()

        assertTrue(LuaIdentifierRoles.isTableKey(key))
        assertTrue(LuaIdentifierRoles.isTableKey(list))
        assertTrue(LuaIdentifierRoles.isTableKey(inner))
        assertFalse(LuaIdentifierRoles.isTableKey(nested))
    }

    fun testRecognizesGotoLabelReference() {
        val identifier = configureAndFindIdentifier(
            """
            goto fi<caret>nish
            ::finish::
            """.trimIndent()
        )

        assertTrue(LuaIdentifierRoles.isGotoLabelReference(identifier))
    }

    fun testRecognizesTableFieldAccess() {
        val identifier = configureAndFindIdentifier(
            """
            print(core.ba<caret>se)
            """.trimIndent()
        )

        assertTrue(LuaIdentifierRoles.isTableFieldAccess(identifier))
    }

    fun testRecognizesUnresolvedVariableCandidate() {
        val identifier = configureAndFindIdentifier(
            """
            print(unres<caret>olved)
            """.trimIndent()
        )

        assertTrue(LuaIdentifierRoles.isUnresolvedVariableCandidate(identifier))
    }

    fun testRecognizesDeclaration() {
        val localVariable = configureAndFindIdentifier(
            """
            local ali<caret>as = path
            """.trimIndent()
        )
        assertTrue(LuaIdentifierRoles.isBindingName(localVariable))
        assertTrue(LuaIdentifierRoles.isLexicalBinding(localVariable))

        val parameter = configureAndFindIdentifier(
            """
            function run(pa<caret>ram)
            end
            """.trimIndent()
        )
        assertTrue(LuaIdentifierRoles.isBindingName(parameter))
        assertTrue(LuaIdentifierRoles.isLexicalBinding(parameter))

        val functionName = configureAndFindIdentifier(
            """
            function bu<caret>ild()
            end
            """.trimIndent()
        )
        assertTrue(LuaIdentifierRoles.isBindingName(functionName))
        assertFalse(LuaIdentifierRoles.isLexicalBinding(functionName))
    }

    fun testRecognizesTableKeyWithoutTreatingValueAsKey() {
        val key = configureAndFindIdentifier(
            """
            import("core.base.json", { ali<caret>as = "j" })
            """.trimIndent()
        )
        assertTrue(LuaIdentifierRoles.isTableKey(key))

        val value = configureAndFindIdentifier(
            """
            import("core.base.json", { alias = <caret>path })
            """.trimIndent()
        )
        assertFalse(LuaIdentifierRoles.isTableKey(value))
    }

    fun testRecognizesForLoopVariable() {
        val identifier = configureAndFindIdentifier(
            """
            for i<caret>, value in ipairs(items) do
                print(value)
            end
            """.trimIndent()
        )

        assertTrue(LuaIdentifierRoles.isForLoopVariable(identifier))
        assertTrue(LuaIdentifierRoles.isLocalVariable(identifier))
    }

    fun testParameterDeclarationScopeStopsAtFunctionBodyBoundary() {
        configureXMakeLua(
            """
            target("one")
                after_build(function (ta<caret>rget)
                    print(target:name())
                end)
            target("two")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val parameter = configureAndFindIdentifierAtCaret(myFixture.caretOffset)
        val scope = requireNotNull(LuaIdentifierRoles.declarationScope(parameter))
        val topLevelTargets = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .filter { it.text == "target" && LuaIdentifierRoles.isFunctionCall(it) }
            .sortedBy { it.textOffset }

        assertTrue(scope.textRange.contains(parameter.textOffset))
        assertFalse(scope.textRange.contains(topLevelTargets.last().textOffset))
    }

    private fun configureAndFindIdentifier(code: String): LuaIdentifier {
        configureXMakeLua(code)
        return configureAndFindIdentifierAtCaret(myFixture.caretOffset)
    }

    private fun configureAndFindIdentifierAtCaret(caretOffset: Int): LuaIdentifier {
        val directLeaf = myFixture.file.findElementAt(caretOffset)
        val directIdentifier = directLeaf?.let {
            PsiTreeUtil.getParentOfType(it, LuaIdentifier::class.java, false) ?: it as? LuaIdentifier
        }
        if (directIdentifier != null) {
            return directIdentifier
        }

        val previousLeaf = myFixture.file.findElementAt((caretOffset - 1).coerceAtLeast(0))
        return requireNotNull(
            previousLeaf?.let {
                PsiTreeUtil.getParentOfType(it, LuaIdentifier::class.java, false) ?: it as? LuaIdentifier
            }
        )
    }
}
