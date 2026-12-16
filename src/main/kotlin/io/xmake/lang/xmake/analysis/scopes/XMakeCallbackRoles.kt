package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.project.Project
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.calls.LuaCallbackContextResolver
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.shape.argumentCall
import io.xmake.lang.xmake.analysis.calls.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.lookup.CrossDomainVisibleInterfaces
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.ScopeTableKeys
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall
import io.xmake.lang.xmake.description.scope.isScriptRegistration

internal sealed interface XMakeCallbackRole {
    /** The direct body of a configuration entry or namespace call, `target("demo", function ...)`. */
    data class DescriptionBody(
        val call: LuaFunctionCall,
        val scopeKind: ConfigurationScopeKind?,
    ) : XMakeCallbackRole

    /** A script hook registered directly or as a scope-table field. */
    data class ScriptHook(
        val hookName: String,
        val anchor: LuaFunctionCall,
        val registrationScopeKind: ConfigurationScopeKind?,
    ) : XMakeCallbackRole

    data class PlainFunction(val call: LuaFunctionCall?, val ignoredByEntry: Boolean = false) : XMakeCallbackRole
}

internal object XMakeCallbackRoles {

    fun of(
        functionBody: LuaFunctionBody,
        scopeKinds: Collection<String>,
        bindings: DescriptionBindings = functionBody.containingFile.descriptionBindings(),
    ): XMakeCallbackRole {
        val directCall = functionBody.argumentCall()
        if (directCall != null) {
            directRole(directCall, functionBody, scopeKinds, bindings)?.let { return it }
        }
        tableHookRole(functionBody, scopeKinds, bindings)?.let { return it }
        if (directCall == null) {
            val recovered = recoveredDirectCall(functionBody)
            if (recovered != null) directRole(recovered, functionBody, scopeKinds, bindings)?.let { return it }
        }
        return XMakeCallbackRole.PlainFunction(directCall)
    }

    // Recovery can detach the argument from its call. Check table fields before using this fallback.
    private fun recoveredDirectCall(functionBody: LuaFunctionBody): LuaFunctionCall? =
        LuaCallbackContextResolver.resolveCallContext(functionBody)
            ?.anchor
            ?.let { anchor -> PsiTreeUtil.getParentOfType(anchor, LuaFunctionCall::class.java, false) }

    /** Parser recovery can suggest a role without confirming an unshadowed API call. */
    fun isConfirmed(role: XMakeCallbackRole): Boolean = when (role) {
        is XMakeCallbackRole.ScriptHook ->
            !LuaIdentifierRoles.isMemberName(role.anchor.calledFunction ?: return false) &&
                role.anchor.isDirectGlobalCall()

        is XMakeCallbackRole.DescriptionBody -> role.call.isDirectGlobalCall()
        is XMakeCallbackRole.PlainFunction -> false
    }

    private fun directRole(
        call: LuaFunctionCall,
        functionBody: LuaFunctionBody,
        scopeKinds: Collection<String>,
        bindings: DescriptionBindings,
    ): XMakeCallbackRole? {
        if (!bindings.isUnshadowedCandidate(call)) return null
        val callee = call.calleeName ?: return null
        val scopeCall = DescriptionScopeCallClassifier.classify(callee, scopeKinds)
        if (scopeCall is DescriptionScopeCall.ConfigurationEntry || scopeCall == DescriptionScopeCall.NamespaceEntry) {
            // Only the second argument runs as the description body. A detached
            // recovery tree may have no identifiable argument position.
            val index = call.arguments.indexOfFirst { PsiTreeUtil.isAncestor(it, functionBody, false) }
            if (index > 1) return XMakeCallbackRole.PlainFunction(call, ignoredByEntry = true)
            if (index == 0) return null
        }
        return when (scopeCall) {
            DescriptionScopeCall.NamespaceEntry -> XMakeCallbackRole.DescriptionBody(call, null)

            is DescriptionScopeCall.ConfigurationEntry -> {
                val entry = ConfigurationEntryCallParser.parse(scopeCall, callee, call)
                if (!entry.opensScope) null else XMakeCallbackRole.DescriptionBody(call, entry.scopeKind)
            }

            null -> {
                if (!call.registersScript()) return null
                XMakeCallbackRole.ScriptHook(callee, call, registrationScopeKind = null)
            }

            is DescriptionScopeCall.ConfigurationEnd,
            DescriptionScopeCall.NamespaceEnd -> null
        }
    }

    private fun tableHookRole(
        functionBody: LuaFunctionBody,
        scopeKinds: Collection<String>,
        bindings: DescriptionBindings,
    ): XMakeCallbackRole? {
        val fields = TableFields.around(functionBody) ?: return null
        val field = fields.holding(functionBody) ?: return null
        if (fields.directFunctionValue(field) !== functionBody) return null
        val key = fields.keyOf(field).name
        val argument = fields.callArgument() ?: return null
        if (argument.position != 1) return null
        val call = argument.call
        if (!bindings.isUnshadowedCandidate(call)) return null
        val callee = call.calleeName ?: return null
        val entry = ConfigurationEntryCallParser.parse(callee, call, scopeKinds) ?: return null
        if (!entry.opensScope || entry.bodyShape != XMakeConfigurationEntryCall.BodyShape.TABLE) return null
        val apiName = scriptHookApiName(functionBody.project, key, entry.scopeKind) ?: return null
        return XMakeCallbackRole.ScriptHook(apiName, call, registrationScopeKind = entry.scopeKind)
    }

    // Explicit hook names work even before the catalog loads. Scoped keys take precedence over globals.
    private fun scriptHookApiName(
        project: Project,
        key: String,
        scopeKind: ConfigurationScopeKind,
    ): String? {
        if (isScriptRegistration(key)) return key

        val scoped = scopeApiNames(project, scopeKind)
        ScopeTableKeys.apiForTableKey(key, scoped)
            ?.takeIf(::isScriptRegistration)
            ?.let { return it }

        return listOf("on_$key", "before_$key", "after_$key", key).firstOrNull { candidate ->
            project.xmakeAnalysis.catalog.findByName(candidate).any { model ->
                model.name == candidate &&
                    model.type is ApiType.DescriptionApi.GlobalInterface &&
                    CrossDomainVisibleInterfaces.isGlobalInterfaceVisibleInConfigurationDomain(model.registration)
            }
        }
    }

    private fun scopeApiNames(project: Project, scopeKind: ConfigurationScopeKind): Set<String> =
        project.xmakeAnalysis.catalog.availableTopLevelCallables(ApiLookupView.configuration(scopeKind))
            .filter { model ->
                model.type is ApiType.DescriptionApi.ConfigurationItem &&
                    model.configurationScopeKind == scopeKind
            }
            .mapTo(linkedSetOf()) { it.name }
}

/** The caller has already checked that this call can only refer to a builtin. */
internal fun LuaFunctionCall.registersScript(): Boolean {
    val callee = calledFunction ?: return false
    return !LuaIdentifierRoles.isMemberName(callee) &&
        isScriptRegistration(callee.name)
}
