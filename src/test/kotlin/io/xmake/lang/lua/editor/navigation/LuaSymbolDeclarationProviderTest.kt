package io.xmake.lang.lua.editor.navigation

import com.intellij.model.Symbol
import com.intellij.model.psi.PsiSymbolDeclaration
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.SmartPointerManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import java.util.concurrent.TimeUnit

@Suppress("UnstableApiUsage")
class LuaSymbolDeclarationProviderTest : XMakeTestCase() {

    private val provider = LuaSymbolDeclarationProvider()

    fun testParameterDeclarationExposesOnlyItsOwnSymbol() {
        code {
            """
            target("demo")
                on_load(function (tar<caret>get)
                end)
            target_end()
            """
        }.editor {
            assertDeclaresIdentifier(declarationsAtCaret(), identifierAtCaret())
        }
    }

    fun testParameterUseDoesNotExposeDeclarationProviderSymbol() {
        code {
            """
            target("demo")
                on_load(function (target)
                    tar<caret>get:add("defines", "DEBUG")
                end)
            target_end()
            """
        }.editor {
            assertEmpty(declarationsAtCaret())
        }
    }

    fun testLocalVariableDeclarationExposesOnlyItsOwnSymbol() {
        code {
            """
            local va<caret>lue = 1
            local copy = value
            """
        }.editor {
            assertDeclaresIdentifier(declarationsAtCaret(), identifierAtCaret())
        }
    }

    fun testGlobalWriteDeclaresASymbolButLocalWritesReferenceTheirBinding() {
        code { "val<caret>ue = 42" }.editor {
            assertDeclaresIdentifier(declarationsAtCaret(), identifierAtCaret())
        }
        code { "local value\nval<caret>ue = 42" }.editor {
            assertEmpty(declarationsAtCaret())
        }
        code { "local value\nfunction val<caret>ue() end" }.editor {
            assertEmpty(declarationsAtCaret())
        }
    }

    fun testLocalFunctionDeclarationExposesOnlyItsOwnSymbol() {
        code {
            """
            local function gre<caret>et()
            end
            greet()
            """
        }.editor {
            assertDeclaresIdentifier(declarationsAtCaret(), identifierAtCaret())
        }
    }

    fun testLabelDeclarationExposesOnlyItsOwnSymbol() {
        code {
            """
            goto done
            ::do<caret>ne::
            """
        }.editor {
            assertDeclaresIdentifier(declarationsAtCaret(), identifierAtCaret())
        }
    }

    fun testMemberUseDoesNotExposeDeclarationProviderSymbol() {
        code {
            """
            local table_value = {}
            local value = table_value.fi<caret>eld
            """
        }.editor {
            assertEmpty(declarationsAtCaret())
        }
    }

    fun testOffsetHintDoesNotChangeDeclarationProjection() {
        val identifier = identifierAtCaret("local val<caret>ue = 1")

        listOf(-1, 0, identifier.textLength - 1, identifier.textLength, identifier.textLength + 1).forEach { offset ->
            assertDeclaresIdentifier(provider.getDeclarations(identifier, offset), identifier)
        }
    }

    fun testNonLuaPsiDoesNotExposeDeclarationProviderSymbol() {
        val plainTextFile = PsiFileFactory.getInstance(project).createFileFromText(
            "plain.txt",
            PlainTextLanguage.INSTANCE,
            "value"
        )
        val element = requireNotNull(plainTextFile.findElementAt(0))

        assertEmpty(provider.getDeclarations(element, 0))
    }

    fun testPointerRestoresUnchangedDeclarationInBackgroundReadAction() {
        val identifier = identifierAtCaret("local val<caret>ue = 1")
        val declaration = provider.getDeclarations(identifier, -1).single()
        val symbolPointer = declaration.symbol.createPointer()
        val identifierPointer = SmartPointerManager.createPointer(identifier)

        assertTrue(
            backgroundRead {
                val currentIdentifier = identifierPointer.element ?: return@backgroundRead false
                val restored = symbolPointer.dereference() ?: return@backgroundRead false
                val fresh = provider.getDeclarations(currentIdentifier, -1).single().symbol
                restored == fresh
            }
        )
    }

    fun testPointerTracksRenameAndMatchesFreshSymbolIdentity() {
        configureXMakeLua("local val<caret>ue = 1")
        val identifier = identifierAtCaret()
        val symbolPointer = provider.getDeclarations(identifier, -1).single().symbol.createPointer()
        val identifierPointer = SmartPointerManager.createPointer(identifier)

        WriteCommandAction.runWriteCommandAction(project) {
            identifier.setName("renamed_value")
        }

        assertTrue(
            backgroundRead {
                val renamedIdentifier = identifierPointer.element ?: return@backgroundRead false
                if (!renamedIdentifier.isValid || renamedIdentifier.name != "renamed_value") {
                    return@backgroundRead false
                }
                val restored = symbolPointer.dereference() ?: return@backgroundRead false
                val fresh = provider.getDeclarations(renamedIdentifier, -1).single().symbol
                restored == fresh
            }
        )
    }

    fun testPointerDoesNotRestoreAfterDeclarationBecomesUse() {
        val identifier = identifierAtCaret("local val<caret>ue = 1")
        val pointer = provider.getDeclarations(identifier, -1).single().symbol.createPointer()
        val document = myFixture.editor.document

        WriteCommandAction.runWriteCommandAction(project) {
            document.setText("value")
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }

        assertNull(backgroundRead { pointer.dereference() })
    }

    private fun declarationsAtCaret(): Collection<PsiSymbolDeclaration> {
        val identifier = identifierAtCaret()
        return provider.getDeclarations(
            identifier,
            myFixture.caretOffset - identifier.textRange.startOffset
        )
    }

    private fun assertDeclaresIdentifier(
        declarations: Collection<PsiSymbolDeclaration>,
        identifier: LuaIdentifier
    ): Symbol {
        assertSize(1, declarations)
        val declaration = declarations.single()
        assertSame(identifier, declaration.declaringElement)
        assertEquals(TextRange(0, identifier.textLength), declaration.rangeInDeclaringElement)
        return declaration.symbol
    }

    private fun <T> backgroundRead(action: () -> T): T {
        val future = AppExecutorUtil.getAppExecutorService().submit<T> {
            ReadAction.computeBlocking<T, RuntimeException>(action)
        }
        // A queued write can block the reader until the editor thread handles its events.
        return PlatformTestUtil.waitForFuture(future, TimeUnit.SECONDS.toMillis(30))
    }
}
