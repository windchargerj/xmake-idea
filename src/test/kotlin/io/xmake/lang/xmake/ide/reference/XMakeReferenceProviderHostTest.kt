package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.util.TextRange
import com.intellij.psi.ContributedReferenceHost
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.PsiNamedElement
import com.intellij.psi.PsiReference
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightVirtualFile
import com.intellij.util.ProcessingContext
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.test.dsl.IdeCodeBuilder
import io.xmake.project.language.XMakeApis

class XMakeReferenceProviderHostTest : XMakeTestCase() {

    private val provider = XMakeReferenceProvider()

    fun testPlatformFindReferenceAtCanResolveLocalVariable() {
        code {
            """
            local value = 1
            local copy = val<caret>ue
            """
        }.editor {
            val caretOffset = myFixture.caretOffset
            val reference = myFixture.file.findReferenceAt(caretOffset)
                ?: myFixture.file.findReferenceAt((caretOffset - 1).coerceAtLeast(0))

            requireNotNull(reference) { "Reference not found at platform caret" }
                .assertResolvesToIdentifier("value")
        }
    }

    fun testPlatformFindReferenceAtSkipsDeclarationAndTableKeyIdentifiers() {
        fun assertPlatformSkips(source: String) {
            code { source.trimIndent() }.editor {
                assertNull(referenceAtCaret())
            }
        }

        assertPlatformSkips(
            """
            local val<caret>ue = 1
            """
        )
        assertPlatformSkips(
            """
            local function gre<caret>et(name)
                return name
            end
            """
        )
        assertPlatformSkips(
            """
            import("core.base.json", { ali<caret>as = "j" })
            """
        )
    }

    fun testProviderSkipsLocalAttributeNames() {
        code {
            """
            local value <co<caret>nst> = 1
            """
        }.editor {
            val identifier = findIdentifierAtCaret(myFixture.caretOffset)

            assertTrue(provider.getReferencesByElement(identifier, ProcessingContext()).isEmpty())
        }
    }

    fun testIdentifierLeafIsReferenceHostWithoutNamedElementRole() {
        code {
            """
            local val<caret>ue = 1
            """
        }.editor {
            val identifier = findIdentifierAtCaret(myFixture.caretOffset)

            assertTrue(ContributedReferenceHost::class.java.isInstance(identifier))
            assertFalse(PsiNamedElement::class.java.isInstance(identifier))
        }
    }

    fun testMemberIdentifierOwnsModuleReference() {
        assertReferenceAtCaretOwnsIdentifier(
            """
            local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent(),
            expectedName = "join"
        )
    }

    fun testMemberIdentifierOwnsInstanceMethodReference() {
        assertReferenceAtCaretOwnsIdentifier(
            { targetHook("test", body = """target:a<caret>dd("defines", "DEBUG")""") },
            expectedName = "add"
        )
    }

    fun testImportedExtensionModuleMemberOwnsReference() {
        assertReferenceAtCaretOwnsIdentifier(
            {
                targetHook(
                    "test",
                    body = """
                    import("core.base.json")
                    json.en<caret>code({})
                    """,
                )
            },
            expectedName = "encode"
        )
    }

    fun testAnonymousImportReturnAliasMemberOwnsReference() {
        assertReferenceAtCaretOwnsIdentifier(
            {
                targetHook(
                    "test",
                    body = """
                    local json_api = import("core.base.json", {anonymous = true})
                    json_api.en<caret>code({})
                    """,
                )
            },
            expectedName = "encode"
        )
    }

    fun testInheritedExtensionModuleFunctionsOwnReferences() {
        listOf(
            """
            import("core.base.json", {inherit = true})
            en<caret>code({})
            """,
            """
            inherit("core.base.json")
            en<caret>code({})
            """,
        ).forEach { body ->
            assertReferenceAtCaretOwnsIdentifier(
                { targetHook("test", body = body) },
                expectedName = "encode"
            )
        }
    }

    fun testAddImportsExtensionModuleMemberOwnsReference() {
        assertReferenceAtCaretOwnsIdentifier(
            {
                targetBlock(
                    "test",
                    body = """
                    add_imports("core.base.json")
                    on_load(function (target)
                        json.en<caret>code({})
                    end)
                    """,
                )
            },
            expectedName = "encode"
        )
    }

    fun testRootDirImportedLocalModuleMemberOwnsReference() {
        val moduleFile = myFixture.addFileToProject(
            "modules/hello3.lua",
            """
            function greet()
            end
            """.trimIndent()
        )

        val reference = assertReferenceAtCaretOwnsIdentifier(
            {
                targetHook(
                    "test",
                    body = """
                    import("hello3", {rootdir = "modules"})
                    hello3.gr<caret>eet()
                    """,
                )
            },
            expectedName = "greet"
        )

        val resolved = reference.assertResolvesToPhysicalDeclaration("greet")
        val resolvedFile = resolved.containingFile?.virtualFile
        assertNotNull(resolvedFile)
        assertEquals(moduleFile.virtualFile.url, resolvedFile?.url)
        assertFalse(resolvedFile is LightVirtualFile)
    }

    fun testIsReferenceToRejectsStaleSyntheticApiTargetAfterReloadEvenWhenFullNameRemains() {
        publishXMakeApis(XMakeApis(
            descriptionBuiltinModuleApis = listOf("path.join")
        ))
        val reference = configureAndFindProviderReference(
            """
            local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent(),
            expectedName = "join"
        )
        val oldTarget = reference.assertResolvesToIdentifier("join")

        publishXMakeApis(XMakeApis(
            descriptionBuiltinModuleApis = listOf("path.join", "path.normalize")
        ))

        val newTarget = reference.assertResolvesToIdentifier("join")

        assertFalse(reference.isReferenceTo(oldTarget))
        assertTrue(reference.isReferenceTo(newTarget))
    }

