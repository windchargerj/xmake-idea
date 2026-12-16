package io.xmake.lang.test.dsl

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.imports.lookup.ImportsInScope
import io.xmake.lang.xmake.analysis.imports.lookup.ModuleInScope
import io.xmake.lang.xmake.analysis.imports.lookup.testImportLookup
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

fun Project.importsAt(file: XMakeFile): ImportLookupSubject =
    ImportLookupSubject(testImportLookup().viewAt(file))

fun Project.importsAt(file: XMakeFile, identifierText: String): ImportLookupSubject =
    ImportLookupSubject(testImportLookup().viewAt(file, file.identifier(identifierText)))

fun Project.importsAt(file: XMakeFile, place: PsiElement): ImportLookupSubject =
    ImportLookupSubject(testImportLookup().viewAt(file, place))

class ImportLookupSubject internal constructor(
    private val view: ImportsInScope,
) {
    fun visibleName(name: String): VisibleNameSubject =
        VisibleNameSubject(this, view, name)

    fun inheritedApi(name: String): InheritedApiSubject =
        InheritedApiSubject(this, view, name)

    fun importsExactly(vararg modules: String): ImportLookupSubject {
        assertEquals(modules.toList(), view.importedModules.map { it.modulePathText })
        return this
    }

    fun inheritsExactly(vararg modules: String): ImportLookupSubject {
        assertEquals(modules.toList(), view.inheritedModules.map { it.modulePathText })
        return this
    }

    fun visibleModule(name: String): ImportedModuleSubject {
        val imported = resolvedModule(name)
        assertNotNull("Expected visible module named `$name`", imported)
        return ImportedModuleSubject(name, requireNotNull(imported))
    }

    fun importedModule(modulePath: String): ImportedModuleSubject {
        val imported = view.importedModules.singleOrNull { it.modulePathText == modulePath }
        assertNotNull("Expected imported module `$modulePath` in ${view.importedModules.map { it.modulePathText }}", imported)
        return ImportedModuleSubject(modulePath, requireNotNull(imported))
    }

    fun rawImportedModuleView(name: String): ModuleInScope {
        val imported = resolvedModule(name)
        assertNotNull("Expected imported module for visible name `$name`", imported)
        return requireNotNull(imported)
    }

    fun rawInheritedModuleView(module: String): ModuleInScope {
        val inherited = view.inheritedModules.singleOrNull { it.modulePath.value == module }
        assertNotNull("Expected inherited module `$module` in ${view.inheritedModules.map { it.modulePathText }}", inherited)
        return requireNotNull(inherited)
    }

    private fun resolvedModule(name: String): ModuleInScope? =
        view.resolveUnqualifiedName(name)?.primary?.module
}

class VisibleNameSubject internal constructor(
    private val parent: ImportLookupSubject,
    private val view: ImportsInScope,
    private val name: String,
) {
    // Both spellings create the same bindings. Keep the fixture's spelling in the assertion.
    fun fromImport(module: String): ImportLookupSubject =
        resolveAs(module, VisibleNameResolutionMode.RECEIVER_AND_UNQUALIFIED)

    fun fromAddImports(module: String): ImportLookupSubject =
        resolveAs(module, VisibleNameResolutionMode.RECEIVER_AND_UNQUALIFIED)

    fun isUnqualifiedFrom(module: String): ImportLookupSubject =
        resolveAs(module, VisibleNameResolutionMode.UNQUALIFIED)

    fun isOnlyUnqualifiedFrom(module: String): ImportLookupSubject =
        resolveAs(module, VisibleNameResolutionMode.UNQUALIFIED_ONLY)

    private fun resolveAs(
        module: String,
        mode: VisibleNameResolutionMode,
    ): ImportLookupSubject {
        val unqualified = "unqualified visible name `$name`"
        when (mode) {
            VisibleNameResolutionMode.RECEIVER_AND_UNQUALIFIED -> {
                assertModule("receiver visible name `$name`", module, view.resolveReceiverModule(name))
                assertModule(unqualified, module, unqualifiedModule())
            }

            VisibleNameResolutionMode.UNQUALIFIED ->
                assertModule(unqualified, module, unqualifiedModule())

            VisibleNameResolutionMode.UNQUALIFIED_ONLY -> {
                assertModule(unqualified, module, unqualifiedModule())
                assertNull("Expected no receiver imported module named `$name`", view.resolveReceiverModule(name))
            }
        }
        return parent
    }

    private fun unqualifiedModule(): ModuleInScope? =
        view.resolveUnqualifiedName(name)?.primary?.module

    fun isNotVisible(): ImportLookupSubject {
        assertNull("Expected no unqualified imported module named `$name`", unqualifiedModule())
        assertNull("Expected no receiver imported module named `$name`", view.resolveReceiverModule(name))
        assertNull("Expected no receiver visible-name destination named `$name`", view.resolveReceiverName(name))
        return parent
    }
}

