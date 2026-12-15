package io.xmake.utils.path

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.IncorrectOperationException
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue

/** The two ways a working directory's macros are expanded: for a run, and for a check,
 *  where a macro that would ask the user for its value is refused. */
class WorkingDirectoryResolverTest : BasePlatformTestCase() {

    fun testBothExpandAMacroThePlatformKnows() {
        val expanded = WorkingDirectoryResolver.resolve(project, "\$PROJECT_DIR\$")

        assertFalse(expanded, expanded.contains("PROJECT_DIR"))
        assertTrue(expanded, File(expanded).isAbsolute)
        assertEquals(expanded, WorkingDirectoryResolver.resolveValidated(project, "\$PROJECT_DIR\$"))
    }

    fun testAMacroThePlatformDoesNotKnowStaysAsWritten() {
        assertEquals("\$NoSuchMacro\$", WorkingDirectoryResolver.resolve(project, "\$NoSuchMacro\$"))
        assertEquals("\$NoSuchMacro\$", WorkingDirectoryResolver.resolveValidated(project, "\$NoSuchMacro\$"))
    }

    fun testTheValidatedResolveRefusesAMacroThatWouldAskTheUserForAValue() {
        val refused = try {
            WorkingDirectoryResolver.resolveValidated(project, "\$Prompt\$")
            null
        } catch (error: IncorrectOperationException) {
            error
        }

        assertNotNull("the prompting macro was not refused", refused)
    }
}