    private fun referenceAtCaret(): PsiReference? {
        val caretOffset = myFixture.caretOffset
        return myFixture.file.findReferenceAt(caretOffset)
            ?: myFixture.file.findReferenceAt((caretOffset - 1).coerceAtLeast(0))
    }

    private fun findIdentifierAtCaret(caretOffset: Int): LuaIdentifier {
        val leaf = myFixture.file.findElementAt(caretOffset)
            ?: myFixture.file.findElementAt((caretOffset - 1).coerceAtLeast(0))
            ?: error("No PSI element at caret")
        return requireNotNull(
            PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false) ?: leaf as? LuaIdentifier
        )
    }

    private fun assertReferenceAtCaretOwnsIdentifier(code: String, expectedName: String): PsiReference {
        var result: PsiReference? = null
        this.code { code }.editor {
            val caretOffset = myFixture.caretOffset
            val identifier = findIdentifierAtCaret(caretOffset)
            val reference = referenceAtCaret()
                ?: error("Reference not found at caret")
            val providerReference = provider.getReferencesByElement(identifier, ProcessingContext()).singleOrNull()
                ?: error("Expected exactly one provider reference for identifier at caret")

            assertEquals(expectedName, identifier.text)
            assertSame(identifier, reference.element)
            assertEquals(expectedName, reference.element.text)
            assertEquals(expectedName, reference.canonicalText)
            assertEquals(TextRange(0, expectedName.length), reference.rangeInElement)
            assertSame(identifier, providerReference.element)
            assertEquals(expectedName, providerReference.element.text)
            result = reference
        }
        return requireNotNull(result)
    }

    private fun assertReferenceAtCaretOwnsIdentifier(
        code: IdeCodeBuilder.() -> String,
        expectedName: String,
    ): PsiReference {
        val builder = IdeCodeBuilder()
        return assertReferenceAtCaretOwnsIdentifier(builder.code(), expectedName)
    }

    private fun configureAndFindProviderReference(code: String, expectedName: String? = null): PsiReference {
        var result: PsiReference? = null
        this.code { code }.editor {
            val caretOffset = myFixture.caretOffset
            val identifier = if (expectedName != null) {
                PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
                    .asSequence()
                    .filter { it.text == expectedName }
                    .minByOrNull { candidate ->
                        when {
                            caretOffset in candidate.textRange.startOffset..candidate.textRange.endOffset -> 0
                            caretOffset < candidate.textRange.startOffset -> candidate.textRange.startOffset - caretOffset
                            else -> caretOffset - candidate.textRange.endOffset
                        }
                    }
            } else {
                findIdentifierAtCaret(caretOffset)
            }
            result = identifier?.let {
                provider.getReferencesByElement(it, ProcessingContext()).firstOrNull()
            }
        }
        return requireNotNull(result) { "Reference not found at caret" }
    }

    private fun PsiReference.assertResolvesToIdentifier(expectedName: String): PsiNameIdentifierOwner {
        val resolved = requireNotNull(resolve() as? PsiNameIdentifierOwner) {
            "Expected reference '$canonicalText' to resolve to PsiNameIdentifierOwner '$expectedName'"
        }
        assertEquals(expectedName, resolved.name)
        assertEquals(expectedName, resolved.nameIdentifier?.text)
        return resolved
    }

    private fun PsiReference.assertResolvesToPhysicalDeclaration(expectedName: String): PsiElement {
        val resolved = requireNotNull(resolve()) {
            "Expected reference '$canonicalText' to resolve to physical declaration '$expectedName'"
        }
        assertTrue(resolved.text.contains(expectedName))
        assertNotNull(resolved.containingFile?.virtualFile)
        return resolved
    }
}
