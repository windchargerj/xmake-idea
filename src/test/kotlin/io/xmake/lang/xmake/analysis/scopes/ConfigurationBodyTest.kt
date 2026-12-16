package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind.INSTANCE_METHOD
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.OPTION
import io.xmake.lang.xmake.script.instances.InstanceType
import org.junit.Assert.assertNotEquals

class ConfigurationBodyTest : XMakeTestCase() {

    fun testAnOptionTableClosesOnReturnButFalseLeavesTheOptionOpen() = code {
        """
        option("fast", {showmenu = true})
        set_project("demo")
        option("debug", false)
            set_showmenu(true)
        option_end()
        """
    }.editor {
        val afterTable = identifiers("set_project").single().domainState()
        val afterFalse = identifiers("set_showmenu").single().domainState()
        assertEquals(ExecutionScope.Description(), afterTable.primaryScope)
        assertEquals(ExecutionScope.Configuration(setOf(OPTION)), afterFalse.primaryScope)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
    }

    fun testOnlyDirectHookValuesInATargetTableRunAsScripts() = code {
        """
        target("app", {
            custom = function() print("custom") end,
            on_load = wrap(function() print("wrapped") end),
            after_load = function() print("direct") end
        })
        """
    }.editor {
        val (custom, wrapped, direct) = identifiers("print")
        assertFalse(LookupContext.forIdentifier(custom).hasScriptScope)
        assertFalse(LookupContext.forIdentifier(wrapped).hasScriptScope)
        assertTrue(LookupContext.forIdentifier(direct).hasScriptScope)
    }

    fun testTableAndStandaloneOnLoadPassTheTargetToTheCallback() = code {
        """
        target("lib", {on_load = function(lib) print(lib:name()) end})
        target("app")
            on_load(function(app) print(app:name()) end)
        """
    }.editor {
        val target = XMakeType.Instance(InstanceType("target"))
        for (name in listOf("lib", "app")) {
            val parameter = identifiers(name).first()
            val context = LookupContext.forIdentifier(parameter)
            assertEquals(name, target, IdentifierTypeInference.inferType(parameter, context))
        }
        val methods = identifiers("name")
        assertEquals(2, methods.size)
        for (method in methods) {
            val view = requireNotNull(IdentifierSemanticQuery.view(method))
            assertEquals(INSTANCE_METHOD, view.classification)
            assertTrue(view.diagnostics.isEmpty())
        }
    }

    fun testLocalOnLoadDoesNotSupplyATargetReceiver() = code {
        """
        local function on_load(callback) callback({}) end
        target("app")
        on_load(function(value) print(value:name()) end)
        """
    }.editor {
        val parameter = identifiers("value").first()
        assertNull(IdentifierTypeInference.inferType(parameter, LookupContext.forIdentifier(parameter)))
        val method = requireNotNull(IdentifierSemanticQuery.view(identifiers("name").single()))
        assertNotEquals(INSTANCE_METHOD, method.classification)
        assertTrue(method.diagnostics.isEmpty())
    }
}
