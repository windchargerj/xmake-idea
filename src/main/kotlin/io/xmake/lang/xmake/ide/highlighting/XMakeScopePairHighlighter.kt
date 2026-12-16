package io.xmake.lang.xmake.ide.highlighting

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.readAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import io.xmake.lang.xmake.analysis.scopes.ScopePair
import io.xmake.lang.xmake.analysis.scopes.ScopePairs
import io.xmake.lang.xmake.catalog.XMakeCatalogListener
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.lang.xmake.language.xmakeCatalogSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SCOPE_PAIR_LAYER = HighlighterLayer.LAST + 1

/** Each split editor owns its own caret, pending lookup and pair of marks. */
@Service(Service.Level.PROJECT)
class XMakeScopePairHighlighter(
    private val project: Project,
    private val scope: CoroutineScope,
) : FileEditorManagerListener, Disposable {

    private val attachments = mutableMapOf<Editor, Attachment>()
    private var catalog: XMakeCatalogSource? = null

    // Catalog notifications may arrive on a worker thread without a document change.
    private val catalogListener = XMakeCatalogListener {
        scope.launch(Dispatchers.EDT) { attachments.values.forEach { it.update() } }
    }

    init {
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, this)
        EditorFactory.getInstance().addEditorFactoryListener(object : EditorFactoryListener {
            // A split can create a second editor without opening the file again.
            override fun editorCreated(event: EditorFactoryEvent) {
                val editor = event.editor
                if (editor.project !== project || editor.editorKind != EditorKind.MAIN_EDITOR) return
                if (attachments.keys.any { it.document === editor.document }) attach(editor)
            }

            override fun editorReleased(event: EditorFactoryEvent) {
                val attachment = attachments.remove(event.editor) ?: return
                Disposer.dispose(attachment)
                if (attachments.isEmpty()) stopListening()
            }
        }, this)
        FileEditorManager.getInstance(project).allEditors.forEach(::attach)
    }

    override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
        source.getAllEditors(file).forEach(::attach)
    }

    private fun attach(fileEditor: FileEditor) {
        if (fileEditor is TextEditor && XMakeFileType.isFileOfType(fileEditor.file)) attach(fileEditor.editor)
    }

    internal fun attach(editor: Editor) {
        if (editor.isDisposed || editor in attachments) return
        if (attachments.isEmpty()) {
            catalog = project.xmakeCatalogSource.also { it.addCatalogListener(catalogListener) }
        }
        val attachment = Attachment(editor)
        attachments[editor] = attachment
        Disposer.register(this, attachment)
        attachment.update()
    }

    private fun stopListening() {
        catalog?.removeCatalogListener(catalogListener)
        catalog = null
    }

    override fun dispose() {
        stopListening()
        attachments.clear()
    }

    private inner class Attachment(private val editor: Editor) : CaretListener, DocumentListener, Disposable {
        private val document = editor.document
        private val documents = PsiDocumentManager.getInstance(project)
        private val highlighters = mutableListOf<RangeHighlighter>()
        private var lookup: Job? = null
        private var waitingForCommit = false
        private var disposed = false

        init {
            editor.caretModel.addCaretListener(this, this)
            document.addDocumentListener(this, this)
        }

        override fun caretPositionChanged(event: CaretEvent) = update()

        override fun documentChanged(event: DocumentEvent) = update()

        fun update() {
            if (disposed || editor.isDisposed) return
            lookup?.cancel()
            clear()
            if (waitingForCommit) return

            // One callback per pending commit reads the latest caret, including moves during typing.
            waitingForCommit = true
            documents.performForCommittedDocument(document) {
                waitingForCommit = false
                if (!disposed && !editor.isDisposed) findPair()
            }
        }

        private fun findPair() {
            val offset = editor.caretModel.offset
            val stamp = document.modificationStamp
            lookup = scope.launch {
                val pair = readAction {
                    if (document.modificationStamp != stamp || !documents.isCommitted(document)) return@readAction null
                    val file = documents.getPsiFile(document) as? XMakeFile ?: return@readAction null
                    ScopePairs.at(file, offset)
                } ?: return@launch

                withContext(Dispatchers.EDT) {
                    if (disposed || editor.isDisposed || document.modificationStamp != stamp) return@withContext
                    if (editor.caretModel.offset == offset) highlight(pair)
                }
            }
        }

        private fun highlight(pair: ScopePair) {
            for (range in listOf(pair.opening, pair.closing)) {
                highlighters += editor.markupModel.addRangeHighlighter(
                    CodeInsightColors.MATCHED_BRACE_ATTRIBUTES,
                    range.startOffset,
                    range.endOffset,
                    SCOPE_PAIR_LAYER,
                    HighlighterTargetArea.EXACT_RANGE,
                )
            }
        }

        private fun clear() {
            highlighters.forEach { editor.markupModel.removeHighlighter(it) }
            highlighters.clear()
        }

        override fun dispose() {
            disposed = true
            lookup?.cancel()
            clear()
        }
    }
}
