package io.xmake.lang.xmake.analysis.identifiers

import com.intellij.psi.PsiFile
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind.MODULE_CALL
import org.junit.Assert.assertNotEquals

class ModuleMemberCallTest : XMakeTestCase() {

    fun testEachHookUsesItsOwnRootForTheSameModuleName() = code {
        file("alpha/tools.lua", luaModule("run"))
        file("beta/tools.lua", luaModule("run", "stop"))
        """
        target("app")
            on_load(function()
                import("tools", {rootdir = "alpha"})
                tools.run()
                tools.stop()
            end)
            after_load(function()
                import("tools", {rootdir = "beta"})
                tools.run()
                tools.stop()
            end)
        """
    }.editor {
        val (alphaRun, betaRun) = identifiers("run")
        val (alphaStop, betaStop) = identifiers("stop")
        val beta = projectFile("beta/tools.lua")
        assertImportedFunction(alphaRun, projectFile("alpha/tools.lua"))
        assertImportedFunction(betaRun, beta)
        assertImportedFunction(betaStop, beta)
        assertNull(IdentifierReferenceQuery.resolve(alphaStop))
        assertNotEquals(MODULE_CALL, requireNotNull(IdentifierSemanticQuery.view(alphaStop)).classification)
    }

    fun testInnerLocalHidesTheCapturedModuleOnlyInsideItsBlock() = code {
        file("api.lua", luaModule("ping"))
        targetHook(body = """
            local client = import("api", {anonymous = true})
            client.ping()
            do
                local client = {}
                client.ping()
            end
            client.ping()
        """)
    }.editor {
        val (before, inside, after) = identifiers("ping")
        val api = projectFile("api.lua")
        assertImportedFunction(before, api)
        assertNull(IdentifierReferenceQuery.resolve(inside))
        assertImportedFunction(after, api)
    }

    fun testColonSyntaxDoesNotResolveOrHighlightABuiltinModuleFunction() = code {
        """
        print(os.projectdir())
        print(os:projectdir())
        """
    }.editor {
        val (dot, colon) = identifiers("projectdir")
        val target = IdentifierReferenceQuery.resolve(dot) as ReferenceTarget.Api
        assertEquals("os.projectdir", target.api.fullName)
        assertEquals(MODULE_CALL, requireNotNull(IdentifierSemanticQuery.view(dot)).classification)
        assertNull(IdentifierReferenceQuery.resolve(colon))
        assertNull(requireNotNull(IdentifierSemanticQuery.view(colon)).classification)
    }

    private fun assertImportedFunction(call: LuaIdentifier, module: PsiFile) {
        val target = IdentifierReferenceQuery.resolve(call) as ReferenceTarget.Api
        val declaration = requireNotNull(target.importedDeclaration)
        assertEquals(call.text, module.virtualFile, declaration.containingFile.virtualFile)
        assertEquals(call.text, target.api.name)
        assertEquals(call.text, MODULE_CALL, requireNotNull(IdentifierSemanticQuery.view(call)).classification)
    }
}
