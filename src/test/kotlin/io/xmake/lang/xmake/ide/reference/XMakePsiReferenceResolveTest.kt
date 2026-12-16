package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.application.ApplicationManager
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.query.reference.ReferenceTarget
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceQuery
import io.xmake.lang.xmake.ide.navigation.XMakeApiDeclarationService
import java.util.concurrent.TimeUnit

/**
 * Reference resolution tests focus on semantic ownership and resolve targets.
 *
 * They should avoid locking in PSI layout details such as exact offsets or child ordering,
 * because those details are more brittle than the user-facing resolve contract.
 *
 * Plugin-local imported binding carrier tests live in
 * [XMakeImportedBindingReferenceTest].
 */
class XMakePsiReferenceResolveTest : XMakeTestCase() {

    fun testDeclarationResolutionRequiresCallerReadAccess() {
        val identifier = identifierAtCaret("local value = 1\nlocal copy = val<caret>ue")
        assertNotNull(IdentifierReferenceQuery.resolve(identifier))
        assertRequiresReadAccess { IdentifierReferenceQuery.resolve(identifier) }
    }

    fun testReferenceCandidateCheckRequiresCallerReadAccess() {
        val identifier = identifierAtCaret("local value = 1\nlocal copy = val<caret>ue")
        assertFalse(IdentifierReferenceQuery.isReferenceCandidate(identifier))
        assertRequiresReadAccess { IdentifierReferenceQuery.isReferenceCandidate(identifier) }
    }

    fun testDeclarationLookupFromTargetRequiresCallerReadAccess() {
        val identifier = identifierAtCaret("local value = 1\nlocal copy = val<caret>ue")
        val target = IdentifierReferenceQuery.resolve(identifier)
        assertNotNull(ReferenceDeclarationResolver.resolve(identifier, target))
        assertRequiresReadAccess { ReferenceDeclarationResolver.resolve(identifier, target) }
    }

    private fun assertRequiresReadAccess(action: () -> Unit) {
        val failure = AppExecutorUtil.getAppExecutorService().submit<Throwable> {
            check(!ApplicationManager.getApplication().isReadAccessAllowed)
            runCatching(action).exceptionOrNull() ?: error("Expected a read-access failure")
        }.get(30, TimeUnit.SECONDS)
        assertTrue("Expected a read-access assertion, got $failure", failure is AssertionError)
        assertTrue(
            failure.toString(),
            generateSequence(failure) { it.cause }.any { "Read access" in it.message.orEmpty() },
        )
    }

    fun testDeclarationLookupRejectsIdentifierInvalidatedByReparse() {
        val identifier = identifierAtCaret("local value = 1\nlocal copy = val<caret>ue")
        val target = requireNotNull(IdentifierReferenceQuery.resolve(identifier))

        myFixture.configureByText("xmake.lua", "local replacement = 2")

        assertFalse(identifier.isValid)
        assertNull(ReferenceDeclarationResolver.resolve(identifier, target))
    }

    fun testLocalVariableReferenceResolvesToDeclaration() = code {
        """
            local value = 1
            local copy = val<caret>ue
        """
    }.reference {
        resolvesTo("value")
    }

    fun testIsReferenceToUsesPlatformEquivalenceForLocalTarget() = code {
        """
            local value = 1
            local unrelated = 2
            local copy = val<caret>ue
        """
    }.reference {
        val resolved = resolvesTo("value")
        pointsTo(resolved)
        doesNotPointTo("unrelated")
    }

    fun testParameterReferenceResolvesToParameterDeclaration() = code {
        """
            local function greet(name)
                local copy = na<caret>me
            end
        """
    }.reference {
        resolvesTo("name")
    }

    fun testGenericForVariableReferenceResolvesToHeaderDeclaration() = code {
        """
            for _, name in ipairs({"pthread", "dl"}) do
                local copy = na<caret>me
            end
        """
    }.reference {
        resolvesTo("name")
    }

    fun testImplicitGlobalAssignmentReferenceResolvesToAssignmentTarget() = code {
        """
            value = 1
            local copy = va<caret>lue
        """
    }.reference {
        resolvesTo("value")
    }

    fun testBareFunctionWritingALocalNavigatesToThatLocal() = code {
        """
        local helper
        function hel<caret>per() end
        """
    }.reference {
        val target = resolvesTo("helper").navigationElement
        assertEquals(target.containingFile.text.indexOf("helper"), target.textOffset)
    }

    fun testLaterIncludeNavigatesToTheIncludedFunction() = code {
        file("project/inc/xmake.lua", "function helper() end")
        script(
            "project/xmake.lua",
            """
            helper = 42
            includes("inc")
            hel<caret>per()
            """,
        )
    }.reference {
        val target = resolvesTo("helper")
        pointsTo(target)
        val navigation = target.navigationElement
        assertTrue(navigation.containingFile.virtualFile.path.endsWith("/project/inc/xmake.lua"))
        assertEquals("function ".length, navigation.textOffset)
    }

    fun testLaterAssignmentNavigatesBackToTheCaller() = code {
        file("project/inc/xmake.lua", "function helper() end")
        script(
            "project/xmake.lua",
            """
            includes("inc")
            helper = 42
            local result = hel<caret>per
            """,
        )
    }.reference {
        val target = resolvesTo("helper")
        pointsTo(target)
        val navigation = target.navigationElement
        assertSame(caretElement().containingFile, navigation.containingFile)
        assertEquals(navigation.containingFile.text.indexOf("helper ="), navigation.textOffset)
    }

