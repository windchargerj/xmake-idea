package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.RuntimeExceptionWithAttachments
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase

class PsiScriptImportDeclarationCollectorTest : XMakeTestCase() {

    fun testCollectsTypedScriptDeclarationsInEncounterOrder() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local json = import("core.base.json")
                    import("")
                    inherit("core.base.option")
                end)
            target_end()
            """.trimIndent()
        )

        val result = read { PsiScriptImportDeclarationCollector.collect(file) }

        assertEquals(listOf("core.base.json", "core.base.option"), result.map { it.modulePath.value })
        assertEquals("json", result.first().returnCaptureName)
        assertTrue(result.last().spec.inheritsApis)
        assertTrue(read { result.all { declaration -> declaration.declarationElement?.isValid == true } })
    }

    fun testRequiresCallerOwnedReadAccess() {
        val file = configureXMakeLua("import(\"core.base.json\")")

        val failure = runCatching {
            AppExecutorUtil.getAppExecutorService().submit {
                PsiScriptImportDeclarationCollector.collect(file)
            }.get()
        }.exceptionOrNull()?.let { error -> error.cause ?: error }

        assertNotNull("expected a read-access assertion", failure)
        assertTrue(
            "expected a platform read-access failure, got ${failure?.javaClass?.name}",
            failure is RuntimeExceptionWithAttachments || failure is AssertionError || failure is IllegalStateException,
        )
    }

    private fun <T> read(action: () -> T): T =
        ReadAction.computeBlocking<T, RuntimeException>(action)
}
