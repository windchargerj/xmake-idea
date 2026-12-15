package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.analysis.description.hooks.PsiDescriptionAddImportsModulePathExtractor
import io.xmake.lang.xmake.analysis.description.hooks.PsiDescriptionAddImportsOwnerScope
import io.xmake.lang.xmake.analysis.script.imports.PsiAddImport
import io.xmake.lang.xmake.analysis.script.imports.PsiImport

/**
 * Collects the `add_imports` declarations of a description file from PSI.
 *
 * `ImportLookup`, in the parent package, is the public entry point for consumers that need a
 * position-aware [ImportLookupView].
 */
object ImportDeclarationCollector {

    private val LOG = logger<ImportDeclarationCollector>()

    private val ADD_IMPORTS_FUNCTION_NAMES = setOf("add_imports")

    internal fun collectAddImportDeclarations(
        anchor: PsiElement,
        apiExists: (String) -> Boolean
    ): List<PsiImport> {
        return try {
            val declarations = mutableListOf<PsiImport>()
            PsiTreeUtil.findChildrenOfType(anchor.containingFile, LuaFunctionCall::class.java)
                .asSequence()
                .filter { call ->
                    PsiPlainXMakeCallEligibility.isEligiblePlainXMakeCall(
                        call,
                        ADD_IMPORTS_FUNCTION_NAMES,
                    )
                }
                .mapNotNull { call ->
                    PsiDescriptionAddImportsOwnerScope.resolve(call, apiExists)?.let { call to it }
                }
                .forEach { (call, targetDomainType) ->
                    call.arguments
                        .flatMap(PsiDescriptionAddImportsModulePathExtractor::extract)
                        .filterIsInstance<PsiDescriptionAddImportsModulePathExtractor.Result.Valid>()
                        .forEach { path ->
                            declarations += PsiAddImport(
                                modulePath = path.modulePath,
                                declarationPointer = SmartPointerManager.createPointer(call as PsiElement),
                                targetDomainType = targetDomainType
                            )
                        }
                }
            declarations
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            LOG.warn("Reading the add_imports declarations failed; they answer none here", e)
            emptyList()
        }
    }
}
