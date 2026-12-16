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
import io.xmake.lang.xmake.analysis.script.imports.PsiAddImport
import io.xmake.lang.xmake.analysis.script.imports.PsiImport

object ImportDeclarationCollector {

    private val LOG = logger<ImportDeclarationCollector>()

    private val ADD_IMPORTS_FUNCTION_NAMES = setOf("add_imports")

    internal fun collectAddImportDeclarations(
        anchor: PsiElement,
        apiExists: (String) -> Boolean
    ): List<PsiImport> {
        return try {
            val calls = PsiTreeUtil.findChildrenOfType(anchor.containingFile, LuaFunctionCall::class.java)
            buildList {
                for (call in calls) {
                    if (!call.isDirectGlobalCall(ADD_IMPORTS_FUNCTION_NAMES)) continue
                    val domain = AddImportsScope.resolve(call, apiExists) ?: continue
                    val paths = call.arguments.flatMap(AddImportsModulePaths::extract)
                    for (path in paths) {
                        if (path !is AddImportsModulePaths.Result.Valid) continue
                        add(
                            PsiAddImport(
                                modulePath = path.modulePath,
                                importCallPointer = SmartPointerManager.createPointer(call as PsiElement),
                                targetDomainType = domain
                            )
                        )
                    }
                }
            }
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            LOG.warn("Reading the add_imports declarations failed; they answer none here", e)
            emptyList()
        }
    }
}
