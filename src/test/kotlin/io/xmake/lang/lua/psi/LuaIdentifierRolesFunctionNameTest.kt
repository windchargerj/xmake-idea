package io.xmake.lang.lua.psi

import io.xmake.lang.XMakeTestCase

/**
 * Qualified function declaration path components (`function net.ping()`, the
 * non-final `net`) are table-extension targets and must not surface as
 * unresolved variables. Regression for the synthetic declaration file's
 * mass unresolved highlights (I-15).
 */
class LuaIdentifierRolesFunctionNameTest : XMakeTestCase() {

    fun testNonFinalDeclarationPathComponentsAreNotUnresolvedCandidates() {
        val file = configureXMakeLua("function net.ping() end")
        val identifiers = PsiTreeUtil_identifiers(file)

        val net = requireNotNull(identifiers.firstOrNull { it.text == "net" })
        val ping = requireNotNull(identifiers.firstOrNull { it.text == "ping" })

        assertTrue("non-final component 'net'", LuaIdentifierRoles.isFunctionDeclarationPathComponent(net))
        assertTrue("final component 'ping'", LuaIdentifierRoles.isFunctionDeclarationPathComponent(ping))
        assertTrue("final component is the declaration name", LuaIdentifierRoles.isFunctionDeclarationName(ping))
        assertFalse("non-final component is not the declaration name", LuaIdentifierRoles.isFunctionDeclarationName(net))

        assertFalse("net must not be an unresolved candidate", LuaIdentifierRoles.isUnresolvedVariableCandidate(net))
        assertFalse("ping must not be an unresolved candidate", LuaIdentifierRoles.isUnresolvedVariableCandidate(ping))
    }

    fun testDeepDeclarationPathComponentsAreAllExempt() {
        val file = configureXMakeLua("function a.b.c() end")
        val identifiers = PsiTreeUtil_identifiers(file)

        listOf("a", "b", "c").forEach { name ->
            val identifier = requireNotNull(identifiers.firstOrNull { it.text == name }) { name }
            assertFalse(
                "component '$name' must not be an unresolved candidate",
                LuaIdentifierRoles.isUnresolvedVariableCandidate(identifier),
            )
        }
    }

    fun testMethodDeclarationReceiverIsExempt() {
        val file = configureXMakeLua("function option:add() end")
        val identifiers = PsiTreeUtil_identifiers(file)

        val option = requireNotNull(identifiers.firstOrNull { it.text == "option" })
        assertFalse(
            "method receiver 'option' must not be an unresolved candidate",
            LuaIdentifierRoles.isUnresolvedVariableCandidate(option),
        )
    }

    fun testPlainFreeIdentifierRemainsUnresolvedCandidate() {
        val file = configureXMakeLua("free_identifier_here")
        val identifier = requireNotNull(PsiTreeUtil_identifiers(file).singleOrNull())

        assertTrue(LuaIdentifierRoles.isUnresolvedVariableCandidate(identifier))
    }

    private fun PsiTreeUtil_identifiers(file: io.xmake.lang.xmake.language.XMakeFile): List<LuaIdentifier> =
        com.intellij.psi.util.PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .sortedBy { it.textOffset }
}
