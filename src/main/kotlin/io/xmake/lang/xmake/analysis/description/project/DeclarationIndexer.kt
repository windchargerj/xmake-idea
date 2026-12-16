package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.isUnreachable
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.description.project.ProjectDeclarationIndex.ReferenceOccurrence
import io.xmake.lang.xmake.analysis.description.project.ProjectDeclarationIndex.ScopedReference
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationSite
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.XMakePsiDomainInterpreter
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.description.scope.XMakeDeclaredNameArguments
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword

internal object DeclarationIndexer {

    private val declarationKeywords: Set<String> = setOf("target", "option", "rule", "package")
    val referenceApis: Set<String> get() = XMakeDeclaredNameArguments.apis

    fun build(loads: List<FileLoad>): ProjectDeclarationIndex {
        ProgressManager.checkCanceled()
        val declarations = mutableListOf<DeclarationSite>()
        val uncertainDeclarations = mutableSetOf<LuaString>()
        val references = mutableListOf<PendingReference>()

        val scopes = ExecutionScopes()
        // Keep every occurrence, including repeated executions of the same PSI in one load.
        val occurrences = loads.asSequence()
            .filterNot { it.skippedByCycle }
            .flatMap { it.builtinCallsInPreorder }
        for (occurrence in occurrences) {
            ProgressManager.checkCanceled()
            val load = occurrence.definingLoad
            val call = occurrence.site
            if (!call.isValid) continue
            when (val api = call.calleeName ?: continue) {
                in declarationKeywords -> {
                    val string = exactFirstStringArgument(call) ?: continue
                    val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: continue
                    val key = scopes.viewAt(occurrence)?.let { declarationKey(api, content, it) }
                    if (key == null) uncertainDeclarations += string
                    else declarations += DeclarationSite(key, string, load.virtualFile, content, load)
                }
                in referenceApis -> {
                    val view = scopes.viewAt(occurrence)
                    for (string in referenceStringsOf(call, api)) {
                        val lookups = view?.let { referenceLookups(api, string, it) }.orEmpty()
                        references += PendingReference(load, string, lookups)
                    }
                }
            }
        }

        return ProjectDeclarationIndex(loads, declarations, references, uncertainDeclarations)
    }

    private class ExecutionScopes {
        private data class Projection(val block: LuaBlock, val bindings: DescriptionBindings, val entry: ApiLookupView)

        private val byInvocation = mutableMapOf<BlockInvocation, Map<LuaFunctionCall, ApiLookupView>>()
        private val projections = mutableMapOf<Projection, Map<LuaFunctionCall, ApiLookupView>>()

        fun viewAt(occurrence: CallOccurrence): ApiLookupView? {
            val invocation = occurrence.invocation
            val views = byInvocation.getOrPut(invocation) { project(invocation) }
            return views[occurrence.site]
        }

        // Follow the exact call that started this execution. A helper inherits the caller's
        // full scope. An include starts a new description in the caller's namespace.
        private fun project(invocation: BlockInvocation): Map<LuaFunctionCall, ApiLookupView> {
            val entry = when (val origin = invocation.entry) {
                InvocationEntry.RootFile -> ApiLookupView.DESCRIPTION_GLOBAL_ROOT
                is InvocationEntry.Function -> viewAt(origin.caller)
                is InvocationEntry.IncludedFile -> viewAt(origin.include)?.includedFileEntry()
            } ?: return emptyMap()

            // The same block may be run repeatedly. Reuse a walk only when both the entry
            // and the Lua bindings observed during that execution match.
            val key = Projection(invocation.block, invocation.bindings, entry)
            return projections.getOrPut(key) {
                XMakePsiDomainInterpreter.projectExecution(invocation.block, invocation.bindings, entry)
            }
        }

        private fun ApiLookupView.includedFileEntry(): ApiLookupView? {
            val roots = possibleScopes.map { ExecutionScope.Description(it.root) }.distinct()
            return when (roots.size) {
                0 -> null
                1 -> ApiLookupView.Direct(roots.single())
                else -> ApiLookupView.Branches(roots)
            }
        }
    }

