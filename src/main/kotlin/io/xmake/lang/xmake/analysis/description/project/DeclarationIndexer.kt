package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.analysis.description.project.ProjectDeclarationIndex.ReferenceOccurrence
import io.xmake.lang.xmake.analysis.description.project.ProjectDeclarationIndex.ScopedReference
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationSite
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.description.scope.XMakeDeclaredNameArguments

internal object DeclarationIndexer {

    val declarationKeywords: Set<String> = setOf("target", "option", "rule", "package")
    val referenceApis: Set<String> get() = XMakeDeclaredNameArguments.apis

    fun referencedKind(calleeName: String, scopeKind: String?): String? =
        XMakeDeclaredNameArguments.entryKeywordOf(calleeName, scopeKind)

    fun build(trace: DescriptionExecutionTrace): ProjectDeclarationIndex {
        val callsByLoad = trace.executedCalls.groupBy { it.load }
        val declarations = mutableListOf<DeclarationSite>()
        val references = mutableListOf<PendingReference>()

        // Keep the first declaration in load order, even when an include interrupts its parent.
        for (load in trace.loads) {
            ProgressManager.checkCanceled()
            val inherited = load.namespacePath ?: continue
            for (event in callsByLoad[load].orEmpty()) {
                ProgressManager.checkCanceled()
                val call = event.call
                if (!call.isValid || !call.isXMakeCallCandidate()) continue
                val callee = call.calleeName ?: continue
                when (callee) {
                    in declarationKeywords -> declarationSite(call, callee, load, inherited)?.let { declarations += it }
                    in referenceApis -> references += pendingReferences(call, load, inherited)
                }
            }
        }

        // Dependencies can refer to declarations in any later load.
        val byKey = declarations.firstDeclarationByKey()
        return ProjectDeclarationIndex(trace.loads, declarations, references.map { it.resolve(byKey) })
    }

    private fun declarationSite(
        call: LuaFunctionCall,
        kind: String,
        load: DescriptionLoadEvent,
        inherited: List<String>,
    ): DeclarationSite? {
        val string = exactFirstStringArgument(call) ?: return null
        val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return null
        val namespace = declarationNamespace(call) ?: return null
        val name = qualifiedNameOrNull(content) ?: return null
        val key = DeclarationKey(kind, inherited + namespace + name.namespaceSegments, name.shortName)
        return DeclarationSite(
            key = key,
            string = string,
            source = load.virtualFile,
            content = content,
            load = load,
        )
    }

    internal fun localDeclarationKeyFor(string: LuaString): DeclarationKey? {
        if (DescriptionGlobals.isDefinitelyNotExecuted(string)) return null
        val call = declarationCallOf(string) ?: return null
        if (DescriptionGlobals.isDefinitelyNotExecuted(call)) return null
        val namespace = declarationNamespace(call) ?: return null
        val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return null
        val name = qualifiedNameOrNull(content) ?: return null
        return DeclarationKey(call.calleeName ?: return null, namespace + name.namespaceSegments, name.shortName)
    }

    private fun declarationNamespace(call: LuaFunctionCall): List<String>? {
        val state = call.domainState()
        if (state.domain != DomainKind.DESCRIPTION && state.domain != DomainKind.CONFIGURATION) return null
        return state.root.localNamespacePath()
    }

