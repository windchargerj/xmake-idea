package io.xmake.lang.xmake.analysis.modules

import org.junit.Assert.assertSame
import org.junit.Test

class XMakeModuleSearchStrategyTest {

    /** Every lookup of an imported module reads the roots; finding them walks the PATH and
     *  probes the directories, which the highlighting of a file does hundreds of times. */
    @Test
    fun `the roots are found once for the process`() {
        val roots = XMakeModuleSearchStrategy().searchRoots()

        assertSame(roots, XMakeModuleSearchStrategy().searchRoots())
    }
}
