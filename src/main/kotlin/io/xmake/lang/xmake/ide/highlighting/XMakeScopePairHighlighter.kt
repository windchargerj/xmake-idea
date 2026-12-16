package io.xmake.lang.xmake.ide.highlighting

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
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
import io.xmake.lang.xmake.analysis.context.ScopePairs
import io.xmake.lang.xmake.catalog.XMakeCatalogListener
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.lang.xmake.language.xmakeCatalogSource
import java.util.concurrent.atomic.AtomicBoolean

// Match the platform's brace layer without depending on its internal handler.
private const val SCOPE_PAIR_LAYER = HighlighterLayer.LAST + 1

/** Highlights the two calls that open and close a scope when the caret is on either, the way the
 *  editor's own brace highlighting does for brackets and block keywords. The pair comes from the
 *  model of the scopes and never from the lexer, which stays the lexer of plain Lua. */
@Service(Service.Level.PROJECT)
class XMakeScopePairHighlighter(private val project: Project) : FileEditorManagerListener, Disposable {

    private val attachments = mutableListOf<Attachment>()
    private val listening = AtomicBoolean(false)
    // Built before the first attach: that one may register it with the catalog.
    private val catalogListener = XMakeCatalogListener { followCatalog() }

    init {
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, this)
        FileEditorManager.getInstance(project).allEditors.forEach(::attach)
    }

    /** The pair is read from the scope model, and the scope model reads the catalog. Another
     *  answer changes the pair while the document and the caret stay as they are. The answer
     *  is told on the thread that recorded it; the markup of an editor is read and written on
     *  the UI thread. */
    private fun followCatalog() {
        ApplicationManager.getApplication().invokeLater({
            ReadAction.run<Throwable> { attachments.forEach { it.update() } }
        }, ModalityState.any())
    }

    override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
        source.getEditors(file).forEach(::attach)
    }

    override fun fileClosed(source: FileEditorManager, file: VirtualFile) {
        val closed = attachments.filter { it.file == file }
        attachments.removeAll(closed.toSet())
        closed.forEach(Disposer::dispose)
    }

    override fun dispose() {
        if (listening.get() && !project.isDisposed) {
            project.xmakeCatalogSource.removeCatalogListener(catalogListener)
        }
        attachments.forEach(Disposer::dispose)
    }

    private fun attach(fileEditor: FileEditor) {
        if (!XMakeFileType.isFileOfType(fileEditor.file)) return
        (fileEditor as? TextEditor)?.editor?.let(::attach)
    }

    /** Follows the caret of one editor of an xmake.lua. The catalog is asked for its changes
     *  from the first editor on, so that a project with none open never asks for the catalog. */
    internal fun attach(editor: Editor, file: VirtualFile? = editor.virtualFile) {
        if (attachments.any { it.editor === editor }) return
        if (listening.compareAndSet(false, true)) {
            project.xmakeCatalogSource.addCatalogListener(catalogListener)
        }
        Attachment(editor, file).let { attachment ->
            attachments += attachment
            Disposer.register(this, attachment)
        }
    }

    private inner class Attachment(val editor: Editor, val file: VirtualFile?) :
        CaretListener, DocumentListener, Disposable {

        private val highlighters = mutableListOf<RangeHighlighter>()
        private var disposed = false

        init {
            editor.caretModel.addCaretListener(this)
            editor.document.addDocumentListener(this, this)
        }

        override fun caretPositionChanged(event: CaretEvent) = update()

        override fun documentChanged(event: DocumentEvent) = update()

        /** Clear stale offsets immediately. Several callbacks can run for one commit, so each
         *  replaces the previous marks using the current caret and catalog. */
        fun update() {
            if (disposed) return
            clear()
            val documents = PsiDocumentManager.getInstance(project)
            documents.performForCommittedDocument(editor.document) { highlight(documents) }
        }

        private fun highlight(documents: PsiDocumentManager) {
            if (disposed) return
            clear()
            val psiFile = documents.getPsiFile(editor.document) as? XMakeFile ?: return
            // Only a parsed pair qualifies. Recovered or still-open regions get no marks.
            val pair = ScopePairs.at(psiFile, editor.caretModel.offset) ?: return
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
            editor.caretModel.removeCaretListener(this)
            clear()
        }
    }
}
