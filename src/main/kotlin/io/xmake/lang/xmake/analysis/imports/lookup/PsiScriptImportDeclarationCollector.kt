package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.ThreadingAssertions
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.script.imports.PsiModuleImport
import io.xmake.lang.xmake.analysis.script.imports.PsiScriptImportCallParser

internal object PsiScriptImportDeclarationCollector {

    private val LOG = logger<PsiScriptImportDeclarationCollector>()

    @RequiresReadLock
    fun collect(importScanRoot: PsiElement): List<PsiModuleImport> {
        ThreadingAssertions.assertReadAccess()
        return try {
            val declarations = mutableListOf<PsiModuleImport>()
            PsiTreeUtil.findChildrenOfType(importScanRoot, LuaFunctionCall::class.java)
                .asSequence()
                .filter(PsiScriptImportCallParser::isImportCall)
                .forEach { call ->
                    PsiScriptImportCallParser.parseDeclaration(call)
                        .onSuccess(declarations::add)
                }
            declarations
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            LOG.warn("Reading the import declarations failed; the imports of this file answer none", e)
            emptyList()
        }
    }
}
