package io.xmake.lang.lua.analysis

import io.xmake.lang.XMakeTestCase

class LuaBlockVisibilityTest : XMakeTestCase() {

    fun testRepeatLocalHasNoBindingAfterTheUntilCondition() = code {
        """
        repeat
            local done = true
        until done
        print(done)
        """
    }.editor {
        val (declaration, condition, afterLoop) = identifiers("done")
        assertSame(declaration, LuaNameVisibility.resolveBinding(condition))
        assertNull(LuaNameVisibility.resolveBinding(afterLoop))
    }

    fun testOuterGotoCannotReachLabelsInAChildBlockOrFunction() = code {
        """
        do ::inner:: end
        local function run() ::hidden:: end
        goto inner
        goto hidden
        ::outside::
        """
    }.editor {
        for (name in listOf("inner", "hidden")) {
            val reference = identifiers(name).last()
            assertEquals(listOf("outside"), LuaLabelVisibility.visibleLabelNames(reference))
            assertNull(LuaLabelVisibility.resolveLabelReference(reference))
        }
    }
}
