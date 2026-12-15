package io.xmake.lang.xmake.catalog.api

@JvmInline
value class ApiAvailability private constructor(private val flags: Int) {

    fun isAvailableIn(domain: DomainKind): Boolean =
        when (domain) {
            DomainKind.DESCRIPTION -> flags and DESCRIPTION_FLAG != 0
            DomainKind.CONFIGURATION -> flags and CONFIGURATION_FLAG != 0
            DomainKind.SCRIPT -> flags and SCRIPT_FLAG != 0
            DomainKind.UNKNOWN -> false
        }

    val isDescriptionAvailable: Boolean get() = flags and DESCRIPTION_FLAG != 0

    val isConfigurationAvailable: Boolean get() = flags and CONFIGURATION_FLAG != 0

    val isScriptAvailable: Boolean get() = flags and SCRIPT_FLAG != 0

    override fun toString(): String = "ApiAvailability(${availableDomains.joinToString(", ")})"

    private val availableDomains: List<String>
        get() = buildList {
            if (isDescriptionAvailable) add("DESCRIPTION")
            if (isConfigurationAvailable) add("CONFIGURATION")
            if (isScriptAvailable) add("SCRIPT")
        }

    companion object {
        const val DESCRIPTION_FLAG = 1

        const val CONFIGURATION_FLAG = 2

        const val SCRIPT_FLAG = 4

        val DESCRIPTION_ONLY = ApiAvailability(DESCRIPTION_FLAG)
        val CONFIGURATION_ONLY = ApiAvailability(CONFIGURATION_FLAG)
        val SCRIPT_ONLY = ApiAvailability(SCRIPT_FLAG)
        val DESCRIPTION_AND_CONFIGURATION = ApiAvailability(DESCRIPTION_FLAG or CONFIGURATION_FLAG)
    }
}
