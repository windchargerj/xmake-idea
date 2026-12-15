package io.xmake.lang.xmake.ide.annotation.diagnostics

import com.intellij.lang.annotation.ProblemGroup

/** All Xmake semantic errors share one group, so the Problems view shows them as one family and
 *  a test can tell them from the parser's syntax errors. */
internal object XMakeSemanticProblemGroup : ProblemGroup {
    const val NAME = "XMake semantic error"

    override fun getProblemName(): String = NAME
}
