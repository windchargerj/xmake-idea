package io.xmake.project.view

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.icons.XMakeIcons

/** The icon the elements of an `xmake.lua` carry. xmake looks that file up through the file
 *  system, which finds it whatever its case where the file system ignores the case. */
class XMakeIconProviderTest : BasePlatformTestCase() {

    private val provider = XMakeIconProvider()

    fun testTheElementsOfAnXmakeLuaCarryItsIconWhateverTheCase() {
        listOf("xmake.lua", "XMAKE.LUA").forEach { name ->
            val file = myFixture.addFileToProject("$name/$name", "target(\"demo\")\n")

            assertEquals(name, XMakeIcons.XMAKE, provider.getIcon(file, 0))
            assertEquals(name, XMakeIcons.XMAKE, provider.getIcon(requireNotNull(file.firstChild), 0))
        }
    }

    fun testTheElementsOfAnotherLuaFileCarryNoIcon() {
        val file = myFixture.addFileToProject("build.lua", "target(\"demo\")\n")

        assertNull(provider.getIcon(file, 0))
        assertNull(provider.getIcon(requireNotNull(file.firstChild), 0))
    }
}
