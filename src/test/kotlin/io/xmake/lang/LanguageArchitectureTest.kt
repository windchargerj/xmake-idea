package io.xmake.lang

import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import io.xmake.lang.xmake.language.XMakeFileType
import java.nio.file.Files
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import junit.framework.TestCase
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import org.w3c.dom.Element
import org.w3c.dom.NodeList

/**
 * The shape of the language support, read the way the compiler and the platform read it: from the
 * import statements, the plugin descriptor and the package line of every source file.
 */
class LanguageArchitectureTest : TestCase() {

    /** The model of xmake stands without the IDE: pure Kotlin values, no platform, no serialization. */
    fun testTheModelKnowsNeitherThePlatformNorSerialization() {
        val violations = importsThat { source, imported ->
            source.inModel && (imported.startsWith("com.intellij.") || imported.startsWith("kotlinx.serialization."))
        }

        assertTrue(
            "the model of xmake must not import the platform or serialization:\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    /** Lua is a language of its own: its support knows nothing of xmake. */
    fun testLuaKnowsNothingOfXmake() {
        val violations = importsThat { source, imported ->
            source.inLua && imported.startsWith("io.xmake.") && !imported.startsWith("$LUA.")
        }

        assertTrue(
            "the Lua support must not import xmake or the plugin:\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    /** Sibling features share language analysis. Lookup documentation may read a presented entry. */
    fun testEditorFeaturesDoNotTakeLanguageRulesFromCompletion() {
        val completion = "$XMAKE.ide.completion"
        val violations = importsThat { source, imported ->
            source.packageName.startsWith("$XMAKE.ide.") &&
                !source.packageName.startsWith("$completion.") && source.packageName != completion &&
                imported.startsWith("$completion.") &&
                imported != "$completion.api.ApiCompletionEntry"
        }

        assertTrue("editor features must share language analysis:\n" + violations.joinToString("\n"), violations.isEmpty())
    }

    /** The plugin is stacked, each package importing only the packages below it: the icons stand
     *  alone, the model of xmake stands without the code that reads files with it, the analysis
     *  without the IDE, and the rest of the plugin stands above the support. */
    fun testEachPackageImportsOnlyThePackagesBelowIt() {
        val violations = sources.flatMap { source ->
            val rank = rankOf(source.packageName)
            source.imports
                .filter { rank >= 0 && rankOf(it) > rank }
                .map { imported -> "${source.location}: import $imported" }
        }

        assertTrue(
            "a package must import only the packages below it:\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    /** A package of the support outside every layer would stand above every layer, free to
     *  import any of them. */
    fun testEveryPackageOfTheSupportBelongsToALayer() {
        val outside = sources.map { it.packageName }
            .filter { it.startsWith("$LANGUAGE.") && layerOf(it) == null }

        assertTrue("packages outside every layer: $outside", outside.isEmpty())
    }

    /** The packages of the language support are stacked: none imports, directly or through
     *  others, a package that imports it. Packages that import one another can be read in no
     *  order. The Lua support and the xmake support are held to this alike. */
    fun testTheLanguagePackagesImportOneAnotherInNoGroup() {
        val packages = sources.map { it.packageName }.filter { it.startsWith("$LANGUAGE.") }.toSet()
        val importsOf = sources
            .filter { it.packageName in packages }
            .groupBy { it.packageName }
            .mapValues { (packageName, files) ->
                files.flatMap { it.imports }.mapNotNull { it.languagePackage(packages) }.toSet() - packageName
            }

        val groups = cyclesOf(importsOf)
        assertTrue(
            "packages of the language support that import one another:\n" + groups.joinToString("\n"),
            groups.isEmpty(),
        )
    }

    /** The rest of the plugin sits above the language support and asks xmake through the catalog alone. */
    fun testThePluginReachesTheLanguageSupportThroughTheCatalogAlone() {
        val violations = importsThat { source, imported ->
            !source.inLanguage && imported.startsWith("$LANGUAGE.") && !imported.startsWith("$CATALOG.")
        }

        assertTrue(
            "the plugin must reach the language support through $CATALOG alone:\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    /** Inside the language support, callers reach the catalog through `xmakeCatalogSource` and the
     *  project analysis through `xmakeApi`; only `ProjectAnalysisParts` looks up the concrete index. */
    fun testTheLanguageSupportReachesTheCatalogAndApiThroughTheirAccessors() {
        val allowed = "$SRC_MAIN/io/xmake/lang/intellij/project/ProjectAnalysisParts.kt"
        val forbidden = listOf("service<ProjectApiIndex>()", "service<XMakeCatalogSource>()")
        val violations = sources
            .filter { it.inLanguage && it.location != allowed }
            .flatMap { source ->
                forbidden.filter(source.text::contains).map { lookup -> "${source.location}: $lookup" }
            }

        assertTrue(
            "the language support must reach the catalog and API through their accessors alone:\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    /** The platform loads the classes the descriptor names when it starts. A name without a class
     *  fails there, where no other test meets it. */
    fun testTheDescriptorNamesClassesThatExist() {
        val missing = descriptorElements()
            .flatMap { (descriptor, element) -> CLASS_ATTRIBUTES.filter(element::hasAttribute).map { descriptor to element.getAttribute(it) } }
            .filter { (_, className) -> runCatching { Class.forName(className) }.isFailure }
            .map { (descriptor, className) -> "$descriptor: $className" }

        assertTrue("no class for:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    /** Every feature of the xmake.lua language belongs to the language support. */
    fun testTheXmakeLuaLanguageIsImplementedByTheLanguageSupport() {
        val outsiders = descriptorElements()
            .filter { (_, element) -> element.getAttribute("language") == XMAKE_LUA }
            .map { (descriptor, element) -> descriptor to IMPLEMENTATION_ATTRIBUTES.first(element::hasAttribute).let(element::getAttribute) }
            .filter { (_, className) -> !className.startsWith("$LANGUAGE.") }
            .map { (descriptor, className) -> "$descriptor: $className" }

        assertTrue(
            "registered for $XMAKE_LUA outside $LANGUAGE:\n" + outsiders.joinToString("\n"),
            outsiders.isEmpty(),
        )
    }

    /** The XMake language is bound to the one name `xmake.lua`, whatever its case, and to
     *  nothing else: no extension, no pattern, no detector. xmake looks that file up through the
     *  file system, which finds it whatever its case where the case is ignored. And the analysis
     *  reads every file of the language as one whole description scope, a role xmake gives by
     *  loading a file as one, never by its name. */
    fun testTheXmakeLanguageIsBoundToItsFileNameAlone() {
        val fileType = descriptorElements().map { it.second }
            .single { it.tagName == "fileType" && it.getAttribute("name") == XMAKE_LUA }
        val attributes = (0 until fileType.attributes.length)
            .map(fileType.attributes::item)
            .associate { it.nodeName to it.nodeValue }

        assertEquals(
            mapOf(
                "name" to XMAKE_LUA,
                "language" to XMAKE_LUA,
                "fieldName" to "INSTANCE",
                "fileNamesCaseInsensitive" to XMAKE_LUA_FILE_NAME,
                "implementationClass" to XMakeFileType::class.java.name,
            ),
            attributes,
        )
        val detectors = descriptorElements().filter { it.second.tagName == "fileTypeDetector" }.map { it.first }
        assertTrue("a file type detector widens $XMAKE_LUA: $detectors", detectors.isEmpty())
    }

    /** The platform looks an inspection description up by the inspection's short name. */
    fun testEveryInspectionHasItsDescription() {
        val missing = descriptorElements()
            .map { it.second }
            .filter { it.tagName == "localInspection" && it.hasAttribute("shortName") }
            .map { it.getAttribute("shortName") }
            .filter { !Files.isRegularFile(Path.of(RESOURCES, "inspectionDescriptions", "$it.html")) }

        assertTrue("no description for the inspections:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    /** Kotlin finds a class by its package; its directory then says where the source is. */
    fun testPackagesFollowDirectories() {
        val violations = sources
            .filter { it.packageName != it.path.parent.joinToString(".") }
            .map { "${it.location}: package ${it.packageName}" }

        assertTrue(
            "the package of a file must be the path of its directory:\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    /** The layer a package belongs to, bottom first, or null when it belongs to none. The most
     *  specific layer wins: the longest listed prefix that matches, so a sub-layer stands above
     *  the package that holds it (`lua.psi.shape` above `lua.psi`). */
    private fun layerOf(packageName: String): Int? =
        LAYERS.withIndex()
            .filter { (_, layer) -> matchesLayer(packageName, layer) }
            .maxByOrNull { (index, layer) -> layer.length }
            ?.let { (index, _) -> index }

    private fun matchesLayer(packageName: String, layer: String): Boolean =
        packageName == layer || packageName.startsWith("$layer.")

    /** Where a package stands: its layer, above every layer when the plugin owns it and it is in
     *  none, or outside the stack (-1) when it is not the plugin's. */
    private fun rankOf(packageName: String): Int =
        layerOf(packageName) ?: if (packageName.startsWith(PLUGIN)) LAYERS.size else -1

    /** Every import of a main source that breaks a rule, as `file: import name`. */
    private fun importsThat(breaks: (SourceFile, String) -> Boolean): List<String> =
        sources.flatMap { source ->
            source.imports.filter { breaks(source, it) }.map { imported -> "${source.location}: import $imported" }
        }

    /** The package of the language support an import names, by its longest prefix that is one of them. */
    private fun String.languagePackage(packages: Set<String>): String? {
        var candidate = this
        while ('.' in candidate) {
            candidate = candidate.substringBeforeLast('.')
            if (candidate in packages) return candidate
        }
        return null
    }

    /** The groups of packages that reach one another through [importsOf], each sorted. */
    private fun cyclesOf(importsOf: Map<String, Set<String>>): List<List<String>> {
        val order = mutableMapOf<String, Int>()
        val lowest = mutableMapOf<String, Int>()
        val stack = mutableListOf<String>()
        val groups = mutableListOf<List<String>>()

        fun visit(packageName: String) {
            order[packageName] = order.size
            lowest[packageName] = order.getValue(packageName)
            stack += packageName
            for (imported in importsOf[packageName].orEmpty()) {
                if (imported !in order) {
                    visit(imported)
                }
                if (imported in stack) {
                    lowest[packageName] = minOf(lowest.getValue(packageName), lowest.getValue(imported))
                }
            }
            if (lowest.getValue(packageName) == order.getValue(packageName)) {
                val group = mutableListOf<String>()
                do {
                    group += stack.removeLast()
                } while (group.last() != packageName)
                if (group.size > 1) groups += group.sorted()
            }
        }

        importsOf.keys.forEach { if (it !in order) visit(it) }
        return groups
    }

    private class SourceFile(val path: Path, val text: String) {
        val location = locationOf(path)
        val packageName = PACKAGE.find(text)?.groupValues?.get(1) ?: ""
        val imports = IMPORT.findAll(text).map { it.groupValues[1] }.toList()
        val inLanguage get() = packageName.startsWith("$LANGUAGE.")
        val inLua get() = packageName.startsWith("$LUA.")
        val inModel get() = MODEL.any { packageName.startsWith(it) }
    }

    private val sources: List<SourceFile> by lazy {
        SOURCE_ROOTS.flatMap { root ->
            Files.walk(root).use { paths ->
                paths.iterator().asSequence()
                    .filter { it.name.endsWith(".kt") || it.name.endsWith(".java") }
                    .sorted()
                    .map { SourceFile(root.relativize(it), Files.readString(it)) }
                    .toList()
            }
        }
    }

    /** Every element of every descriptor, with the name of the descriptor's file. */
    private fun descriptorElements(): List<Pair<String, Element>> =
        descriptors.flatMap { (name, dom) -> dom.getElementsByTagName("*").asElements().map { name to it }.toList() }

    private val descriptors: List<Pair<String, org.w3c.dom.Document>> by lazy {
        Files.list(Path.of(RESOURCES, "META-INF")).use { paths ->
            paths.filter { it.name.endsWith(".xml") }.sorted().map { it.name to parse(it) }.toList()
        }
    }

    private fun parse(descriptor: Path): org.w3c.dom.Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(descriptor.toFile())

    private fun NodeList.asElements(): Sequence<Element> =
        (0 until length).asSequence().map(::item).filterIsInstance<Element>()

    private companion object {
        val SOURCE_ROOTS = listOf(Path.of(KOTLIN), Path.of(JAVA))

        /** A source's place, always relative to `src/main`, whatever root holds it. */
        fun locationOf(path: Path): String = "$SRC_MAIN/${path.invariantSeparatorsPathString}"

        const val SRC_MAIN = "src/main"
        const val KOTLIN = "src/main/kotlin"
        const val JAVA = "src/main/java"
        const val RESOURCES = "src/main/resources"
        const val PLUGIN = "io.xmake."
        const val LANGUAGE = "io.xmake.lang"
        const val LUA = "io.xmake.lang.lua"
        const val XMAKE = "io.xmake.lang.xmake"
        const val CATALOG = "$XMAKE.catalog"
        const val XMAKE_LUA = "xmake.lua"

        /** The packages that model xmake in pure values. */
        val MODEL = listOf(
            CATALOG,
            "io.xmake.lang.xmake.description",
            "io.xmake.lang.xmake.script",
            "io.xmake.lang.xmake.modules",
            "io.xmake.lang.xmake.language.source",
        )

        /** The layers of the plugin, bottom first; a layer imports only the layers below it. The
         *  icons name the plugin's pictures, so every layer may use them. The Lua support is
         *  stacked the same way, from the dialect and the text up to the analysis and the editor.
         *  The last is the platform's entry, the project service that composes the analysis. */
        val LAYERS = listOf(
            "io.xmake.icons",
            "$LUA.dialect",
            "$LUA.text",
            "$LUA.grammar",
            "$LUA.psi",
            "$LUA.psi.shape",
            "$LUA.parser",
            "$LUA.analysis",
            "$LUA.editor",
            "$XMAKE.language.source",
            "$XMAKE.script",
            "$XMAKE.modules",
            "$XMAKE.description",
            "$XMAKE.catalog",
            "$XMAKE.language",
            "$XMAKE.analysis",
            "$XMAKE.ide",
            "io.xmake.lang.intellij.project",
        )

        /** The attributes whose value is a class the platform loads by name. */
        val CLASS_ATTRIBUTES = listOf(
            "builderClass", "class", "factoryClass", "forClass", "implementation", "implementationClass",
            "instance", "interface", "serviceImplementation", "serviceInterface", "topic",
        )

        val IMPLEMENTATION_ATTRIBUTES = listOf("implementation", "implementationClass")

        val PACKAGE = Regex("""(?m)^package\s+([\w.]+)""")
        val IMPORT = Regex("""(?m)^import\s+([\w.]+)""")
    }
}