    /** A declaration extends its enclosing namespace. All paths must name one object. */
    private fun declarationKey(kind: String, content: String, view: ApiLookupView): DeclarationKey? {
        val name = qualifiedNameOrNull(content) ?: return null
        return view.possibleScopes.commonTarget { scope ->
            val namespace = scope.declarationNamespace() ?: return null
            name.declarationKey(kind, namespace)
        }
    }

    private fun ExecutionScope.declarationNamespace(): List<String>? = when (this) {
        is ExecutionScope.Description, is ExecutionScope.Configuration -> root.localNamespacePath()
        is ExecutionScope.Script, ExecutionScope.Unknown -> null
    }

    internal fun localDeclarationKeyFor(string: LuaString): DeclarationKey? {
        val call = declarationCallOf(string) ?: return null
        val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return null
        return declarationKey(call.calleeName ?: return null, content, LookupContext.at(call))
    }

    internal fun declarationCallOf(string: LuaString): LuaFunctionCall? {
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java, false) ?: return null
        if (call.calleeName !in declarationKeywords || exactFirstStringArgument(call) !== string) return null
        if (call.isUnreachable() || !DescriptionModel.mayCallXMakeBuiltin(call)) return null
        return call
    }

    internal class PendingReference(
        private val load: FileLoad,
        private val string: LuaString,
        private val lookups: List<NameLookup>,
    ) {
        fun resolve(keys: Set<DeclarationKey>): ReferenceOccurrence {
            val alternatives = lookups.map { lookup -> ScopedReference(lookup, lookup.resolveIn(keys)) }
            return ReferenceOccurrence(string, load, alternatives)
        }
    }

    /** An untraced reference can still be visible in the editor, e.g. in a possible branch. */
    internal fun localLookupsFor(string: LuaString): List<NameLookup>? {
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java, false) ?: return null
        val api = call.calleeName ?: return null
        if (api !in referenceApis || referenceStringsOf(call, api).none { it === string }) return null
        if (call.isUnreachable() || !DescriptionModel.mayCallXMakeBuiltin(call)) return null
        return referenceLookups(api, string, LookupContext.at(call)).ifEmpty { null }
    }

    // A fixed API such as add_options names options even when the current kind is unknown.
    // add_deps follows every possible configuration kind, including a join within one call.
    private fun referenceLookups(api: String, string: LuaString, view: ApiLookupView): List<NameLookup> {
        val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return emptyList()
        val lookups = mutableSetOf<NameLookup>()
        for (scope in view.possibleScopes) {
            val namespace = scope.declarationNamespace() ?: return emptyList()
            val kinds = if (scope is ExecutionScope.Configuration && scope.possibleKinds.isNotEmpty()) {
                scope.possibleKinds
            } else {
                listOf(scope.descriptionApiScopeKind)
            }
            for (kind in kinds) {
                val keyword = XMakeDeclaredNameArguments.entryKeywordOf(api, kind?.toDescriptionKeyword())
                    ?: return emptyList()
                lookups += NameLookup(keyword, namespace, content)
            }
        }
        return lookups.toList()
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

    private fun referenceStringsOf(call: LuaFunctionCall, api: String): List<LuaString> = buildList {
        for ((index, argument) in call.arguments.withIndex()) {
            if (!XMakeDeclaredNameArguments.isTopLevelNameAt(api, index) &&
                !XMakeDeclaredNameArguments.isArrayNameAt(api, index)
            ) continue

            val direct = exactUnescapedString(argument)
            if (direct != null) {
                add(direct)
                continue
            }
            // Only positional strings name objects. Keyed fields hold configuration.
            val table = LuaStaticTableConstructors.table(argument) ?: continue
            addAll(LuaStaticTableConstructors.positionalStringExpressions(table).orEmpty())
        }
    }
}
