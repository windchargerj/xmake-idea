package io.xmake.lang.xmake.analysis.validation.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.directValue
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.scopeRegions
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

/** Only suggest a visible name for a confirmed entry, never for a recovered or ambiguous call. */
internal fun LuaStatement.blankConfigurationName(): PsiElement? {
    val call = this.call ?: return null
    val argument = call.arguments.firstOrNull() ?: return null
    val literal = argument.directValue() as? LuaString ?: return null
    val name = LuaStaticStringLiterals.exactUnescapedStaticContentText(literal) ?: return null
    if (name.isNotBlank()) return null

    return project.xmakeAnalysis.catalog.withSnapshot {
        confirmedBlankEntry(call, argument, name)
    }
}

private fun LuaStatement.confirmedBlankEntry(call: LuaFunctionCall, argument: PsiElement, name: String): PsiElement? {
    // The same site can be a configuration entry on one load and a Lua call on another.
    val regions = containingFile.scopeRegions()
    if (regions.entryInputs[this]?.evidence != DomainEvidenceSource.PARSED) return null
    if (shouldSkipDescriptionChecks(containingFile)) return null
    if (regions.bindings.calls[call]?.mayCallLua == true || !call.isDirectGlobalCall()) return null
    if (!LuaCallArgumentShapes.hasStableArgumentList(call)) return null

    val snapshot = regions.snapshot
    val view = snapshot.argumentView(argument) ?: return null
    if (!view.allScopes { !it.isScript && it.root != DomainRoot.Unknown }) return null
    val region = snapshot.fileScope.regionAt(textOffset)
    if (region.rangeStartOffset != textOffset || region.evidenceSource != DomainEvidenceSource.PARSED) return null
    val kind = region.configurationScopeKind ?: return null
    return argument.takeIf { name.isNotEmpty() || kind.acceptsEmptyName(view) }
}

// Xmake 3.1.2 loads these empty names. A global empty target fails during project.targets().
private fun ConfigurationScopeKind.acceptsEmptyName(view: ApiLookupView): Boolean =
    when (this) {
        ConfigurationScopeKind.OPTION, ConfigurationScopeKind.RULE, ConfigurationScopeKind.PACKAGE -> true
        ConfigurationScopeKind.TARGET -> view.allScopes { it.isNamespaceRoot }
        else -> false
    }
