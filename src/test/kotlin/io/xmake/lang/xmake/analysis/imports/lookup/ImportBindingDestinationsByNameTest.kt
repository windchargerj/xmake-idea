package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ReadAction
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

class ImportBindingDestinationsByNameTest : XMakeTestCase() {

    fun testEmptyAndMissingResolutionKeysProduceNoDestinations() {
        val empty = resolveImportNames(
            bindings = emptyList(),
            importedModulesByResolutionKey = emptyMap(),
        )
        assertTrue(empty.isEmpty())

        val missing = resolveImportNames(
            bindings = listOf(binding("missing", "unknown", "name")),
            importedModulesByResolutionKey = emptyMap(),
        )
        assertTrue(missing.isEmpty())
    }

    fun testABindingIsIndexedUnderItsNameWithItsKindAndDeclaration() {
        val file = configureXMakeLua(
            """
            target("demo")
                add_imports("core.base.json")
            target_end()
            """.trimIndent()
        )
        val pointer = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(file as PsiElement)
        val resolved = binding(
            path = "core.base.json",
            key = "json",
            name = "first",
            isReturnCapture = true,
            pointer = pointer,
        )
        val result = resolveImportNames(
            bindings = listOf(resolved),
            importedModulesByResolutionKey = mapOf("json" to module("json", "first")),
        )

        assertEquals(listOf("first"), result.keys.toList())
        val first = requireNotNull(result.getValue("first"))
        assertTrue(first.primary.isReturnCapture)
        assertSame(
            file,
            ReadAction.computeBlocking<Any?, RuntimeException> { first.primary.importCallPointer?.element }
        )
    }

    fun testLatestPrimaryAndReverseOlderShadowedConflictOrderArePreserved() {
        val bindings = listOf(
            binding("old", "old", "shared"),
            binding("same", "same", "shared"),
            binding("other", "other", "shared"),
            binding("same", "same", "shared"),
        )
        val result = resolveImportNames(
            bindings = bindings,
            importedModulesByResolutionKey = mapOf(
                "old" to module("old", "old"),
                "same" to module("same", "same"),
                "other" to module("other", "other"),
            ),
        )

        val destinations = requireNotNull(result["shared"])
        assertEquals("same", destinations.primary.module.resolutionKey)
        assertEquals(listOf("same"), destinations.shadowed.map { it.module.resolutionKey })
        assertEquals(listOf("other", "old"), destinations.conflicts.map { it.module.resolutionKey })
    }

    private fun binding(
        path: String,
        key: String,
        name: String,
        isReturnCapture: Boolean = false,
        pointer: com.intellij.psi.SmartPsiElementPointer<com.intellij.psi.PsiElement>? = null,
    ): ResolvedImportBinding {
        val importBinding = ImportBinding(
            modulePath = ModulePath(path),
            bindingName = name,
            isReturnCapture = isReturnCapture,
        )
        val exports = ModuleExports(
            modulePathText = path,
            resolutionKey = key,
            apis = emptyList(),
            kind = ImportedObjectKind.MODULE,
        )
        return ResolvedImportBinding(importBinding, exports, pointer)
    }

    private fun module(key: String, name: String): ModuleInScope =
        ModuleInScope(
            modulePath = ModulePath(key),
            resolutionKey = key,
            apis = emptyList(),
            namesInScope = setOf(name),
        )
}
