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
import io.xmake.lang.xmake.analysis.description.project.ProjectDeclarationIndex.ReferenceOccurrence
import io.xmake.lang.xmake.analysis.description.project.ProjectDeclarationIndex.ScopedReference
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationSite
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.scopesFor
import io.xmake.lang.xmake.description.scope.XMakeDeclaredNameArguments
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull

internal object DeclarationIndexer {

    private val declarationKeywords: Set<String> = setOf("target", "option", "rule", "package")
    val referenceApis: Set<String> get() = XMakeDeclaredNameArguments.apis

    fun build(loads: List<DescriptionLoadEvent>): ProjectDeclarationIndex {
        ProgressManager.checkCanceled()
        val declarations = mutableListOf<DeclarationSite>()
        val references = mutableListOf<PendingReference>()

        val contexts = mutableMapOf<DescriptionLoadEvent, LoadContext>()
        // Keep the first declaration in load order, even when an include interrupts its parent.
        for (load in loads) {
            ProgressManager.checkCanceled()
            if (load.skippedByCycle) continue
            val include = load.includedBy
            val inherited = if (include == null) emptyList() else {
                contexts[include.parent]?.namespaceAt(include.call) ?: continue
            }
            val context = LoadContext(load, inherited)
            contexts[load] = context
            for (call in load.builtinCallsInPreorder) {
                ProgressManager.checkCanceled()
                if (!call.isValid) continue
                val callee = call.calleeName ?: continue
                when (callee) {
                    in declarationKeywords -> context.declarationSite(call, callee)?.let { declarations += it }
                    in referenceApis -> references += context.pendingReferences(call)
                }
            }
        }

        return ProjectDeclarationIndex(loads, declarations, references)
    }

    private class LoadContext(val load: DescriptionLoadEvent, val inherited: List<String>) {
        private val scopes by lazy(LazyThreadSafetyMode.NONE) { load.file.psi.scopesFor(load.bindings) }

        fun viewAt(call: LuaFunctionCall): ApiLookupView = scopes.regionAt(call.textRange.startOffset).lookupView

        fun namespaceAt(call: LuaFunctionCall): List<String>? =
            declarationNamespace(viewAt(call))?.let { inherited + it }
    }

    private fun LoadContext.declarationSite(call: LuaFunctionCall, kind: String): DeclarationSite? {
        val string = exactFirstStringArgument(call) ?: return null
        val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return null
        val namespace = namespaceAt(call) ?: return null
        val name = qualifiedNameOrNull(content) ?: return null
        val key = name.declarationKey(kind, namespace)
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
        val namespace = declarationNamespace(LookupContext.at(call)) ?: return null
        val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return null
        val name = qualifiedNameOrNull(content) ?: return null
        return name.declarationKey(call.calleeName ?: return null, namespace)
    }

    private fun declarationNamespace(view: ApiLookupView): List<String>? {
        if (!view.allScopes { (it.isDescription || it.isConfiguration) && it.root == view.primary.root }) return null
        return view.primary.root.localNamespacePath()
    }

    internal fun declarationCallOf(string: LuaString): LuaFunctionCall? {
        if (LuaStaticStringLiterals.exactUnescapedStaticContentRange(string) == null) return null
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java, false) ?: return null
        if (call.calleeName !in declarationKeywords) return null
        if (!call.isXMakeCallCandidate() || DescriptionModel.isAlwaysShadowed(call)) return null
        return call.takeIf { exactFirstStringArgument(it) === string }
    }

    private fun LoadContext.pendingReferences(call: LuaFunctionCall): List<PendingReference> {
        val scopes = referenceScopes(call, inherited, viewAt(call)) ?: return emptyList()
        return referenceStringsOf(call).mapNotNull { string ->
            val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return@mapNotNull null
            PendingReference(load, string, scopes.map { it.lookup(content) })
        }
    }

    internal class PendingReference(
        private val load: DescriptionLoadEvent,
        private val string: LuaString,
        private val lookups: List<NameLookup>,
    ) {
        fun resolve(keys: Set<DeclarationKey>): ReferenceOccurrence {
            val alternatives = lookups.map { lookup -> ScopedReference(lookup, lookup.resolveIn(keys)) }
            return ReferenceOccurrence(string, load, alternatives)
        }
    }

    /** A file outside the load trace has no inherited namespace. */
    internal fun localLookupsFor(string: LuaString): List<NameLookup>? {
        if (DescriptionGlobals.isDefinitelyNotExecuted(string)) return null
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java, false) ?: return null
        if (call.calleeName !in referenceApis) return null
        if (!call.isXMakeCallCandidate() || DescriptionModel.isAlwaysShadowed(call)) return null
        val scopes = referenceScopes(call, emptyList(), LookupContext.at(call)) ?: return null
        if (referenceStringsOf(call).none { it === string }) return null
        val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return null
        return scopes.map { it.lookup(content) }
    }

    private data class ReferenceScope(val kind: String, val namespacePath: List<String>) {
        fun lookup(content: String) = NameLookup(kind, namespacePath, content)
    }

    /** A single unknown caller prevents a reliable interpretation of the argument. */
    private fun referenceScopes(
        call: LuaFunctionCall,
        inherited: List<String>,
        view: ApiLookupView,
    ): List<ReferenceScope>? {
        val calleeName = call.calleeName ?: return null
        if (DescriptionGlobals.isDefinitelyNotExecuted(call)) return null

        if (!view.allScopes { it.isDescription || it.isConfiguration }) return null

        return view.possibleScopes.map { scope ->
            val scopeKind = scope.descriptionApiScopeKind?.toDescriptionKeywordOrNull()
            val kind = XMakeDeclaredNameArguments.entryKeywordOf(calleeName, scopeKind) ?: return null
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
