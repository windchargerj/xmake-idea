package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.ThreadingAssertions
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.script.imports.PsiScriptExecutionBoundary
import io.xmake.lang.xmake.analysis.script.imports.PsiModuleImport
import io.xmake.lang.xmake.analysis.script.imports.PsiScriptImportCallParser

internal object PsiScriptImportDeclarationCollector {

    private val LOG = logger<PsiScriptImportDeclarationCollector>()

    @RequiresReadLock
    fun collect(importScanRoot: PsiElement): List<PsiModuleImport> {
        ThreadingAssertions.assertReadAccess()
        return try {
            PsiScriptExecutionBoundary.reachableCalls(importScanRoot)
                .asSequence()
                .filter(PsiScriptImportCallParser::isImportCall)
                .mapNotNull { call -> PsiScriptImportCallParser.parseDeclaration(call).getOrNull() }
                .toList()
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            LOG.warn("Reading the import declarations failed; the imports of this file answer none", e)
            emptyList()
        }
    }
}
