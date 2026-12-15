package io.xmake.lang.intellij.project.service

import io.xmake.lang.XMAKE_APIS_FIXTURE_NAME
import io.xmake.lang.XMAKE_POLICIES_FIXTURE_NAME
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakePolicies
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XMakeRuntimeFixtureTest {

    @Test
    fun testVersionedXMakeApisFixtureIsDecodableAndContainsRepresentativeApis() {
        val fixtureFile = requireNotNull(javaClass.getResource("/testData/$XMAKE_APIS_FIXTURE_NAME")) {
            "$XMAKE_APIS_FIXTURE_NAME not found in testData"
        }
        val apis = Json.decodeFromString<XMakeApis>(File(fixtureFile.toURI()).readText())

        assertFalse("Versioned Xmake API fixture should not be empty", apis.descriptionBuiltinApis.isEmpty())
        assertTrue("Versioned fixture should contain root description APIs", "set_project" in apis.descriptionBuiltinApis)
        assertTrue("Versioned fixture should contain module APIs", "path.join" in apis.scriptBuiltinModuleApis)
        assertTrue("Versioned fixture should contain instance APIs", "target:add" in apis.scriptInstanceApis)
    }

    @Test
    fun testVersionedXMakePoliciesFixtureIsDecodableAndContainsRepresentativePolicies() {
        val fixtureFile = requireNotNull(javaClass.getResource("/testData/$XMAKE_POLICIES_FIXTURE_NAME")) {
            "$XMAKE_POLICIES_FIXTURE_NAME not found in testData"
        }
        val policies = Json.decodeFromString<XMakePolicies>(File(fixtureFile.toURI()).readText())
        val policyNames = policies.map { it.name }.toSet()

        assertFalse("Versioned Xmake policy fixture should not be empty", policies.isEmpty())
        assertTrue("Versioned fixture should contain build policy metadata", "build.c++.msvc.runtime" in policyNames)
        assertTrue("Versioned fixture should contain check policy metadata", "check.auto_ignore_flags" in policyNames)
        assertTrue("Versioned fixture should contain compatibility policy metadata", "compatibility.version" in policyNames)
    }
}
