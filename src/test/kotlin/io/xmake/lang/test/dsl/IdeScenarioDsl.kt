package io.xmake.lang.test.dsl

import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.codeInsight.daemon.impl.HighlightInfoType
import com.intellij.codeInsight.lookup.Lookup
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementPresentation
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.PsiReference
import com.intellij.psi.codeStyle.CodeStyleManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.EditorTestUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.ide.annotation.diagnostics.XMakeSemanticProblemGroup
import io.xmake.lang.xmake.language.XMakeFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail

class IdeCodeBuilder {
    private val files = mutableListOf<IdeCodeFile>()
    private var sourcePath: String = "xmake.lua"

    fun file(path: String, text: String) {
        files += IdeCodeFile(path, text.trimIndent())
    }

    fun script(path: String, text: String): String {
        sourcePath = path
        return text.trimIndent()
    }

    fun luaModule(vararg functions: String): String =
        functions.joinToString(separator = "\n\n") { name ->
            """
            function $name()
            end
            """.trimIndent()
        }

    fun targetHook(
        name: String = "demo",
        hook: String = "on_load",
        parameters: String = "target",
        body: String,
    ): String = configurationHook("target", name, hook, parameters, body)

    fun optionHook(
        name: String = "feature",
        hook: String = "on_check",
        parameters: String = "opt",
        body: String,
    ): String = configurationHook("option", name, hook, parameters, body)

    fun packageHook(
        name: String = "demo",
        hook: String = "on_install",
        parameters: String = "pkg",
        body: String,
    ): String = configurationHook("package", name, hook, parameters, body)

    fun ruleHook(
        name: String = "demo",
        hook: String = "on_build",
        parameters: String = "target",
        body: String,
    ): String = configurationHook("rule", name, hook, parameters, body)

    fun toolchainHook(
        name: String = "myclang",
        hook: String = "on_load",
        parameters: String = "tc",
        body: String,
    ): String = configurationHook("toolchain", name, hook, parameters, body)

    fun targetBlock(
        name: String = "demo",
        body: String,
    ): String = configurationBlock("target", name, body)

    internal fun scenario(
        source: String,
        fixture: CodeInsightTestFixture,
        declaration: (String) -> LuaIdentifier,
        elementAtCaret: () -> PsiElement,
    ): IdeCodeScenario =
        IdeCodeScenario(
            fixture = fixture,
            sourcePath = sourcePath,
            source = source.trimIndent(),
            files = files.toList(),
            declaration = declaration,
            elementAtCaret = elementAtCaret,
        )

    private fun configurationHook(
        kind: String,
        name: String,
        hook: String,
        parameters: String,
        body: String,
    ): String = buildString {
        appendLine("""$kind("$name")""")
        appendLine("    $hook(function ($parameters)")
        appendLine(body.indentedBy(8))
        appendLine("    end)")
        append("""${kind}_end()""")
    }

    private fun configurationBlock(
        kind: String,
        name: String,
        body: String,
    ): String = buildString {
        appendLine("""$kind("$name")""")
        appendLine(body.indentedBy(4))
        append("""${kind}_end()""")
    }

    private fun String.indentedBy(spaces: Int): String {
        val prefix = " ".repeat(spaces)
        return trimIndent()
            .lineSequence()
            .joinToString("\n") { line ->
                if (line.isBlank()) "" else prefix + line
            }
    }
}

