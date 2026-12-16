package io.xmake.lang.xmake.analysis.identifiers

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind.UNRESOLVED_VARIABLE

class EnvironmentBindingTest : XMakeTestCase() {

    fun testGlobalFunctionFollowsOnlyTheIncludesExecutedBeforeEachCall() = code {
        file("first/xmake.lua", "function helper() return 1 end")
        file("second/xmake.lua", "function helper() return 2 end")
        file("skipped/xmake.lua", "function helper() return 3 end\ntarget('ghost')")
        """
        includes("first")
        helper()
        includes("second")
        if false then includes("skipped") end
        helper()
        """
    }.editor {
        val (before, after) = identifiers("helper")
        val first = IdentifierReferenceQuery.resolve(before) as ReferenceTarget.Declaration
        val second = IdentifierReferenceQuery.resolve(after) as ReferenceTarget.Declaration
        assertSame(projectFile("first/xmake.lua"), first.element.containingFile)
        assertSame(projectFile("second/xmake.lua"), second.element.containingFile)
        assertFalse("ghost" in XMakeDeclarations.shortNames(file, "target"))
    }

    fun testHookCapturesLocalsButCannotReadDescriptionGlobals() = code {
        """
        enabled = true
        function configure() end
        local mode = "debug"
        target("app")
            on_load(function()
                print(enabled, type(configure), mode)
            end)
        """
    }.editor {
        for (name in listOf("enabled", "configure")) {
            val use = identifiers(name).last()
            assertNull(name, IdentifierReferenceQuery.resolve(use))
            val diagnostic = requireNotNull(IdentifierSemanticQuery.view(use)).diagnostics.single()
            assertEquals(name, UNRESOLVED_VARIABLE, diagnostic.kind)
        }
        val (declaration, use) = identifiers("mode")
        assertEquals(ReferenceTarget.Declaration(declaration), IdentifierReferenceQuery.resolve(use))
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(use)).diagnostics.isEmpty())
    }

    fun testHookCanPassImportAsAFunctionValue() = code {
        targetHook(body = "print(type(import))")
    }.editor {
        val value = identifiers("import").single()
        val target = IdentifierReferenceQuery.resolve(value) as ReferenceTarget.Api
        assertEquals("import", target.api.name)
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(value)).diagnostics.isEmpty())
    }
}
