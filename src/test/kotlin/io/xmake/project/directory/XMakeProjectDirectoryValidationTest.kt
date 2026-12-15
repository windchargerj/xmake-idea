package io.xmake.project.directory

import com.intellij.execution.configurations.RuntimeConfigurationError
import junit.framework.TestCase

/** The configured directory of a host, of whichever kind, must be absolute on that host: the
 *  message names the rule, and no host type it does not know. */
class XMakeProjectDirectoryValidationTest : TestCase() {

    fun testAHostDirectoryOfAnyHostKindIsToldWithoutANamedHostType() {
        val error = try {
            validateAbsoluteHostDirectory("C:\\xmake")
            null
        } catch (error: RuntimeConfigurationError) {
            error
        }

        assertEquals(
            "XMake project directory must be an absolute host path",
            requireNotNull(error).message,
        )
    }

    fun testAnAbsoluteHostDirectoryPasses() {
        assertEquals("/home/user/project", validateAbsoluteHostDirectory("/home/user/project"))
    }
}
