package io.xmake.lang

import io.xmake.lang.xmake.analysis.query.diagnostics.IdentifierDiagnosticQuery
import kotlin.system.measureNanoTime

class QueryCostProbe : XMakeTestCase() {
    fun testQueryCost() {
        for (size in listOf(1, 200)) {
            val head = buildString {
                repeat(size) { i ->
                    appendLine("target('t$i')")
                    repeat(10) { appendLine("add_files('f$it.c')") }
                }
            }
            val cold = mutableListOf<Long>()
            val hot = mutableListOf<Long>()
            repeat(11) { run ->
                val id = identifierAtCaret(head + "add_fi<caret>les('$run.c')")
                val first = measureNanoTime { IdentifierDiagnosticQuery.diagnostics(id) }
                val again = measureNanoTime { IdentifierDiagnosticQuery.diagnostics(id) }
                if (run > 0) {
                    cold += first
                    hot += again
                }
            }
            println("COST targets=$size cold-ns=" + cold.sorted() + " hot-ns=" + hot.sorted())
        }
    }
}