    fun testGotoLabelReferenceResolvesToDeclaration() = code {
        """
            goto do<caret>ne
            ::done::
        """
    }.reference {
        resolvesTo("done")
    }

    fun testMissingGotoLabelDoesNotResolveToLocalVariable() = code {
        """
            local done = 1
            goto do<caret>ne
        """
    }.reference {
        resolvesNothing()
    }

    fun testQualifiedFunctionDeclarationDoesNotResolvePlainCall() = code {
        """
            local mod = {}
            function mod.foo()
            end
            fo<caret>o()
        """
    }.reference {
        resolvesNothing()
    }

    fun testLocalFunctionCallResolvesToDeclaration() = code {
        """
            local function greet(name)
                return name
            end
            gre<caret>et("codex")
        """
    }.reference {
        resolvesTo("greet")
    }

    fun testReferenceResolveUsesReferenceProjectionForImportedModuleMember() =
        code {
            file(
                "modules/reference_projection.lua",
                """
                function greet()
                end
                """
            )

            """
                target("test")
                    on_load(function (target)
                        import("reference_projection", {rootdir = "modules"})
                        reference_projection.gr<caret>eet()
                    end)
                target_end()
            """
        }.reference {
            val identifier = caretElement() as LuaIdentifier
            val referenceResolution = IdentifierReferenceQuery.resolve(identifier)
                as? ReferenceTarget.Api

            assertNotNull(referenceResolution)
            val projectedDeclaration = requireNotNull(referenceResolution?.importedDeclaration)
            assertTrue(projectedDeclaration.text.contains("greet"))
            assertEquals("reference_projection.lua", projectedDeclaration.containingFile?.name)

            val resolved = resolves()
            assertTrue(resolved.text.contains("greet"))
            assertEquals("reference_projection.lua", resolved.containingFile?.name)
        }

    fun testLocalFunctionShadowsBuiltinApi() = code {
        """
            local function add_files(pattern)
                return pattern
            end
            add_f<caret>iles("src/*.c")
        """
    }.reference {
        resolvesTo("add_files")
    }

    fun testBuiltinModuleFunctionReferenceResolvesToSyntheticApiDeclaration() = code {
        """
            local joined = path.jo<caret>in("src", "main.c")
        """
    }.reference {
        val resolved = resolvesTo("join")
        assertEquals(XMakeApiDeclarationService.SYNTHETIC_FILE_NAME, resolved.containingFile?.name)
        assertTrue(resolved.containingFile?.text?.contains("function path.join() end") == true)
    }

    fun testIsReferenceToUsesPlatformEquivalenceForSyntheticApiTarget() = code {
        """
            local other = 1
            local joined = path.jo<caret>in("src", "main.c")
        """
    }.reference {
        val resolved = resolvesTo("join")
        pointsTo(resolved)
        doesNotPointTo("other")
    }

    fun testVerifiedHookReceiverInstanceMethodResolvesToSyntheticApiDeclaration() = code {
        """
            target("test")
                on_load(function (target)
                    target:a<caret>dd("defines", "DEBUG")
                end)
            target_end()
        """
    }.reference {
        val resolved = resolvesTo("add")
        assertEquals(XMakeApiDeclarationService.SYNTHETIC_FILE_NAME, resolved.containingFile?.name)
        assertTrue(resolved.containingFile?.text?.contains("function target:add() end") == true)
    }

    fun testRootDirImportedLocalModuleMemberResolvesToLocalDeclaration() =
        code {
            file(
                "modules/hello_decl.lua",
                """
                function greet()
                end
                """
            )

            """
                target("test")
                    on_load(function (target)
                        import("hello_decl", {rootdir = "modules"})
                        hello_decl.gr<caret>eet()
                    end)
                target_end()
            """
        }.reference {
            val resolved = resolves()
            assertTrue(resolved.text.contains("greet"))
            assertNotNull(resolved.containingFile?.virtualFile)
            assertEquals("hello_decl.lua", resolved.containingFile?.name)
        }

    fun testImportedExtensionModuleMemberDoesNotResolveAcrossSiblingHooks() = code {
        """
            target("one")
                on_load(function (target)
                    import("core.base.json")
                end)
            target_end()
            target("two")
                on_load(function (target)
                    json.en<caret>code({})
                end)
            target_end()
        """
    }.reference {
        resolvesNothing()
    }

    fun testImportedExtensionModuleMemberDoesNotResolveBeforeImportStatement() = code {
        """
            target("test")
                on_load(function (target)
                    json.en<caret>code({})
                    import("core.base.json")
                end)
            target_end()
        """
    }.reference {
        resolvesNothing()
    }

    fun testImportedCoreQualifiedModuleFunctionResolvesToSyntheticApiDeclaration() = code {
        """
            target("test")
                on_load(function (target)
                    import("core")
                    core.base.json.en<caret>code({})
                end)
            target_end()
        """
    }.reference {
        val resolved = resolvesTo("encode")
        assertEquals(XMakeApiDeclarationService.SYNTHETIC_FILE_NAME, resolved.containingFile?.name)
        assertTrue(resolved.containingFile?.text?.contains("function core.base.json.encode() end") == true)
    }

    fun testQualifiedModuleFunctionRejectsNonMatchingQualifiedShapes() {
        fun assertDoesNotResolve(call: String) {
            code {
                """
                target("test")
                    on_load(function (target)
                        import("core")
                        $call
                    end)
                target_end()
                """
            }.reference {
                resolvesNothing()
            }
        }

        assertDoesNotResolve("core.base.json.encode.ex<caret>tra({})")
        assertDoesNotResolve("core.missing.module.en<caret>code({})")
    }
}
