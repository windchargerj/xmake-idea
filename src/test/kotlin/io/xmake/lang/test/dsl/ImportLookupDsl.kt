package io.xmake.lang.test.dsl

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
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

    private fun resolvedModule(name: String): ModuleInScope? =
        view.resolveReceiverModule(name)
}

class VisibleNameSubject internal constructor(
    private val parent: ImportLookupSubject,
    private val view: ImportsInScope,
    private val name: String,
) {
    fun fromImport(module: String): ImportLookupSubject {
        assertModule("receiver `$name`", module, view.resolveReceiverModule(name))
        assertTrue(name in view.importedNames)
        return parent
    }

    fun fromAddImports(module: String): ImportLookupSubject = fromImport(module)

    fun isCaptureOnlyFrom(module: String): ImportLookupSubject {
        val capture = view.importedModules.singleOrNull { name in it.captureNames }
        assertModule("captured return value `$name`", module, capture)
        assertTrue(name in view.importedNames)
        assertNull(view.resolveReceiverModule(name))
        return parent
    }

    fun isNotVisible(): ImportLookupSubject {
        assertTrue(name !in view.importedNames)
        assertNull(view.resolveReceiverModule(name))
        return parent
    }
}

class InheritedApiSubject internal constructor(
    private val parent: ImportLookupSubject,
    private val view: ImportsInScope,
    private val name: String,
) {
    fun isExposedAs(primary: String): ImportLookupSubject {
        assertEquals(primary, view.resolveInheritedApi(name)?.fullName)
        return parent
    }

    fun isNotExposed(): ImportLookupSubject {
        assertNull("Expected no inherited API exposures for `$name`", view.resolveInheritedApi(name))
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