class IdeCodeScenario internal constructor(
    private val fixture: CodeInsightTestFixture,
    private val sourcePath: String,
    private val source: String,
    private val files: List<IdeCodeFile>,
    private val declaration: (String) -> LuaIdentifier,
    private val elementAtCaret: () -> PsiElement,
) {
    fun completion(assertions: CompletionView.() -> Unit) {
        val view = completion()
        view.assertions()
    }

    fun imports(assertions: ImportLookupSubject.() -> Unit) {
        imports().assertions()
    }

    fun imports(): ImportLookupSubject {
        val configured = configure()
        return configured.project.importsAt(configured.xmakeFile)
    }

    fun atCaret(): IdeCodePositionScenario =
        IdeCodePositionScenario(this)

    fun completion(): CompletionView {
        configure()
        fixture.completeBasic()
        return fixture.completionView()
    }

    fun reference(assertions: ReferenceView.() -> Unit) {
        configure()
        val element = elementAtCaret()
        val reference = fixture.file.findReferenceAt(fixture.caretOffset)
            ?: fixture.file.findReferenceAt((fixture.caretOffset - 1).coerceAtLeast(0))
            ?: element.reference
            ?: error("No reference at caret")
        ReferenceView(reference, declaration).assertions()
    }

    fun highlighting(assertions: HighlightingView.() -> Unit) {
        configure()
        val view = HighlightingView(
            documentText = fixture.editor.document.text,
            caretOffset = fixture.caretOffset,
            infos = fixture.doHighlighting(),
        )
        view.assertions()
    }

    fun completionInsertion(
        select: String? = null,
        assertions: EditorView.() -> Unit,
    ) {
        configure()
        fixture.complete(CompletionType.BASIC)
        select?.let { fixture.selectCompletion(it) }
        fixture.editorView().assertions()
    }

    fun editor(assertions: ConfiguredCodeView.() -> Unit) {
        configure().assertions()
    }

    fun formatting(assertions: EditorView.() -> Unit) {
        editor {
            format().assertions()
        }
    }

    fun liveTemplate(assertions: EditorView.() -> Unit) {
        editor {
            expandLiveTemplate().assertions()
        }
    }

    fun typing(char: Char, assertions: EditorView.() -> Unit) {
        editor {
            type(char).assertions()
        }
    }

    fun folding(assertions: FoldingView.() -> Unit) {
        editor {
            foldings().assertions()
        }
    }

    internal fun importsAtCaret(): ImportLookupSubject {
        val configured = configure()
        return configured.project.importsAt(configured.xmakeFile, configured.position)
    }

    private fun configure(): ConfiguredCodeView {
        files.forEach { fixture.addFileToProject(it.path, it.text) }
        if (sourcePath == "xmake.lua") {
            fixture.configureByText(sourcePath, source)
        } else {
            val file = fixture.addFileToProject(sourcePath, source)
            fixture.configureFromExistingVirtualFile(file.virtualFile)
        }
        return ConfiguredCodeView(fixture, elementAtCaret)
    }
}

class IdeCodePositionScenario internal constructor(
    private val scenario: IdeCodeScenario,
) {
    fun imports(assertions: ImportLookupSubject.() -> Unit) {
        imports().assertions()
    }

    fun imports(): ImportLookupSubject =
        scenario.importsAtCaret()
}

internal data class IdeCodeFile(
    val path: String,
    val text: String,
)

