package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclaredNames
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeApiValueCheckFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeParameterSignature
import io.xmake.lang.xmake.catalog.api.XMakeValueEnumerations
import io.xmake.lang.xmake.language.xmakeCatalogSource

/**
 * Argument metadata from the selected runtime and values declared in the project.
 */
internal object XMakeArgumentCatalog {

    data class Surface(
        val scopeApis: Set<String>,
        /** `"scope.api"` or a root API name -> the type xmake's interpreter registered. */
        val apiTypes: Map<String, String>,
        /** The value sets of xmake's own API checkers. */
        val valueChecks: List<XMakeApiValueCheckFact>,
        /** The runtimes declared by installed toolchains (`valueEnumerations.runtimes`). */
        val runtimes: List<String> = emptyList(),
        val xmakeVersion: String? = null,
        /** What the running xmake reflects about a function's parameters, by its full name
         *  (`path.join`, `target:fileconfig`). */
        val parameterSignatures: Map<String, XMakeRuntimeParameterSignature> = emptyMap(),
    ) {
        fun scopeApiType(scopeName: String, apiName: String): String? = apiTypes["$scopeName.$apiName"]

        /** The string values the installed xmake reports for [property] in [scopeName]:
         *  its own API checker first, then the runtimes declared by its toolchains. */
        fun runtimeValuesFor(scopeName: String?, property: String): List<String>? =
            checkedValues(scopeName, property)
                ?.let { check -> (check.values + check.windowsClValues).map(XMakeApiName::value) }
                ?: runtimes.takeIf { property == "runtimes" && it.isNotEmpty() }

        /** The string values xmake's own checker accepts for [apiName], a scope property such
         *  as `kind`; null when xmake ships no value-set checker for it. Inside [scopeName] its
         *  checker decides; anywhere else, or where that scope has none, every scope's values
         *  are offered. */
        private fun checkedValues(scopeName: String?, apiName: String): XMakeApiValueCheckFact? {
            val checks = valueChecks.filter { it.api == apiName }
            if (checks.isEmpty()) return null
            checks.singleOrNull()?.let { return it }
            val scoped = scopeName?.let { scope -> checks.filter { it.scope == scope } }
            val chosen = scoped?.takeIf { it.isNotEmpty() } ?: checks
            return XMakeApiValueCheckFact(
                scope = scopeName.orEmpty(),
                api = apiName,
                values = chosen.flatMap { it.values }.distinct().sortedBy(XMakeApiName::value),
                windowsClValues = chosen.flatMap { it.windowsClValues }.distinct().sortedBy(XMakeApiName::value),
            )
        }
    }

    fun surface(project: Project): Surface? =
        when (val snapshot = project.xmakeCatalogSource.apiCatalog()) {
            is CatalogSnapshot.Unavailable -> null
            is CatalogSnapshot.Ready -> Surface(
                scopeApis = snapshot.value.descriptionScopeApis.map { it.value }.toHashSet(),
                apiTypes = snapshot.value.runtimeApiRegistrations
                    .mapNotNull { registration -> registration.apiType.takeIf(String::isNotEmpty)?.let { registration.name.value to it } }
                    .toMap(),
                valueChecks = snapshot.value.valueEnumerations.checks,
                runtimes = snapshot.value.valueEnumerations.runtimes.map(XMakeApiName::value),
                xmakeVersion = snapshot.value.environment.xmakeVersion,
                parameterSignatures = snapshot.value.parameterSignatures,
            )
        }

    /** The parameter names of one function as the running xmake reports them. */
    data class ReflectedParameters(val names: List<String>, val takesTheRest: Boolean)

    /** The parameter names the running xmake gives the function [key] of the project's catalog,
     *  `path.join` or `target:fileconfig`; null where it gives none that says anything, or the
     *  switch for that source is off. */
    fun reflectedParameters(project: Project, key: String?): ReflectedParameters? {
        if (key == null || !XMakeExperimentalSwitches.reflectedParameters) return null
        return when (val snapshot = project.xmakeCatalogSource.apiCatalog()) {
            is CatalogSnapshot.Unavailable -> null
            is CatalogSnapshot.Ready -> snapshot.value.parameterSignatures[key]?.let(::reflectedParametersOf)
        }
    }

    /** What one signature says about the parameters: an instance method's `self` is dropped.
     *  A name xmake only made up to take the argument (`p`, `t`) says nothing, so a signature
     *  holding one is left alone: no names beat wrong names. */
    internal fun reflectedParametersOf(signature: XMakeRuntimeParameterSignature): ReflectedParameters? {
        val names = if (signature.names.firstOrNull() == "self") signature.names.drop(1) else signature.names
        if (names.any { it.length < 2 || it.startsWith('.') }) return null
        return ReflectedParameters(names, signature.takesTheRest)
    }

    /** The names a [semantic] argument accepts: the enumeration xmake ships
     *  (platforms, archs, modes, toolchains, tools, builtin rules) and what the
     *  project declares, in name order. */
    fun valuesOf(project: Project, place: PsiElement, semantic: ArgumentSemantic): List<String> {
        semantic.declaredBy?.let { entryKeyword ->
            val builtinRules = if (semantic == ArgumentSemantic.RULE_NAME) enumeration(project) { it.builtinRules } else emptyList()
            return (XMakeDeclaredNames.declared(place, entryKeyword) + builtinRules).distinct().sorted()
        }
        return when (semantic) {
            ArgumentSemantic.PLATFORM_NAME -> enumeration(project) { it.platforms }
            ArgumentSemantic.ARCH_NAME -> enumeration(project) { it.archs }
            ArgumentSemantic.MODE_NAME -> enumeration(project) { it.modes }
            ArgumentSemantic.TOOLCHAIN_NAME -> enumeration(project) { it.toolchains }
            ArgumentSemantic.TOOL_NAME -> enumeration(project) { it.tools }
            else -> emptyList()
        }
    }

    private fun enumeration(project: Project, pick: (XMakeValueEnumerations) -> List<XMakeApiName>): List<String> =
        when (val snapshot = project.xmakeCatalogSource.apiCatalog()) {
            is CatalogSnapshot.Unavailable -> emptyList()
            is CatalogSnapshot.Ready -> pick(snapshot.value.valueEnumerations).map { it.value }
        }

    /** Property names an instance exposes through one action, e.g. every
     *  `target.set_*` name without its prefix. xmake registers properties under
     *  the writing APIs: reading reaches what `set_` and `add_` wrote, removing
     *  reaches the `add_` lists and the `remove_`/`del_` APIs. */
    fun instanceProperties(project: Project, scopeName: String, action: String): List<String> {
        val prefixes = when (action) {
            "set" -> listOf("set_")
            "add" -> listOf("add_")
            "get" -> listOf("set_", "add_")
            else -> listOf("remove_", "del_", "add_")
        }.map { "$scopeName.$it" }
        return when (val snapshot = project.xmakeCatalogSource.apiCatalog()) {
            is CatalogSnapshot.Unavailable -> emptyList()
            is CatalogSnapshot.Ready -> snapshot.value.descriptionScopeApis
                .map { it.value }
                .filter { name -> prefixes.any(name::startsWith) }
                .map { name -> prefixes.first(name::startsWith).let(name::removePrefix) }
                .distinct()
                .sorted()
        }
    }
}
