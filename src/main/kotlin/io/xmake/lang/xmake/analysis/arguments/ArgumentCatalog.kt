package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeParameterSignature
import io.xmake.lang.xmake.catalog.api.XMakeValueEnumerations
import io.xmake.lang.xmake.language.xmakeCatalogSource

/** Runtime registrations and value checks used during one completion request. */
internal class RuntimeArguments(catalog: XMakeApiCatalog) {
    val scopeApis = catalog.descriptionScopeApis.mapTo(hashSetOf(), XMakeApiName::value)
    val xmakeVersion = catalog.environment.xmakeVersion
    private val apiTypes = catalog.runtimeApiRegistrations
        .filter { it.apiType.isNotEmpty() }
        .associate { it.name.value to it.apiType }
    private val valueChecks = catalog.valueEnumerations.checks
    private val runtimes = catalog.valueEnumerations.runtimes.map(XMakeApiName::value)

    fun scopeApiType(scopeName: String, apiName: String): String? = apiTypes["$scopeName.$apiName"]

    fun valuesFor(scopeName: String?, property: String): List<String>? =
        checkedValues(scopeName, property)
            ?: runtimes.takeIf { property == "runtimes" && it.isNotEmpty() }

    /** A present checker owns the property even when its value list is empty. */
    private fun checkedValues(scopeName: String?, property: String): List<String>? {
        val checks = valueChecks.filter { it.api == property }
        if (checks.isEmpty()) return null
        // Preserve the runtime's order for a single checker.
        checks.singleOrNull()?.let { return (it.values + it.windowsClValues).map(XMakeApiName::value) }

        // Prefer this scope. If it has no checker, offer the union across scopes.
        val scoped = checks.filter { it.scope == scopeName }
        val chosen = scoped.ifEmpty { checks }
        val common = chosen.flatMap { it.values }.distinct().sortedBy(XMakeApiName::value)
        val windowsCl = chosen.flatMap { it.windowsClValues }.distinct().sortedBy(XMakeApiName::value)
        return (common + windowsCl).map(XMakeApiName::value)
    }
}

/** Names come from project declarations and the selected runtime. */
internal object ArgumentCatalog {
    private fun catalog(project: Project): XMakeApiCatalog? =
        (project.xmakeCatalogSource.apiCatalog() as? CatalogSnapshot.Ready)?.value

    fun installedVersion(project: Project): String? = catalog(project)?.environment?.xmakeVersion

    fun runtimeArguments(project: Project): RuntimeArguments? = catalog(project)?.let(::RuntimeArguments)

    /** The parameter names of one function as the running xmake reports them. */
    data class ReflectedParameters(val names: List<String>, val takesTheRest: Boolean)

    /** Looks up a runtime signature by full name, such as `path.join` or `target:fileconfig`. */
    fun reflectedParameters(project: Project, key: String?): ReflectedParameters? {
        if (key == null || !SignatureSettings.reflectedParameters) return null
        return catalog(project)?.parameterSignatures?.get(key)?.let(::reflectedParametersOf)
    }

    /** Drop the implicit receiver and skip signatures with placeholder names such as `p` or `t`. */
    internal fun reflectedParametersOf(signature: XMakeRuntimeParameterSignature): ReflectedParameters? {
        val names = if (signature.names.firstOrNull() == "self") signature.names.drop(1) else signature.names
        if (names.any { it.length < 2 || it.startsWith('.') }) return null
        return ReflectedParameters(names, signature.takesTheRest)
    }

    fun namesFor(project: Project, place: PsiElement, role: ArgumentRole): List<String> {
        role.declarationKeyword?.let { entryKeyword ->
            val builtinRules = if (role == ArgumentRole.RULE_NAME) enumeration(project) { it.builtinRules } else emptyList()
            return (XMakeDeclarations.shortNames(place, entryKeyword) + builtinRules).distinct().sorted()
        }
        return when (role) {
            ArgumentRole.PLATFORM_NAME -> enumeration(project) { it.platforms }
            ArgumentRole.ARCH_NAME -> enumeration(project) { it.archs }
            ArgumentRole.MODE_NAME -> enumeration(project) { it.modes }
            ArgumentRole.TOOLCHAIN_NAME -> enumeration(project) { it.toolchains }
            ArgumentRole.TOOL_NAME -> enumeration(project) { it.tools }
            else -> emptyList()
        }
    }

    private fun enumeration(project: Project, pick: (XMakeValueEnumerations) -> List<XMakeApiName>): List<String> =
        catalog(project)?.valueEnumerations?.let(pick).orEmpty().map(XMakeApiName::value)

    // Reads see both setters and additions. Removal also applies to lists built by add_*.
    fun instanceProperties(project: Project, scopeName: String, action: String): List<String> {
        val prefixes = when (action) {
            "set" -> listOf("set_")
            "add" -> listOf("add_")
            "get" -> listOf("set_", "add_")
            else -> listOf("remove_", "del_", "add_")
        }.map { "$scopeName.$it" }
        return catalog(project)?.descriptionScopeApis.orEmpty()
            .mapNotNull { api ->
                val name = api.value
                prefixes.firstOrNull(name::startsWith)?.let(name::removePrefix)
            }
            .distinct()
            .sorted()
    }
}