class ConfiguredCodeView internal constructor(
    private val fixture: CodeInsightTestFixture,
    private val elementAtCaret: () -> PsiElement,
) {
    val editor: Editor
        get() = fixture.editor

    val file: PsiFile
        get() = fixture.file

    val xmakeFile: XMakeFile
        get() = file as XMakeFile

    val project: Project
        get() = fixture.project

    val caretOffset: Int
        get() = fixture.caretOffset

    val position: PsiElement
        get() = elementAtCaret()

    fun imports(): ImportLookupSubject =
        project.importsAt(xmakeFile)

    fun importsAt(place: PsiElement): ImportLookupSubject =
        project.importsAt(xmakeFile, place)

    fun importsAtCaret(): ImportLookupSubject =
        importsAt(position)

    fun identifiers(text: String): List<LuaIdentifier> =
        PsiTreeUtil.findChildrenOfType(xmakeFile, LuaIdentifier::class.java)
            .filter { it.text == text }
            .sortedBy { it.textOffset }

    fun identifiers(vararg names: String): List<LuaIdentifier> {
        val expected = names.toSet()
        return PsiTreeUtil.findChildrenOfType(xmakeFile, LuaIdentifier::class.java)
            .filter { it.text in expected }
            .sortedBy { it.textOffset }
    }

    fun identifierAtCaret(): LuaIdentifier {
        val leaf = position
        return requireNotNull(
            PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false)
                ?: leaf as? LuaIdentifier
        ) {
            "Expected identifier at caret offset $caretOffset"
        }
    }

    fun projectFile(path: String): PsiFile {
        val virtualFile = fixture.findFileInTempDir(path)
            ?: error("Expected project file `$path`")
        return PsiManager.getInstance(project).findFile(virtualFile)
            ?: error("Expected PSI file for `$path`")
    }

    fun addFile(path: String, text: String): PsiFile =
        fixture.addFileToProject(path, text.trimIndent())

    fun addLuaModule(path: String, vararg functions: String): PsiFile =
        addFile(
            path,
            functions.joinToString(separator = "\n\n") { name ->
                """
                function $name()
                end
                """.trimIndent()
            }
        )

    fun completeBasic(): CompletionView {
        fixture.completeBasic()
        return fixture.completionView()
    }

    fun format(): EditorView {
        WriteCommandAction.runWriteCommandAction(project) {
            CodeStyleManager.getInstance(project).reformat(file)
        }
        return fixture.editorView()
    }

    fun expandLiveTemplate(): EditorView {
        fixture.performEditorAction(IdeActions.ACTION_EXPAND_LIVE_TEMPLATE_BY_TAB)
        return fixture.editorView()
    }

    fun type(char: Char): EditorView {
        fixture.type(char)
        return fixture.editorView()
    }

    /** Renames what the caret is on the way the Rename action does: the action checks that the
     *  element the caret is on can be renamed before it hands it to the refactoring. */
    fun renameAtCaret(newName: String): EditorView {
        fixture.renameElementAtCaretUsingHandler(newName)
        return fixture.editorView()
    }

    fun foldings(): FoldingView {
        EditorTestUtil.buildInitialFoldingsInBackground(editor)
        fixture.doHighlighting()
        return FoldingView(editor.foldingModel.allFoldRegions.map { it.placeholderText })
    }

    fun view(): EditorView =
        fixture.editorView()
}

fun completionPlace(fixture: com.intellij.testFramework.fixtures.CodeInsightTestFixture): com.intellij.psi.PsiElement {
    // Temporary probe hook: the leaf the caret rests on after completion setup.
    return fixture.file.findElementAt(fixture.caretOffset)
        ?: fixture.file.findElementAt((fixture.caretOffset - 1).coerceAtLeast(0))
        ?: error("no element at caret")
}

class EditorView internal constructor(
    private val documentText: String,
    private val caretOffset: Int,
    private val selectionText: String?,
) {
    fun documentIs(expected: String, trimActual: Boolean = true): EditorView {
        val actual = if (trimActual) documentText.trim() else documentText
        assertEquals(expected.trimIndent(), actual)
        return this
    }

    /** Compares the whole document as it is. A last line that holds nothing but its indent is
     *  what Enter at the end of the file should leave, and trimIndent would drop it. */
    fun documentIsExactly(expected: String): EditorView {
        assertEquals(expected, documentText)
        return this
    }

    fun documentStartsWith(prefix: String, trimActual: Boolean = true): EditorView {
        val actual = if (trimActual) documentText.trim() else documentText
        assertTrue("Expected document to start with '$prefix':\n$actual", actual.startsWith(prefix))
        return this
    }

    fun documentEndsWith(suffix: String, trimActual: Boolean = true): EditorView {
        val actual = if (trimActual) documentText.trim() else documentText
        assertTrue("Expected document to end with '$suffix':\n$actual", actual.endsWith(suffix))
        return this
    }

    fun documentContains(fragment: String, trimActual: Boolean = false): EditorView {
        val actual = if (trimActual) documentText.trim() else documentText
        assertTrue("Expected document to contain '$fragment':\n$actual", actual.contains(fragment))
        return this
    }

    fun documentDoesNotContain(fragment: String, trimActual: Boolean = false): EditorView {
        val actual = if (trimActual) documentText.trim() else documentText
        assertFalse("Expected document not to contain '$fragment':\n$actual", actual.contains(fragment))
        return this
    }

    fun caretAt(expectedOffset: Int): EditorView {
        assertEquals(expectedOffset, caretOffset)
        return this
    }

    fun caretAfterFirst(text: String): EditorView {
        val index = documentText.indexOf(text)
        assertTrue("Expected document to contain '$text':\n$documentText", index >= 0)
        return caretAt(index + text.length)
    }

    fun selectionIs(expected: String): EditorView {
        assertEquals(expected, selectionText)
        return this
    }
}

