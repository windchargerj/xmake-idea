package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiNameIdentifierOwner
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.test.dsl.ReferenceView

/**
 * Plugin-local imported binding resolution coverage.
 *
 * These assertions protect how the IDE models import-created binding carriers,
 * including inherited APIs. They are intentionally
 * separated from [XMakePsiReferenceResolveTest] because xmake's public
 * documentation does not prescribe a particular PSI resolve target shape.
 */
class XMakeImportedBindingReferenceTest : XMakeTestCase() {

    fun testImportedExtensionModuleNameResolvesToImportBinding() = code {
        """
            target("test")
                on_load(function (target)
                    import("core.base.json")
                    js<caret>on.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesImportedModule(
            expectedName = "json",
            expectedModule = "core.base.json",
            expectedOriginCall = "import"
        )
    }

    fun testInheritedImportBindsTheModuleAsSuper() = code {
        """
            target("test")
                on_load(function (target)
                    import("core.base.json", {inherit = true})
                    _su<caret>per.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesImportedModule(
            expectedName = "_super",
            expectedModule = "core.base.json",
            expectedOriginCall = "import"
        )
    }

    fun testInheritShorthandBindsTheModuleAsSuper() = code {
        """
            target("test")
                on_load(function (target)
                    inherit("core.base.json")
                    _su<caret>per.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesImportedModule(
            expectedName = "_super",
            expectedModule = "core.base.json",
            expectedOriginCall = "inherit"
        )
    }

    fun testInheritedImportShortNameDoesNotExposeModuleBindingReference() = code {
        """
            target("test")
                on_load(function (target)
                    import("core.base.json", {inherit = true})
                    js<caret>on.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesNothing()
    }

    fun testInheritShorthandShortNameDoesNotExposeModuleBindingReference() = code {
        """
            target("test")
                on_load(function (target)
                    inherit("core.base.json")
                    js<caret>on.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesNothing()
    }

    fun testAddImportsModuleNameResolvesToAddImportsBinding() = code {
        """
            target("test")
                add_imports("core.base.json")
                on_load(function (target)
                    js<caret>on.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesImportedModule(
            expectedName = "json",
            expectedModule = "core.base.json",
            expectedOriginCall = "add_imports"
        )
    }

    fun testRootAddImportsModuleNameResolvesInTargetHook() = code {
        """
            add_imports("core.base.json")

            target("test")
                on_load(function (target)
                    js<caret>on.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesImportedModule(
            expectedName = "json",
            expectedModule = "core.base.json",
            expectedOriginCall = "add_imports"
        )
    }

    /** xmake has no `import` in the description scope: there the call is an unknown interface
     *  (`core/base/interpreter.lua` registers `includes`, never `import`), so nothing it names
     *  can reach a script. */
    fun testDescriptionScopeImportBindsNothingForATargetHook() = code {
        """
            import("core.base.json")

            target("test")
                on_load(function (target)
                    js<caret>on.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesNothing()
    }

    fun testTargetScopeImportBindsNothingForItsHook() = code {
        """
            target("test")
                import("core.base.json")
                on_load(function (target)
                    js<caret>on.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesNothing()
    }

    /** xmake imports the modules of `add_imports` where the script running at the time looks,
     *  which for `config`, `build` and `run` is a directory of xmake's own, never the one of
     *  the description file (`core/project/target.lua`, `_instance:script`). */
    fun testAddImportsDoesNotReachAModuleOfTheDescriptionDirectory() = code {
        file(
            "rootmod.lua",
            """
            function where()
            end
            """
        )

        """
            target("test")
                add_imports("rootmod")
                on_load(function (target)
                    root<caret>mod.where()
                end)
            target_end()
        """
    }.reference {
        resolvesNothing()
    }

    fun testImportAfterUseDoesNotExposeModuleBindingReference() = code {
        """
            target("test")
                on_load(function (target)
                    js<caret>on.encode({})
                    import("core.base.json")
                end)
            target_end()
        """
    }.reference {
        resolvesNothing()
    }

    fun testLocalDeclarationShadowsImportedModuleBindingReference() = code {
        """
            target("test")
                on_load(function (target)
                    import("core.base.json")
                    local json = {}
                    js<caret>on.encode({})
                end)
            target_end()
        """
    }.reference {
        resolvesLocalIdentifier("json")
    }

    fun testRootDirImportedLocalModuleNameResolvesToImportBinding() =
        code {
            file(
                "modules/hello3.lua",
                """
                function greet()
                end
                """
            )

            """
                target("test")
                    on_load(function (target)
                        import("hello3", {rootdir = "modules"})
                        hel<caret>lo3.greet()
                    end)
                target_end()
            """
        }.reference {
            resolvesImportedModule(
                expectedName = "hello3",
                expectedModule = "hello3",
                expectedOriginCall = "import"
            )
        }

    private fun ReferenceView.resolvesImportedModule(
        expectedName: String,
        expectedModule: String,
        expectedOriginCall: String,
    ) {
        val resolved = resolves()
        assertEquals(expectedName, referenceIdentifier().text)
        assertTrue(
            "Expected imported module binding to originate from '$expectedOriginCall'",
            resolved.text.contains(expectedOriginCall)
        )
        assertTrue(
            "Expected imported module binding to mention module '$expectedModule'",
            resolved.text.contains(expectedModule)
        )
    }

    private fun ReferenceView.resolvesLocalIdentifier(expectedName: String) {
        val resolved = resolves()
        val referenceIdentifier = referenceIdentifier()
        assertEquals(expectedName, referenceIdentifier.text)
        assertTrue(resolved is PsiNameIdentifierOwner)
        assertEquals(expectedName, (resolved as PsiNameIdentifierOwner).name)
        assertEquals(expectedName, resolved.nameIdentifier?.text)
        assertTrue(
            "Expected local declaration to appear before reference '$expectedName'",
            resolved.textOffset < referenceIdentifier.textOffset
        )
    }

    private fun ReferenceView.referenceIdentifier(): LuaIdentifier {
        val element = caretElement()
        return element as? LuaIdentifier
            ?: error("Expected reference '${element.text}' to be owned by LuaIdentifier")
    }
}
