package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.calls.LuaCallChainDetector
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.ImportedMemberCall
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.project.ProjectImports
import io.xmake.lang.xmake.analysis.project.ProjectModules
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.member.XMakeMemberCallResolver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

internal class IdentifierResolution(
    private val identifier: LuaIdentifier,
    private val context: ApiLookupView
) {
    private val catalog: ProjectApiCatalog
    private val imports: ProjectImports
    private val modules: ProjectModules

    init {
        val analysis = identifier.project.xmakeAnalysis
        catalog = analysis.catalog
        imports = analysis.imports
        modules = analysis.modules
    }

    // One resolver serves one identifier within a read action, including navigation to its declaration.
    val visibleSymbol by lazy(LazyThreadSafetyMode.NONE) { VisibleSymbolResolver.resolve(identifier, context) }
    private val chain by lazy(LazyThreadSafetyMode.NONE) { LuaCallChainDetector.resolve(identifier) }
    val memberCall by lazy(LazyThreadSafetyMode.NONE) { chain?.qualifiedMemberCall(identifier, context) }

    val isNestedCallQualifier: Boolean
        get() = chain?.let { it.targetIdentifier !== identifier } == true

    val directMember by lazy(LazyThreadSafetyMode.NONE) {
        XMakeMemberCallResolver.resolveDirect(identifier, context)
    }

    @RequiresReadLock
    fun qualifiedApiSelector(): QualifiedApiSelector? {
        val call = memberCall ?: return null
        return directMember?.selector ?: identifier.visibleModuleFunctionSelector(call, context)
    }

    fun resolve(): ApiResolutionResult {
        if (memberCall == null) {
            val symbol = visibleSymbol as? VisibleSymbol.Api ?: return ApiResolutionResult.NotFound
            return ApiResolutionResult.Resolved(symbol.api)
        }
        qualifiedApiSelector()?.let { selector ->
            val result = catalog.resolveQualifiedSelector(selector, context)
            if (result is ApiResolutionResult.Resolved) return result
        }
        return resolveImportedMember() ?: ApiResolutionResult.NotFound
    }

    fun isUnresolvedCall(): Boolean {
        if (!LuaIdentifierRoles.isFunctionCall(identifier)) return false
        if (visibleSymbol is VisibleSymbol.LuaBinding) return false
        if (resolve() is ApiResolutionResult.Resolved) return false

        val access = LuaMemberAccessDetector.findDirectMemberAccess(identifier) ?: return true
        return when (val receiver = IdentifierTypeInference.inferType(access.receiver, context)) {
            null, XMakeType.Unknown -> isUnknownVisibleModuleFunction()
            is XMakeType.Module -> !receiver.hasUnknownMembers
            else -> true
        }
    }

    private fun resolveImportedMember(): ApiResolutionResult? {
        if (!context.hasScriptScope) return null
        val call = memberCall ?: return null
        val file = identifier.containingFile as? XMakeFile ?: return null
        val member = ImportedMemberCall(
            file = file,
            receiverPath = call.receiverPath,
            memberName = call.memberName,
            context = context,
            place = identifier,
        )

        val receiverBinding = call.receiverSymbol as? VisibleSymbol.LuaBinding
        if (receiverBinding != null) {
            return imports.resolveReturnCaptureImportedMember(member, returnCaptureDeclaration = receiverBinding.declaration)
        }

        if (call.memberSeparator != "." &&
            IdentifierTypeInference.inferType(call.receiver, context) is XMakeType.Module
        ) {
            return null
        }
        imports.resolveImportedReceiverMember(member)?.let { return it }

        val suffix = call.receiverPath.substringAfter('.', "")
        val syntheticModulePath = (call.receiverSymbol as? VisibleSymbol.ImportedModule)?.let { module ->
            if (suffix.isEmpty()) module.modulePath.value else "${module.modulePath}.$suffix"
        }
        val visibleModulePath = syntheticModulePath
            ?: modules.resolvePath(call.receiverPath, context, file, identifier)
            ?: return null

        return catalog.resolveQualifiedSelector(
            QualifiedApiSelector.ModuleFunction(
                modulePath = ModulePath(visibleModulePath),
                functionName = call.memberName
            ),
            context
        )
    }

    @RequiresReadLock
    fun findImportedMemberDeclaration(): PsiElement? {
        if (!context.hasScriptScope) return null
        val file = identifier.containingFile as? XMakeFile ?: return null
        val call = memberCall ?: return null
        val receiver = call.receiverSymbol
        if (receiver is VisibleSymbol.LuaBinding) {
            return imports.findReturnCaptureMemberDeclarationElement(
                file = file,
                returnCaptureDeclaration = receiver.declaration,
                receiverPath = call.receiverPath,
                memberName = call.memberName,
                place = identifier
            )
        }
        return imports.findImportedReceiverMemberDeclarationElement(
            file = file,
            receiverName = call.receiverPath.substringBefore('.'),
            receiverPath = call.receiverPath,
            memberName = call.memberName,
            place = identifier
        )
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
