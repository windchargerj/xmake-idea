package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import java.util.concurrent.ConcurrentHashMap

/** The values the project's description files already pass to an argument. */
internal object XMakeUsedArgumentValues {

    private val KEY = Key.create<CachedValue<DescriptionArguments>>("xmake.used.argument.values")

    /** Distinct strings in encounter order, including all values from [ordinal] for a variadic parameter. */
    fun collect(place: PsiElement, apiName: String, scopeName: String?, ordinal: Int): List<String> {
        val file = place.storedFileOrNull() ?: return emptyList()
        if (file.project.isDisposed) return emptyList()
        val arguments = CachedValuesManager.getCachedValue(file, KEY) {
            CachedValueProvider.Result.create(
                DescriptionArguments(),
                PsiModificationTracker.MODIFICATION_COUNT,
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                file.project.xmakeApi.apiModificationTracker,
            )
        }
        return arguments.valuesFor(file, apiName, scopeName, ordinal)
    }

    // Each argument position needs at most one project scan per cache entry.
    private class DescriptionArguments {

        private val valuesByArgumentKey = ConcurrentHashMap<ArgumentKey, List<String>>()

        fun valuesFor(place: PsiElement, apiName: String, scopeName: String?, ordinal: Int): List<String> =
            valuesByArgumentKey.computeIfAbsent(ArgumentKey(apiName, scopeName, ordinal)) { it.collect(place) }
    }

    private data class ArgumentKey(val apiName: String, val scopeName: String?, val ordinal: Int) {
        fun collect(place: PsiElement): List<String> {
            val parameter = XMakeApiSignatures.documentedParameterAt(apiName, scopeName, ordinal)
            val takesTheRest = parameter?.takesTheRest == true
            val values = linkedSetOf<String>()
            XMakeDeclarations.visitDescriptionFiles(place) { _, file ->
                for (call in PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)) {
                    collectFrom(call, takesTheRest, values)
                }
                false
            }
            return values.toList()
        }

        private fun collectFrom(call: LuaFunctionCall, takesTheRest: Boolean, values: MutableSet<String>) {
            val args = PsiTreeUtil.findChildOfType(call, LuaArgs::class.java) ?: return
            val instance = InstancePropertyCall.at(args)
            val name = if (instance == null) call.calleeName else instance.propertyApiName(args)
            if (name != apiName || !matchesScopeOf(call)) return

            // target:set("kind", value) and set_kind(value) share API ordinal zero.
            val arguments = args.arguments
            val offset = if (instance == null) 0 else 1
            val last = if (takesTheRest) arguments.lastIndex - offset else ordinal
            for (index in ordinal..last) {
                val argument = arguments.getOrNull(offset + index) ?: continue
                LuaStaticStringLiterals.exactUnescapedStaticContentText(argument)?.let(values::add)
            }
        }

        private fun matchesScopeOf(call: LuaFunctionCall): Boolean {
            val wanted = scopeName ?: return true
            return LookupContext.at(call).anyScope { scope ->
                scope.isScript || scope.descriptionApiScopeKind?.toDescriptionKeywordOrNull() == wanted
            }
        }
    }
}
