package io.xmake.lang.xmake.ide.highlighting

import com.intellij.openapi.application.EDT
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Starts following the editors of a project's xmake.lua files. */
class XMakeScopePairHighlighterActivity : ProjectActivity {

    override suspend fun execute(project: Project) {
        withContext(Dispatchers.EDT) {
            project.service<XMakeScopePairHighlighter>()
        }
    }
}