internal enum class VisibleNameResolutionMode {
    RECEIVER_AND_UNQUALIFIED,
    UNQUALIFIED,
    UNQUALIFIED_ONLY,
}

class InheritedApiSubject internal constructor(
    private val parent: ImportLookupSubject,
    private val view: ImportsInScope,
    private val name: String,
) {
    fun isExposedAs(
        primary: String,
        shadowed: List<String> = emptyList(),
        conflicts: List<String> = emptyList(),
    ): ImportLookupSubject {
        val exposures = view.resolveInheritedApiExposures(name)
        assertNotNull("Expected inherited API exposures for `$name`", exposures)
        requireNotNull(exposures)
        assertEquals(primary, exposures.primary.fullName)
        assertEquals(shadowed, exposures.shadowed.map { it.fullName })
        assertEquals(conflicts, exposures.conflicts.map { it.fullName })
        return parent
    }

    fun isNotExposed(): ImportLookupSubject {
        assertNull("Expected no inherited API exposures for `$name`", view.resolveInheritedApiExposures(name))
        return parent
    }
}

private fun assertModule(
    description: String,
    expectedModule: String,
    actual: ModuleInScope?,
) {
    assertNotNull("Expected $description to resolve to `$expectedModule`", actual)
    assertEquals(expectedModule, actual?.modulePathText)
}

class ImportedModuleSubject internal constructor(
    private val name: String,
    internal val imported: ModuleInScope,
) {
    fun resolvesTo(module: String): ImportedModuleSubject {
        assertEquals(module, imported.modulePathText)
        return this
    }

    fun exposesApis(vararg apis: String): ImportedModuleSubject {
        assertEquals(apis.toList(), imported.apis.map { it.name })
        return this
    }

    fun exposesApisInAnyOrder(vararg apis: String): ImportedModuleSubject {
        assertEquals(apis.toList().sorted(), imported.apis.map { it.name }.sorted())
        return this
    }

    fun exposesNoApis(): ImportedModuleSubject {
        assertTrue("Expected `$name` to expose no APIs", imported.apis.isEmpty())
        return this
    }

    fun hasKind(kind: ImportedObjectKind): ImportedModuleSubject {
        assertEquals(kind, imported.kind)
        return this
    }

    fun hasReceiverNames(vararg names: String): ImportedModuleSubject {
        assertEquals(names.toSet(), imported.namesInScope)
        return this
    }

    fun hasNoReceiverNames(): ImportedModuleSubject {
        assertTrue("Expected `$name` to have no receiver visible names", imported.namesInScope.isEmpty())
        return this
    }

    fun hasDifferentResolutionKeyFrom(other: ImportedModuleSubject): ImportedModuleSubject {
        assertNotEquals(imported.resolutionKey, other.imported.resolutionKey)
        return this
    }
}

private fun XMakeFile.identifier(text: String): LuaIdentifier =
    PsiTreeUtil.findChildrenOfType(this, LuaIdentifier::class.java)
        .firstOrNull { it.text == text }
        ?: error("Expected identifier `$text` in ${virtualFile?.path ?: name}")
