package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import java.util.concurrent.ConcurrentHashMap

/** The values the project's description files already pass to an argument. */
internal object UsedArgumentValues {

    private val KEY = Key.create<CachedValue<ArgumentValueCache>>("xmake.used.argument.values")

    /** Distinct strings in encounter order, including all values from [ordinal] for a variadic parameter. */
    fun collect(place: PsiElement, apiName: String, scopeName: String?, ordinal: Int): List<String> {
        val file = place.storedFileOrNull() ?: return emptyList()
        if (file.project.isDisposed) return emptyList()
        val cache = CachedValuesManager.getCachedValue(file, KEY) {
            CachedValueProvider.Result.create(
                ArgumentValueCache(),
                PsiModificationTracker.MODIFICATION_COUNT,
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                file.project.xmakeAnalysis.catalog.apiModificationTracker,
            )
        }
        return cache.valuesFor(file, apiName, scopeName, ordinal)
    }

    // Each argument position needs at most one project scan per cache entry.
    private class ArgumentValueCache {

        private val valuesByArgument = ConcurrentHashMap<ArgumentPosition, List<String>>()

        fun valuesFor(place: PsiElement, apiName: String, scopeName: String?, ordinal: Int): List<String> =
            valuesByArgument.computeIfAbsent(ArgumentPosition(apiName, scopeName, ordinal)) { it.collect(place) }
    }

    private data class ArgumentPosition(val apiName: String, val scopeName: String?, val ordinal: Int) {
        fun collect(place: PsiElement): List<String> {
            val parameter = ApiSignatures.documentedParameterAt(apiName, scopeName, ordinal)
            val takesTheRest = parameter?.takesTheRest == true
            val values = linkedSetOf<String>()
            val model = DescriptionModel.forPlace(place) ?: return emptyList()
            for (source in model.files) {
                val bindings = model.bindingsFor(source.psi)
                for (call in PsiTreeUtil.findChildrenOfType(source.psi, LuaFunctionCall::class.java)) {
                    collectFrom(call, bindings, takesTheRest, values)
                }
            }
            return values.toList()
        }

        private fun collectFrom(
            call: LuaFunctionCall,
            bindings: DescriptionBindings,
            takesTheRest: Boolean,
            values: MutableSet<String>,
        ) {
            val args = call.firstArgumentList ?: return
            val instance = InstancePropertyCall.at(args)
            val name = if (instance == null) args.calledFunction?.name else instance.propertyApiName(args)
            if (name != apiName) return
            if (instance == null && !bindings.isUnshadowedCandidate(call)) return
            if (!matchesScope(call, instance)) return

            // target:set("kind", value) and set_kind(value) share API ordinal zero.
            val arguments = args.arguments
            val offset = if (instance == null) 0 else 1
            val last = if (takesTheRest) arguments.lastIndex - offset else ordinal
            for (index in ordinal..last) {
                val argument = arguments.getOrNull(offset + index) ?: continue
                LuaStaticStringLiterals.exactUnescapedStaticContentText(argument)?.let(values::add)
            }
        }

        private fun matchesScope(call: LuaFunctionCall, instance: InstancePropertyCall?): Boolean {
            val wanted = scopeName ?: return true
            return LookupContext.at(call).anyScope { scope ->
                (scope.isScript && instance != null) || scope.descriptionApiScopeKind?.toDescriptionKeywordOrNull() == wanted
            }
        }
    }
}
