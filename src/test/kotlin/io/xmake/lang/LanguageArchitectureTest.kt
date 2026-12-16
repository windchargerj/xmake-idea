package io.xmake.lang

import io.xmake.lang.xmake.analysis.catalog.ProjectApiIndex
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.project.language.XMakeCatalogRefreshControl
import io.xmake.shared.XMAKE_LUA_FILE_NAME
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassModel
import java.lang.classfile.CodeModel
import java.lang.classfile.constantpool.ClassEntry
import java.lang.classfile.instruction.ConstantInstruction.LoadConstantInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import junit.framework.TestCase
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import org.w3c.dom.Element
import org.w3c.dom.NodeList

/** Checks package dependencies, service access and plugin registrations. */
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

    fun testEachPackageImportsOnlyThePackagesBelowIt() {
        val violations = sources.flatMap { source ->
            val rank = rankOf(source.packageName)
            source.imports
                .filterNot { source.inLanguage && it == "io.xmake.shared.XMAKE_LUA_FILE_NAME" }
                .filter { rank >= 0 && rankOf(it) > rank }
                .map { imported -> "${source.location}: import $imported" }
        }

        assertTrue(
            "a package must import only the packages below it:\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    /** An unassigned package would bypass the import restrictions. */
    fun testEveryPackageOfTheSupportBelongsToALayer() {
        val outside = sources.map { it.packageName }
            .filter { it.startsWith("$LANGUAGE.") && layerOf(it) == null }

        assertTrue("packages outside every layer: $outside", outside.isEmpty())
    }

    /** Detect indirect cycles as well as pairs of packages that import each other. */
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

    /** Refresh commands and UI state belong to the project, even when one service implements both roles. */
    fun testCatalogReadingAndRefreshControlAreSeparateCapabilitiesOfOneService() {
        val source = XMakeCatalogSource::class.java
        val control = XMakeCatalogRefreshControl::class.java
        val overlap = source.methods.map { it.name }.intersect(control.methods.map { it.name }.toSet())
        assertTrue("Refresh controls exposed to catalog readers: $overlap", overlap.isEmpty())
        for (method in source.methods) {
            val types = method.parameterTypes.toList() + method.returnType
            assertFalse("Catalog method depends on refresh control: $method", types.any(control::isAssignableFrom))
        }

        val registration = descriptorElements().map { it.second }.single {
            it.tagName == "projectService" && it.getAttribute("serviceInterface") == source.name
        }
        val runtime = Class.forName(registration.getAttribute("serviceImplementation"))
        assertTrue(source.isAssignableFrom(runtime))
        assertTrue(control.isAssignableFrom(runtime))
    }

    /** One lookup per service. The IntelliJ integration assembles the analysis; language clients
     *  use the project accessors regardless of which file or class implements them. */
    fun testTheLanguageSupportReachesTheCatalogAndApiThroughTheirAccessors() {
        val packages = mapOf(
            ProjectApiIndex::class.java.name to "$LANGUAGE.intellij.project",
            XMakeCatalogSource::class.java.name to "$XMAKE.language",
            XMakeProjectSemantics::class.java.name to "$XMAKE.analysis.project",
        )
        val lookups = serviceLookups(packages.keys).groupBy { it.service }
        for ((service, expectedPackage) in packages) {
            val callers = lookups[service].orEmpty()
            assertEquals("Expected one caller of $service, found $callers", 1, callers.size)
            assertEquals(service, expectedPackage, callers.single().owner.substringBeforeLast('.'))
        }
    }

    fun testTheDescriptorNamesClassesThatExist() {
        val missing = descriptorElements()
            .flatMap { (descriptor, element) ->
                CLASS_ATTRIBUTES.filter(element::hasAttribute)
                    .map { attribute -> descriptor to element.getAttribute(attribute) }
            }
            .filter { (_, className) -> runCatching { Class.forName(className) }.isFailure }
            .map { (descriptor, className) -> "$descriptor: $className" }

        assertTrue("no class for:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    /** Every feature of the xmake.lua language belongs to the language support. */
    fun testTheXmakeLuaLanguageIsImplementedByTheLanguageSupport() {
        val outsiders = descriptorElements()
            .filter { (_, element) -> element.getAttribute("language") == XMAKE_LUA }
            .map { (descriptor, element) ->
                val attribute = IMPLEMENTATION_ATTRIBUTES.first(element::hasAttribute)
                descriptor to element.getAttribute(attribute)
            }
            .filter { (_, className) -> !className.startsWith("$LANGUAGE.") }
            .map { (descriptor, className) -> "$descriptor: $className" }

        assertTrue(
            "registered for $XMAKE_LUA outside $LANGUAGE:\n" + outsiders.joinToString("\n"),
            outsiders.isEmpty(),
        )
    }

    /** A broader pattern would classify imported Lua modules as project descriptions. */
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

    /** The longest matching prefix wins, e.g. lua.psi.shape takes precedence over lua.psi. */
    private fun layerOf(packageName: String): Int? =
        LAYERS.withIndex()
            .filter { matchesLayer(packageName, it.value) }
            .maxByOrNull { it.value.length }
            ?.index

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

    /** Collect strongly connected components containing more than one package. */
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

    private class SourceFile(val path: Path, text: String) {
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

    private data class ServiceLookup(val service: String, val owner: String, val method: String)

    private fun serviceLookups(services: Set<String>): Set<ServiceLookup> {
        // IntelliJ's PathClassLoader can leave CodeSource.location unset.
        val anchor = XMakeFileType::class.java
        val resource = requireNotNull(anchor.getResource("XMakeFileType.class")).toURI()
        if (resource.scheme == "jar") {
            return FileSystems.newFileSystem(resource, emptyMap<String, Any>()).use { jar ->
                serviceLookups(jar.getPath("/"), services)
            }
        }

        val root = anchor.name.split('.').fold(Path.of(resource)) { path, _ -> path.parent }
        return serviceLookups(root, services)
    }

    private fun serviceLookups(root: Path, services: Set<String>): Set<ServiceLookup> = buildSet {
        val reader = ClassFile.of()
        val control = XMakeCatalogRefreshControl::class.java.name.replace('.', '/')
        Files.walk(root.resolve(LANGUAGE.replace('.', '/'))).use { paths ->
            paths.filter { it.name.endsWith(".class") }.forEach { path ->
                val type = reader.parse(path)
                // A fully qualified cast to the control interface would evade the import rules.
                assertFalse("Language class accesses refresh control: $path", type.constantPool().any {
                    it is ClassEntry && it.asInternalName() == control
                })
                addAll(serviceLookups(type, services))
            }
        }
    }

    private fun serviceLookups(type: ClassModel, services: Set<String>): Set<ServiceLookup> = buildSet {
        for (method in type.methods()) {
            val code = method.code().orElse(null) ?: continue
            if (code.none { it is InvokeInstruction && it.name().stringValue().startsWith("getService") }) continue

            val owner = type.thisClass().asInternalName().replace('/', '.')
            val signature = method.methodName().stringValue() + method.methodType().stringValue()
            for (service in code.serviceLiterals(services)) {
                add(ServiceLookup(service, owner, signature))
            }
        }
    }

    // Kotlin inlines service<T>() into a class literal and getService, even for inferred or aliased types.
    private fun CodeModel.serviceLiterals(services: Set<String>): List<String> =
        filterIsInstance<LoadConstantInstruction>()
            .mapNotNull { it.constantEntry() as? ClassEntry }
            .map { it.asInternalName().replace('/', '.') }
            .filter { it in services }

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
            "io.xmake.lang.xmake.language.source",
        )

        /** Lowest layer first. A layer can import its peers and lower layers. */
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
