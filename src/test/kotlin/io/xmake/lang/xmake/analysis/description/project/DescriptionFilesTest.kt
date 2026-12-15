package io.xmake.lang.xmake.analysis.description.project

import io.xmake.lang.XMakeTestCase

class DescriptionFilesTest : XMakeTestCase() {
    fun testAssignmentsInsideFunctionsAreNotGlobalsOfTheDescription() {
        val file = myFixture.addFileToProject(
            "xmake.lua",
            """
            visible = 1
            function named() named_body_only = 1 end
            local function helper() local_body_only = 1 end
            local anonymous = function() anonymous_body_only = 1 end
            """.trimIndent(),
        )

        val globals = DescriptionFiles.of(file).single().globals.keys
        assertEquals(setOf("visible", "named"), globals)
    }
}
