package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName

/** Registrations and accepted values from a single Xmake runtime snapshot. */
internal class RuntimeArguments(private val catalog: XMakeApiCatalog) {
    val xmakeVersion = catalog.environment.xmakeVersion
    private val enumerations = catalog.valueEnumerations

    fun hasScopeApi(scope: String, name: String): Boolean =
        XMakeApiName("$scope.$name") in catalog.descriptionScopeApis

    fun scopeApiType(scopeName: String, apiName: String): String? {
        val name = "$scopeName.$apiName"
        return catalog.runtimeApiRegistrations.lastOrNull { it.name.value == name && it.apiType.isNotEmpty() }?.apiType
    }

    fun valuesFor(scopeName: String?, property: String): List<String>? =
        checkedValues(scopeName, property)
            ?: enumerations.runtimes.takeIf { property == "runtimes" && it.isNotEmpty() }?.map(XMakeApiName::value)

    /** A present checker owns the property even when its value list is empty. */
    private fun checkedValues(scopeName: String?, property: String): List<String>? {
        val checks = enumerations.checks.filter { it.api == property }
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
