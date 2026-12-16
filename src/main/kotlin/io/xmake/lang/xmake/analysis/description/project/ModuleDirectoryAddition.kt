package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals

/** Resolve paths only when module lookup needs them, relative to the file that added them. */
internal class ModuleDirectoryAddition(private val source: VirtualFile, private val call: LuaFunctionCall) {
    fun directories(): List<VirtualFile> = buildList {
        val base = source.parent ?: return@buildList
        val toolchains = call.calleeName == "add_toolchaindirs"
        for (argument in call.arguments) {
            ProgressManager.checkCanceled()
            val path = LuaStaticStringLiterals.exactUnescapedStaticContentText(argument) ?: continue
            if ("$(" in path || ':' in path || path.startsWith('/') || path.startsWith('\\')) continue
            val directory = base.findFileByRelativePath(path)?.takeIf { it.isValid && it.isDirectory } ?: continue
            if (toolchains) {
                for (child in directory.children) {
                    ProgressManager.checkCanceled()
                    if (!child.isValid || !child.isDirectory) continue
                    child.findChild("modules")?.takeIf { it.isDirectory }?.let { add(it) }
                }
            } else {
                add(directory)
            }
        }
    }
}
