package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.util.ModificationTracker
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile

/** The content of one file as a CachedValue sees it: the value survives every other change in
 *  the project, and goes when the file itself changes. A document open for the file carries
 *  its unsaved text, so its changes count as the file's. */
internal fun VirtualFile.contentOf(): ModificationTracker =
    ModificationTracker {
        val document = FileDocumentManager.getInstance().getDocument(this)
        modificationStamp * 1000003L + (document?.modificationStamp ?: 0L)
    }

internal fun PsiFile.contentOf(): ModificationTracker =
    ModificationTracker { modificationStamp }
