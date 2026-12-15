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
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclaredNames
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import java.util.concurrent.ConcurrentHashMap

/** The values the project's description files already pass to an argument. */
internal object XMakeUsedArgumentValues {

    private val KEY = Key.create<CachedValue<DescriptionArguments>>("xmake.used.argument.values")

    /** The values the project's description files already pass to the API [apiName] for the
     *  argument at [ordinal], in the order they are written. A parameter that takes the rest
     *  (`set_languages("c", "c++")`) counts every string from [ordinal] on. */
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

    /** The arguments the description files of one cached entry pass to their APIs, by API, the
     *  scope the call is written in and the argument's position. One question is walked once;
     *  the entry lives until the description, its PSI or the API catalog changes. */
    private class DescriptionArguments {

        private val valuesByQuestion = ConcurrentHashMap<Question, List<String>>()

        fun valuesFor(place: PsiElement, apiName: String, scopeName: String?, ordinal: Int): List<String> =
            valuesByQuestion.computeIfAbsent(Question(apiName, scopeName, ordinal)) { collect(place, it) }

        private fun collect(place: PsiElement, question: Question): List<String> {
            val takesTheRest = XMakeApiSignatures.parameters(question.apiName, question.scopeName, null)
                ?.let { XMakeApiSignatures.parameterAt(it, question.ordinal)?.takesTheRest } == true
            val values = ArrayList<String>()
            XMakeDeclaredNames.visitDescriptionFiles(place) { _, file ->
                for (call in PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)) {
                    if (!question.matchesScopeOf(call)) continue
                    val args = PsiTreeUtil.findChildOfType(call, LuaArgs::class.java) ?: continue
                    val instanceCall = InstancePropertyCall.at(args)
                    val name = if (instanceCall != null) instanceCall.propertyApiName(args) else call.calleeName
                    if (name != question.apiName) continue
                    val arguments = args.arguments.toList()
                    val first = if (instanceCall == null) 0 else 1
                    val indexes = if (takesTheRest) question.ordinal until arguments.size - first else listOf(question.ordinal)
                    for (index in indexes) {
                        arguments.getOrNull(first + index)
                            ?.let(LuaStaticStringLiterals::exactUnescapedStaticContentText)
                            ?.let(values::add)
                    }
                }
                false
            }
            return values.distinct()
        }

        private data class Question(val apiName: String, val scopeName: String?, val ordinal: Int) {
            fun matchesScopeOf(call: LuaFunctionCall): Boolean {
                val wanted = scopeName ?: return true
                val state = PsiDomainContextQuery.stateAt(call)
                val actual = when (state.domain) {
                    DomainKind.DESCRIPTION -> "target"
                    DomainKind.CONFIGURATION -> state.configurationType?.toDescriptionKeywordOrNull()
                    else -> null
                }
                return actual == null || actual == wanted
            }
        }
    }
}