class FoldingView internal constructor(
    private val placeholders: List<String>,
) {
    fun notEmpty(): FoldingView {
        assertTrue("Expected at least one fold region", placeholders.isNotEmpty())
        return this
    }

    fun shows(vararg expected: String): FoldingView {
        val missing = expected.filterNot { it in placeholders }
        if (missing.isNotEmpty()) {
            fail("Missing fold placeholders ${missing.joinToString()} in $placeholders")
        }
        return this
    }
}

class CompletionView internal constructor(
    val items: List<String>,
    private val elements: List<LookupElement>,
    private val documentText: String,
) {
    fun shows(vararg expected: String): CompletionView {
        val missing = expected.filterNot { it in items }
        if (missing.isNotEmpty()) {
            fail("Missing completion items ${missing.joinToString()} in $items")
        }
        return this
    }

    fun hides(vararg unexpected: String): CompletionView {
        val found = unexpected.filter { it in items }
        if (found.isNotEmpty()) {
            fail("Unexpected completion items ${found.joinToString()} in $items")
        }
        return this
    }

    fun startsWith(vararg first: String): CompletionView {
        assertEquals("Expected the completion to start with ${first.joinToString()} in $items", first.toList(), items.take(first.size))
        return this
    }

    fun showsWhere(predicate: (String) -> Boolean): CompletionView {
        assertTrue("Expected at least one completion item to match in $items", items.any(predicate))
        return this
    }

    fun empty(): CompletionView {
        assertTrue("Expected no completion items but got: $items", items.isEmpty())
        return this
    }

    fun item(lookupString: String): CompletionItemView {
        val matchingItems = elements.filter { it.lookupString == lookupString }
        assertEquals(
            "Expected exactly one completion item named '$lookupString' in $items",
            1,
            matchingItems.size,
        )
        return CompletionItemView(lookupString, matchingItems.single())
    }

    fun documentContains(fragment: String): CompletionView {
        assertTrue(
            "Expected completed document to contain '$fragment'; lookup items: $items;\n$documentText",
            documentText.contains(fragment),
        )
        return this
    }
}

private fun CodeInsightTestFixture.completionView(): CompletionView =
    CompletionView(
        items = lookupElementStrings.orEmpty(),
        elements = lookupElements.orEmpty().toList(),
        documentText = editor.document.text,
    )

private fun CodeInsightTestFixture.editorView(): EditorView =
    EditorView(
        documentText = editor.document.text,
        caretOffset = editor.caretModel.offset,
        selectionText = editor.selectionModel.selectedText,
    )

private fun CodeInsightTestFixture.selectCompletion(lookupString: String) {
    lookup?.let { lookup ->
        lookup.currentItem = lookup.items.single { it.lookupString == lookupString }
        finishLookup(Lookup.NORMAL_SELECT_CHAR)
    }
}

