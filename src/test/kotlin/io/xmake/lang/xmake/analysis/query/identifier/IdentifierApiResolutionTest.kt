package io.xmake.lang.xmake.analysis.query.identifier

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.query.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceDeclarationResolution
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceQuery
import io.xmake.lang.xmake.catalog.api.ApiModel

/**
 * Xmake API resolution coverage for import/API edge cases that are not easier to
 * diagnose from the user-facing reference and inspection tests.
 *
 * User-facing behavior coverage should live in reference, inspection,
 * highlighting, or completion tests instead of growing this suite.
 */
class IdentifierApiResolutionTest : XMakeTestCase() {

    fun testResolvesApiIdentifier() {
        val identifier = identifierAtCaret(
            """
                local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )

        val api = requireApiResolution(identifier)
        assertEquals("join", api.name)
        assertEquals("path.join", api.fullName)
    }

    fun testResolvesAliasedModuleFunction() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function ()
                        local p = path
                        p.jo<caret>in("src", "main.c")
                    end)
                target_end()
            """.trimIndent()
        )

        assertEquals("path.join", requireApiResolution(identifier).fullName)
    }

    fun testLocalShadowedBuiltinModuleDoesNotResolveQualifiedCall() {
        val identifier = identifierAtCaret(
            """
                local path = {}
                path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )

        assertNoApiResolution(identifier)
        val referenceSemantics = IdentifierReferenceQuery.semantics(identifier)
        assertNull(referenceSemantics.declaration)
        assertFalse(referenceSemantics.isReferenceCandidate)
    }

    fun testLocalShadowedImportedModuleDoesNotResolveImportedModuleMember() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    add_imports("core.base.json")
                    on_load(function ()
                        local json = {}
                        json.enco<caret>de({})
                    end)
                target_end()
            """.trimIndent()
        )

        assertNoApiResolution(identifier)
        val referenceSemantics = IdentifierReferenceQuery.semantics(identifier)
        assertNull(referenceSemantics.declaration)
        assertFalse(referenceSemantics.isReferenceCandidate)
    }

    fun testResolvesLocalImportCaptureModuleDeclaration() {
        myFixture.addFileToProject(
            "modules/dynamic.lua",
            """
            function known()
            end

            missing = make_missing()
            """.trimIndent()
        )
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function ()
                        local d = import("modules.dynamic")
                        d.kno<caret>wn()
                    end)
                target_end()
            """.trimIndent()
        )

        assertEquals("modules.dynamic.known", requireApiResolution(identifier).fullName)
    }

    fun testUnknownSurfaceLocalImportCaptureMissingMemberIsConservative() {
        myFixture.addFileToProject(
            "modules/dynamic.lua",
            """
            function known()
            end

            missing = make_missing()
            """.trimIndent()
        )
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function ()
                        local d = import("modules.dynamic")
                        d.no_su<caret>ch()
                    end)
                target_end()
            """.trimIndent()
        )

        assertFalse(
            IdentifierSemanticQuery.view(identifier)?.diagnostics.orEmpty()
                .any { it.kind == XMakeDiagnosticKind.UNRESOLVED_FUNCTION }
        )
    }

    fun testLocalImportCaptureKeepsLocalModuleWhenLaterImportUsesSameName() {
        myFixture.addFileToProject(
            "modules/a.lua",
            """
            function known_a()
            end
            """.trimIndent()
        )
        myFixture.addFileToProject(
            "modules/b.lua",
            """
            function known_b()
            end
            """.trimIndent()
        )
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function ()
                        local d = import("modules.a")
                        import("modules.b", {alias = "d"})
                        d.known<caret>_a()
                    end)
                target_end()
            """.trimIndent()
        )

        assertEquals("modules.a.known_a", requireApiResolution(identifier).fullName)
    }

    fun testResolvesInheritedApi() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function (target)
                        import("core.base.json", {inherit = true})
                        enco<caret>de({})
                    end)
                target_end()
            """.trimIndent()
        )

        assertEquals("core.base.json.encode", requireApiResolution(identifier).fullName)
    }

    fun testResolvesBuiltinApi() {
        val identifier = identifierAtCaret(
            """
                set_<caret>project("demo")
            """.trimIndent()
        )

        assertEquals("set_project", requireApiResolution(identifier).name)
    }

    fun testDetectsUnresolvedApiCall() {
        val identifier = identifierAtCaret(
            """
                no_su<caret>ch_api("demo")
            """.trimIndent()
        )

        assertTrue(
            IdentifierSemanticQuery.view(identifier)?.diagnostics.orEmpty()
                .any { it.kind == XMakeDiagnosticKind.UNRESOLVED_FUNCTION }
        )
    }

    fun testMemberCallDoesNotUseBareNameAvailabilityValidation() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function ()
                        local receiver = {}
                        receiver.set_<caret>project("demo")
                    end)
                target_end()
            """.trimIndent()
        )

        assertFalse(
            IdentifierSemanticQuery.view(identifier)?.diagnostics.orEmpty()
                .any { it.kind == XMakeDiagnosticKind.VALIDATION_ERROR }
        )
    }

    private fun requireApiResolution(identifier: LuaIdentifier): ApiModel {
        val declaration = IdentifierReferenceQuery.declarationResolution(identifier)
        val api = (declaration as? IdentifierReferenceDeclarationResolution.Api)?.api
        return requireNotNull(api) { "Expected `${identifier.text}` to resolve to an API" }
    }

    private fun assertNoApiResolution(identifier: LuaIdentifier) {
        assertFalse(IdentifierReferenceQuery.declarationResolution(identifier) is IdentifierReferenceDeclarationResolution.Api)
    }
}
