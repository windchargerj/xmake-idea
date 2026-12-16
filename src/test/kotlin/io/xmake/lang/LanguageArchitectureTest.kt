package io.xmake.lang

import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.project.language.XMakeCatalogRefreshControl
import java.lang.classfile.ClassFile
import java.lang.classfile.constantpool.ClassEntry
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import junit.framework.TestCase
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import org.w3c.dom.Element
import org.w3c.dom.NodeList

class LanguageArchitectureTest : TestCase() {

    fun testLanguageDependenciesRespectDomainBoundaries() {
        val packages = sources.filter { it.inLanguage }.map { it.packageName }.toSet()
        val graph = packages.associateWith { mutableSetOf<String>() }
        val violations = linkedSetOf<String>()

        fun checkDependency(owner: String, dependency: String, location: String) {
            if (forbiddenDependency(owner, dependency)) violations += "$location -> $dependency"
            val edges = graph[owner] ?: return
            val target = dependency.languagePackage(packages) ?: return
            if (target != owner) edges += target
        }

        for (source in sources) {
            for (imported in source.imports) checkDependency(source.packageName, imported, source.location)
        }
        // A fully qualified call or a cast to a refresh control can bypass source imports.
        forEachClassReference { owner, dependency ->
            checkDependency(owner.substringBeforeLast('.'), dependency, owner)
        }
        for (cycle in cyclesOf(graph)) {
            violations += "Circular dependency: ${cycle.joinToString(" -> ")}"
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    // Sibling packages can collaborate in either direction as long as the graph stays acyclic.
    private fun forbiddenDependency(owner: String, dependency: String): Boolean {
        if (!owner.inPackage(LANGUAGE)) {
            return dependency.inPackage(LANGUAGE) && !dependency.inPackage(CATALOG)
        }
        if (owner.isModel()) {
            return dependency.inPackage("com.intellij") || dependency.inPackage("kotlinx.serialization") ||
                (dependency.startsWith("io.xmake.") && !dependency.isModel())
        }
        if (!dependency.startsWith("io.xmake.")) return false
        if (owner.inPackage(LUA) && !dependency.inPackage(LUA)) return true
        if (!dependency.inPackage(LANGUAGE)) {
            return !dependency.inPackage("io.xmake.icons") && dependency != "io.xmake.shared.XMAKE_LUA_FILE_NAME"
        }
        if (owner.isEditor()) return false
        return dependency.isEditor() || (!owner.isAnalysis() && dependency.isAnalysis())
    }

    /** Catalog readers may observe changes, but cannot request refreshes or control project UI. */
    fun testCatalogReadersHaveNoRefreshControls() {
        val control = XMakeCatalogRefreshControl::class.java
        val exposed = XMakeCatalogSource::class.java.methods.filter { method ->
            control.isAssignableFrom(method.returnType) || method.parameterTypes.any(control::isAssignableFrom) ||
                control.methods.any { it.name == method.name && it.parameterTypes.contentEquals(method.parameterTypes) }
        }
        assertTrue("Refresh controls exposed to catalog readers: $exposed", exposed.isEmpty())
    }

    fun testTheDescriptorNamesClassesThatExist() {
        val missing = descriptorElements()
            .flatMap { (descriptor, element) ->
                CLASS_ATTRIBUTES.filter(element::hasAttribute)
                    .map { attribute -> descriptor to element.getAttribute(attribute) }
            }
            .filter { (_, className) -> runCatching { Class.forName(className, false, javaClass.classLoader) }.isFailure }
            .map { (descriptor, className) -> "$descriptor: $className" }

        assertTrue("no class for:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    /** Every feature of the xmake.lua language belongs to the language support. */
    fun testTheXmakeLuaLanguageIsImplementedByTheLanguageSupport() {
        val outsiders = descriptorElements()
            .filter { (_, element) -> element.getAttribute("language") == XMAKE_LUA }
            .flatMap { (descriptor, element) ->
                IMPLEMENTATION_ATTRIBUTES.filter(element::hasAttribute).map { descriptor to element.getAttribute(it) }
            }
            .filter { (_, className) -> !className.startsWith("$LANGUAGE.") }
            .map { (descriptor, className) -> "$descriptor: $className" }

        assertTrue(
            "registered for $XMAKE_LUA outside $LANGUAGE:\n" + outsiders.joinToString("\n"),
            outsiders.isEmpty(),
        )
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

    /** The package of the language support an import names, by its longest prefix that is one of them. */
    private fun String.languagePackage(packages: Set<String>): String? {
        var candidate = this
        while ('.' in candidate) {
            candidate = candidate.substringBeforeLast('.')
            if (candidate in packages) return candidate
        }
        return null
    }

    /** Report actual import paths so each step in a cycle can be followed in the source. */
    private fun cyclesOf(importsOf: Map<String, Set<String>>): List<List<String>> {
        val visited = mutableSetOf<String>()
        val path = linkedSetOf<String>()
        val cycles = mutableListOf<List<String>>()

        fun visit(packageName: String) {
            if (!visited.add(packageName)) return
            path += packageName
            for (imported in importsOf.getValue(packageName)) {
                if (imported in path) {
                    cycles += path.dropWhile { it != imported } + imported
                } else {
                    visit(imported)
                }
            }
            path.remove(packageName)
        }

        importsOf.keys.forEach(::visit)
        return cycles
    }

    private class SourceFile(val path: Path, val location: String, text: String) {
        val packageName = PACKAGE.find(text)?.groupValues?.get(1) ?: ""
        val imports = IMPORT.findAll(text).map { it.groupValues[1] }.toList()
        val inLanguage get() = packageName.inPackage(LANGUAGE)
    }

    private val sources: List<SourceFile> by lazy {
        SOURCE_ROOTS.flatMap { root ->
            Files.walk(root).use { paths ->
                paths.iterator().asSequence()
                    .filter { it.name.endsWith(".kt") || it.name.endsWith(".java") }
                    .sorted()
                    .map { SourceFile(root.relativize(it), it.invariantSeparatorsPathString, Files.readString(it)) }
                    .toList()
            }
        }
    }

    private fun forEachClassReference(visit: (String, String) -> Unit) {
        val anchor = XMakeCatalogSource::class.java
        val resource = requireNotNull(anchor.getResource("${anchor.simpleName}.class")).toURI()
        if (resource.scheme == "jar") {
            FileSystems.newFileSystem(resource, emptyMap<String, Any>()).use { visitClasses(it.getPath("/"), visit) }
        } else {
            visitClasses(anchor.name.split('.').fold(Path.of(resource)) { path, _ -> path.parent }, visit)
        }
    }

    private fun visitClasses(root: Path, visit: (String, String) -> Unit) {
        val reader = ClassFile.of()
        Files.walk(root.resolve("io/xmake")).use { paths ->
            paths.filter { it.name.endsWith(".class") }.forEach { path ->
                val type = reader.parse(path)
                val owner = type.thisClass().asInternalName().replace('/', '.')
                for (entry in type.constantPool()) {
                    if (entry !is ClassEntry) continue
                    visit(owner, entry.asInternalName().replace('/', '.'))
                }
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

        fun String.inPackage(root: String) = this == root || startsWith("$root.")

        fun String.isModel() = inPackage(CATALOG) || inPackage("$XMAKE.description") ||
            inPackage("$XMAKE.script") || inPackage("$XMAKE.language.source") || inPackage("$XMAKE.analysis.scopes.model")

        fun String.isAnalysis() = !isModel() && (inPackage("$LUA.analysis") || inPackage("$XMAKE.analysis"))

        fun String.isEditor() = inPackage("$LUA.editor") || inPackage("$XMAKE.ide") || inPackage("$LANGUAGE.intellij")

        const val KOTLIN = "src/main/kotlin"
        const val JAVA = "src/main/java"
        const val RESOURCES = "src/main/resources"
        const val LANGUAGE = "io.xmake.lang"
        const val LUA = "io.xmake.lang.lua"
        const val XMAKE = "io.xmake.lang.xmake"
        const val CATALOG = "$XMAKE.catalog"
        const val XMAKE_LUA = "xmake.lua"

        /** The attributes whose value is a class the platform loads by name. */
        val CLASS_ATTRIBUTES = listOf(
            "builderClass", "class", "factoryClass", "forClass", "implementation", "implementationClass",
            "instance", "interface", "serviceImplementation", "serviceInterface", "topic",
        )

        val IMPLEMENTATION_ATTRIBUTES = listOf("implementation", "implementationClass")

        val PACKAGE = Regex("""(?m)^\h*package\h+([\w.]+)""")
        val IMPORT = Regex("""(?m)^\h*import\h+(?:static\h+)?([\w.]+\*?)""")
    }
}
