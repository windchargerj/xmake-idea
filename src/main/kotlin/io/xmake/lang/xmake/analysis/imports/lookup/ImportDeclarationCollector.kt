package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.description.hooks.AddImportsModulePaths
import io.xmake.lang.xmake.analysis.description.hooks.AddImportsScope
import io.xmake.lang.xmake.analysis.imports.syntax.PsiAddImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiImport

object ImportDeclarationCollector {

    private val LOG = logger<ImportDeclarationCollector>()

    private val ADD_IMPORTS_FUNCTION_NAMES = setOf("add_imports")

    internal fun collectAddImportDeclarations(
        anchor: PsiElement,
        apiExists: (String) -> Boolean
    ): List<PsiImport> {
        return try {
            PsiTreeUtil.findChildrenOfType(anchor.containingFile, LuaFunctionCall::class.java)
                .flatMap { call -> declarationsFor(call, apiExists) }
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            LOG.warn("Failed to collect add_imports declarations for this file", e)
            emptyList()
        }
    }

    private fun declarationsFor(call: LuaFunctionCall, apiExists: (String) -> Boolean): List<PsiAddImport> {
        if (!call.isDirectGlobalCall(ADD_IMPORTS_FUNCTION_NAMES)) return emptyList()
        val scopeKind = AddImportsScope.resolve(call, apiExists) ?: return emptyList()

        // One add_imports call can mix individual paths and arrays. Keep valid entries in argument order.
        return call.arguments.flatMap(AddImportsModulePaths::extract).mapNotNull { path ->
            if (path !is AddImportsModulePaths.Result.Valid) return@mapNotNull null
            PsiAddImport(
                modulePath = path.modulePath,
                importCallPointer = SmartPointerManager.createPointer(call as PsiElement),
                targetScopeKind = scopeKind
            )
        }
    }
}