class CompletionItemView internal constructor(
    private val lookupString: String,
    private val element: LookupElement,
) {
    fun typeTextIs(expected: String): CompletionItemView {
        assertEquals(expected, presentation.typeText)
        return this
    }

    private val presentation: LookupElementPresentation
        get() {
            val presentation = LookupElementPresentation()
            element.renderElement(presentation)
            return presentation
        }
}

class ReferenceView(
    private val reference: PsiReference,
    private val declaration: (String) -> LuaIdentifier,
) {
    private var resolved: PsiElement? = null

    fun resolves(): PsiElement {
        val element = reference.resolve()
        assertNotNull("Expected reference '${reference.canonicalText}' to resolve", element)
        resolved = element
        return requireNotNull(element)
    }

    fun resolvesTo(name: String): PsiElement {
        val element = resolves()
        val actualName = when (element) {
            is PsiNameIdentifierOwner -> element.name
            is LuaIdentifier -> element.text
            else -> PsiTreeUtil.findChildOfType(element, LuaIdentifier::class.java)?.text ?: element.text
        }
        assertEquals(name, actualName)
        return element
    }

    fun resolvesNothing() {
        assertNull("Expected reference '${reference.canonicalText}' not to resolve", reference.resolve())
    }

    fun pointsTo(name: String) {
        pointsTo(declaration(name))
    }

    fun doesNotPointTo(name: String) {
        doesNotPointTo(declaration(name))
    }

    fun pointsTo(target: PsiElement) {
        assertTrue("Expected reference to point to '${target.text}'", reference.isReferenceTo(target))
    }

    fun doesNotPointTo(target: PsiElement) {
        assertFalse("Expected reference not to point to '${target.text}'", reference.isReferenceTo(target))
    }

    fun caretElement(): PsiElement = reference.element
}

