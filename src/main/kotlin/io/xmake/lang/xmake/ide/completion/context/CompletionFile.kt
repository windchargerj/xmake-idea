package io.xmake.lang.xmake.ide.completion.context

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import io.xmake.lang.xmake.language.XMakeFile

/** The project's `XMakeFile` a completion reads: the file itself, or the one the project
 *  holds for the virtual file of a copy that is no `XMakeFile`. Null where there is none. */
internal fun completionFileOf(project: Project, file: PsiFile?): XMakeFile? =
    when (file) {
        is XMakeFile -> file
        null -> null
        else -> file.virtualFile?.let { PsiManager.getInstance(project).findFile(it) as? XMakeFile }
    }
