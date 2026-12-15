package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.context.FileScope
import io.xmake.lang.xmake.analysis.context.PsiDomainFileModel
import io.xmake.lang.xmake.analysis.context.PsiScriptContextRegion
import io.xmake.lang.xmake.analysis.context.XMakePsiDomainInterpreter
import io.xmake.lang.xmake.language.source.FileIdentity

class ImportScanRootProjectionTest : XMakeTestCase() {

    fun testScanEntriesKeepTheFileRootFirst() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                end)
                on_config(function (target)
                    add_defines("CONFIGURED")
                end)
            target_end()
            """.trimIndent(),
        )

        ReadAction.computeBlocking<Unit, RuntimeException> {
            val model = XMakePsiDomainInterpreter.interpret(file)
            val entries = ImportScanRootProjection.scanEntries(file, model)

            assertSame(file, entries.first().element)
            assertTrue(entries.first().root.isFileRoot)
            assertTrue(entries.drop(1).all { !it.root.isFileRoot })

            val configuredOffset = file.text.indexOf("add_defines")
            val configuredRoot = ImportScanRootProjection.rootAt(file, model, configuredOffset)
            assertFalse(configuredRoot.isFileRoot)
            assertTrue(requireNotNull(configuredRoot.location.rangeSpan).contains(configuredOffset))
        }
    }

    fun testProjectionOmitsInvalidRegionAndPreservesRemainingOrder() {
        val file = configureXMakeLua("local remove_me = true")
        val identifier = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .single { it.text == "remove_me" }
        val invalidRegion = PsiScriptContextRegion.from(identifier.textRange, identifier)
        val survivingRegion = PsiScriptContextRegion.from(file.textRange, file)
        val model = PsiDomainFileModel(
            fileScope = FileScope(
                fileIdentity = FileIdentity("xmake.lua"),
                regions = emptyList(),
            ),
            scriptContextRegions = listOf(invalidRegion, survivingRegion),
        )

        WriteCommandAction.runWriteCommandAction(project) {
            identifier.delete()
        }

        ReadAction.computeBlocking<Unit, RuntimeException> {
            assertNull(invalidRegion.resolve())
            val entries = ImportScanRootProjection.scanEntries(file, model)
            assertEquals(2, entries.size)
            assertSame(file, entries[0].element)
            assertSame(file, entries[1].element)
            assertTrue(entries[0].root.isFileRoot)
            assertFalse(entries[1].root.isFileRoot)
            assertEquals(survivingRegion.range.startOffset, entries[1].root.rangeStartOffset)
            assertEquals(survivingRegion.range.endOffset, entries[1].root.rangeEndOffset)
        }
    }
}
