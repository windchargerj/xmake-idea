package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.analysis.calls.LuaCallChainDetector
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.project.ProjectModules
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.member.XMakeMemberCallResolver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile

internal class IdentifierResolution(
    private val identifier: LuaIdentifier,
    private val context: ApiLookupView
) {
    private val catalog: ProjectApiCatalog
    private val modules: ProjectModules

    init {
        val analysis = identifier.project.xmakeAnalysis
        catalog = analysis.catalog
        modules = analysis.modules
    }

    // One resolver serves one identifier within a read action, including navigation to its declaration.
    val visibleSymbol by lazy(LazyThreadSafetyMode.NONE) { VisibleSymbolResolver.resolve(identifier, context) }
    private val chain by lazy(LazyThreadSafetyMode.NONE) { LuaCallChainDetector.resolve(identifier) }
    val memberCall by lazy(LazyThreadSafetyMode.NONE) { chain?.qualifiedMemberCall(identifier, context) }

    val isNestedCallQualifier: Boolean
        get() = chain?.let { it.targetIdentifier !== identifier } == true

    val directMember by lazy(LazyThreadSafetyMode.NONE) {
        val call = memberCall ?: return@lazy XMakeMemberCallResolver.resolveDirect(identifier, context)
        val receiver = call.receiverSymbol?.value ?: return@lazy null
        if ('.' in call.receiverPath && receiver.importedModule == null) return@lazy null
        XMakeMemberCallResolver.resolveMemberCall(identifier, receiver, call.receiverPath, call.memberSeparator, context)
    }

    fun resolveMember(): ApiResolutionResult {
        val call = memberCall ?: return ApiResolutionResult.NotFound
        directMember?.let { return it.result }
        val selector = identifier.visibleModuleFunctionSelector(call, context) ?: return ApiResolutionResult.NotFound
        return catalog.resolveQualifiedSelector(selector, context)
    }

    fun resolve(): ApiResolutionResult {
        if (memberCall != null) return resolveMember()
        val symbol = visibleSymbol as? VisibleSymbol.Api ?: return ApiResolutionResult.NotFound
        return ApiResolutionResult.Resolved(symbol.api)
    }

    fun isUnresolvedCall(): Boolean {
        if (!LuaIdentifierRoles.isFunctionCall(identifier)) return false
        if (visibleSymbol is VisibleSymbol.LuaBinding) return false
        if (resolve() is ApiResolutionResult.Resolved) return false

        val access = LuaMemberAccessDetector.findDirectMemberAccess(identifier) ?: return true
        val receiver = memberCall?.receiverSymbol?.inferredType ?: IdentifierTypeInference.inferType(access.receiver, context)
        return when (receiver) {
            null, XMakeType.Unknown -> isUnknownVisibleModuleFunction()
            is XMakeType.Module -> !receiver.hasUnknownMembers
            else -> true
        }
    }

    private fun isUnknownVisibleModuleFunction(): Boolean {
        val file = identifier.containingFile as? XMakeFile ?: return false
        val call = memberCall ?: return false
        if (call.receiverSymbol is VisibleSymbol.LuaBinding) return false
        val receiverType = call.receiverSymbol?.inferredType
        if (receiverType is XMakeType.Module && receiverType.hasUnknownMembers) return false

        return call.receiverPath
            .split('.')
            .runningFold("") { prefix, segment ->
                if (prefix.isEmpty()) segment else "$prefix.$segment"
            }
            .drop(1)
            .any { prefix -> modules.isVisible(prefix, context, file, identifier) }
    }

    fun isUnresolvedNestedQualifier(): Boolean {
        // Only the root of a.b.c() is a variable reference.
        if (chain?.identifiers?.first() !== identifier) return false
        if (hasVisibleLuaOrSyntheticDeclaration()) return false
        val file = identifier.containingFile as? XMakeFile ?: return false
        if (IdentifierTypeInference.inferType(identifier, context) != null) return false
        return !modules.isVisiblePath(identifier.text, context, file, identifier)
    }

    private fun hasVisibleLuaOrSyntheticDeclaration(): Boolean = when (visibleSymbol) {
        is VisibleSymbol.LuaBinding, is VisibleSymbol.ImportedModule, is VisibleSymbol.InheritedApi -> true
        else -> false
    }
}
