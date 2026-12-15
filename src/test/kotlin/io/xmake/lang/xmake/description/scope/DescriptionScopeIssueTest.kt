package io.xmake.lang.xmake.description.scope

import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import junit.framework.TestCase

class DescriptionScopeIssueTest : TestCase() {

    fun testDescriptionScopeIssueStoresSeverityMessageAndLocation() {
        val location = SemanticLocation(FileIdentity("src/xmake.lua"), 4)
        val issue = DescriptionScopeIssue(DescriptionScopeIssue.Severity.WARNING, "scope is provisional", location)

        assertEquals(DescriptionScopeIssue.Severity.WARNING, issue.severity)
        assertEquals("scope is provisional", issue.message)
        assertEquals(location, issue.location)
    }

    fun testDescriptionScopeIssueRejectsBlankMessage() {
        try {
            DescriptionScopeIssue(DescriptionScopeIssue.Severity.ERROR, "")
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