class HighlightingView(
    private val documentText: String,
    private val caretOffset: Int,
    private val infos: List<HighlightInfo>,
) {
    fun errorAt(text: String): HighlightMessage =
        messageAt(text, HighlightSeverity.ERROR)

    fun semanticErrorAt(text: String): HighlightMessage =
        messageAt(text, HighlightSeverity.ERROR) { it.problemGroup?.problemName == XMakeSemanticProblemGroup.NAME }

    fun warningAt(text: String): HighlightMessage =
        messageAt(text, HighlightSeverity.WARNING)

    fun onlyErrorsAt(vararg texts: String) {
        onlyMessagesAt(HighlightSeverity.ERROR, texts.toList())
    }

    fun onlySemanticErrorsAt(vararg texts: String) {
        val actualTexts = infos
            .filter { it.problemGroup?.problemName == XMakeSemanticProblemGroup.NAME }
            .map { documentText.substring(it.startOffset, it.endOffset) }
            .sorted()
        assertEquals(texts.sorted(), actualTexts)
    }

    fun onlyWarningsAt(vararg texts: String) {
        onlyMessagesAt(HighlightSeverity.WARNING, texts.toList())
    }

    fun noErrors() {
        val errors = infos.filter { it.severity == HighlightSeverity.ERROR }
        assertTrue("Expected no errors: ${errors.map { it.description }}", errors.isEmpty())
    }

    fun noSemanticErrors() {
        val semantic = infos.filter { it.problemGroup?.problemName == XMakeSemanticProblemGroup.NAME }
        assertTrue(
            "Expected no XMake semantic errors: ${semantic.map { it.description }}",
            semantic.isEmpty(),
        )
    }

    fun errorsAre(expected: HighlightInfoType): HighlightingView {
        val wrong = infos.filter { it.severity == HighlightSeverity.ERROR && it.type != expected }
        assertTrue(
            "Expected every error to use $expected, actual: ${
                wrong.map { info -> info.description to info.type }
            }",
            wrong.isEmpty(),
        )
        return this
    }

    fun warningsAre(expected: HighlightInfoType): HighlightingView {
        val wrong = infos.filter { it.severity == HighlightSeverity.WARNING && it.type != expected }
        assertTrue(
            "Expected every warning to use $expected, actual: ${
                wrong.map { info -> info.description to info.type }
            }",
            wrong.isEmpty(),
        )
        return this
    }

    fun noWarnings() {
        val warnings = infos.filter { it.severity == HighlightSeverity.WARNING }
        assertTrue("Expected no warnings: ${warnings.map { it.description }}", warnings.isEmpty())
    }

    fun clean() {
        noErrors()
        noWarnings()
    }

    fun caretHas(expected: TextAttributesKey): HighlightingView {
        val matchingInfo = infosAtCaret.firstOrNull { info ->
            info.forcedTextAttributesKey == expected
        }

        if (matchingInfo == null) {
            fail(buildCaretFailureMessage(expected))
        }
        return this
    }

    fun caretDoesNotHave(vararg unexpected: TextAttributesKey): HighlightingView {
        unexpected.forEach { key ->
            assertFalse(
                "Did not expect ${key.externalName} at caret. Actual: ${infosAtCaret.map { it.forcedTextAttributesKey?.externalName }}",
                infosAtCaret.any { it.forcedTextAttributesKey == key },
            )
        }
        return this
    }

    fun caretHasError(): HighlightingView {
        assertTrue("Expected an error highlight at caret", infosAtCaret.any { it.severity == HighlightSeverity.ERROR })
        return this
    }

    fun caretHasMessage(expectedDescription: String): HighlightingView {
        val actualDescriptions = infosAtCaret.mapNotNull { it.description }
        assertTrue(
            "Expected diagnostic at caret: $expectedDescription, actual: $actualDescriptions",
            actualDescriptions.contains(expectedDescription),
        )
        return this
    }

    fun noMessageAtCaretStartingWith(prefix: String): HighlightingView {
        val matching = infosAtCaret.mapNotNull { it.description }.filter { it.startsWith(prefix) }
        assertTrue("Unexpected highlighting at caret starting with '$prefix': $matching", matching.isEmpty())
        return this
    }

    private fun onlyMessagesAt(severity: HighlightSeverity, expectedTexts: List<String>) {
        val actualTexts = infos
            .filter { it.severity == severity }
            .map { documentText.substring(it.startOffset, it.endOffset) }
            .sorted()
        assertEquals(expectedTexts.sorted(), actualTexts)
    }

    private fun messageAt(
        text: String,
        severity: HighlightSeverity,
        filter: (HighlightInfo) -> Boolean = { true },
    ): HighlightMessage {
        val matches = infos.filter { info ->
            info.severity == severity &&
                filter(info) &&
                documentText.substring(info.startOffset, info.endOffset) == text
        }
        assertTrue(
            "Expected ${severity.name} at '$text'. Actual ${severity.name} messages: ${
                infos.filter { it.severity == severity }.map { it.description }
            }",
            matches.isNotEmpty(),
        )
        return HighlightMessage(text, severity, matches.mapNotNull { it.description })
    }

    private val infosAtCaret: List<HighlightInfo>
        get() = infos.filter { it.startOffset <= caretOffset && caretOffset < it.endOffset }

    private fun buildCaretFailureMessage(expected: TextAttributesKey): String {
        if (infosAtCaret.isEmpty()) {
            return "No highlighting info at caret offset $caretOffset"
        }
        return "Expected ${expected.externalName}, actual: ${infosAtCaret.map { it.forcedTextAttributesKey?.externalName }}"
    }
}

class HighlightMessage(
    private val text: String,
    private val severity: HighlightSeverity,
    private val messages: List<String>,
) {
    fun contains(fragment: String) {
        assertTrue(
            "Expected ${severity.name} at '$text' to contain '$fragment'. Actual messages: $messages",
            messages.any { it.contains(fragment, ignoreCase = true) },
        )
    }
}