    internal fun declarationCallOf(string: LuaString): LuaFunctionCall? {
        if (LuaStaticStringLiterals.exactUnescapedStaticContentRange(string) == null) return null
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java, false) ?: return null
        if (!call.isXMakeCallCandidate()) return null
        if (call.calleeName !in declarationKeywords) return null
        return call.takeIf { exactFirstStringArgument(it) === string }
    }

    private fun pendingReferences(
        call: LuaFunctionCall,
        load: DescriptionLoadEvent,
        inherited: List<String>,
    ): List<PendingReference> {
        val scopes = referenceScopes(call, inherited) ?: return emptyList()
        return referenceStringsOf(call).mapNotNull { string ->
            val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return@mapNotNull null
            PendingReference(load, string, scopes.map { it.lookup(content) })
        }
    }

    private class PendingReference(
        val load: DescriptionLoadEvent,
        val string: LuaString,
        val lookups: List<NameLookup>,
    ) {
        fun resolve(declarations: Map<DeclarationKey, DeclarationSite>): ReferenceOccurrence {
            val alternatives = lookups.map { lookup ->
                ScopedReference(
                    kind = lookup.kind,
                    namespacePath = lookup.namespacePath,
                    content = lookup.content,
                    string = string,
                    source = load.virtualFile,
                    load = load,
                    resolvedSite = lookup.resolveIn(declarations.keys)?.let(declarations::get),
                )
            }
            val target = alternatives.commonTarget { it.resolvedKey }
            return ReferenceOccurrence(
                string = string,
                source = load.virtualFile,
                load = load,
                alternatives = alternatives,
                resolvedSite = target?.let(declarations::get),
            )
        }
    }

    /** A file outside the load trace has no inherited namespace. */
    internal fun localLookupsFor(string: LuaString): List<NameLookup>? {
        if (DescriptionGlobals.isDefinitelyNotExecuted(string)) return null
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java, false) ?: return null
        val scopes = referenceScopes(call, emptyList()) ?: return null
        if (referenceStringsOf(call).none { it === string }) return null
        val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return null
        return scopes.map { it.lookup(content) }
    }

    private data class ReferenceScope(val kind: String, val namespacePath: List<String>) {
        fun lookup(content: String) = NameLookup(kind, namespacePath, content)
    }

    /** A single unknown caller prevents a reliable interpretation of the argument. */
    private fun referenceScopes(call: LuaFunctionCall, inherited: List<String>): List<ReferenceScope>? {
        val calleeName = call.calleeName ?: return null
        if (calleeName !in referenceApis) return null
        if (!call.isXMakeCallCandidate()) return null
        if (DescriptionGlobals.isDefinitelyNotExecuted(call)) return null

        val view = LookupContext.at(call)
        if (view.callersUnknown) return null

        return view.scopes().map { scope ->
            if (!scope.isDescription && !scope.isConfiguration) return null
            val scopeKind = scope.descriptionApiScopeKind?.toDescriptionKeywordOrNull()
            val kind = referencedKind(calleeName, scopeKind) ?: return null
            val local = scope.root.localNamespacePath() ?: return null
            ReferenceScope(kind, inherited + local)
        }.distinct()
    }

    private fun exactFirstStringArgument(call: LuaFunctionCall): LuaString? =
        call.arguments.firstOrNull()?.let(::exactUnescapedString)

    /** The direct unescaped string represented by [element], without unwrapping calls or
     *  parenthesized expressions. */
    private fun exactUnescapedString(element: PsiElement): LuaString? {
        if (LuaStaticStringLiterals.exactUnescapedStaticContentRange(element) == null) return null
        return when (element) {
            is LuaString -> element
            else -> PsiTreeUtil.findChildOfType(element, LuaString::class.java)
                ?.takeIf { element.text.trim() == it.text }
        }
    }

    private fun isReferenceArgumentPosition(calleeName: String, index: Int): Boolean =
        XMakeDeclaredNameArguments.isTopLevelNameAt(calleeName, index) ||
            XMakeDeclaredNameArguments.isArrayNameAt(calleeName, index)

    private fun referenceStringsOf(call: LuaFunctionCall): List<LuaString> {
        val calleeName = call.calleeName ?: return emptyList()
        if (calleeName !in referenceApis) return emptyList()
        val strings = mutableListOf<LuaString>()
        for ((index, argument) in call.arguments.withIndex()) {
            if (!isReferenceArgumentPosition(calleeName, index)) continue
            if (DescriptionGlobals.isDefinitelyNotExecuted(argument)) continue

            val direct = exactUnescapedString(argument)
            if (direct != null) {
                strings += direct
                continue
            }

            val table = LuaStaticTableConstructors.table(argument) ?: continue
            strings += directArrayStringsOf(table)
        }
        return strings
    }

    /** Direct string elements in the array part of [table]. Keyed fields and strings nested
     *  under keyed or nested tables are configuration, not names. */
    private fun directArrayStringsOf(table: LuaTableConstructor): List<LuaString> =
        LuaStaticTableConstructors.positionalStringExpressions(table) ?: emptyList()
}

/** A name as written, the kind expected by the API and the namespace of one caller. */
internal data class NameLookup(
    val kind: String,
    val namespacePath: List<String>,
    val content: String,
) {
    fun resolveIn(keys: Set<DeclarationKey>): DeclarationKey? =
        resolveDeclarationKey(kind, namespacePath, content, keys)
}
