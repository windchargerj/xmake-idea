/*!A Xmake integration in IntelliJ IDEA/Clion
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Copyright (C) 2015-present, Xmake Open Source Community.
 *
 * @author      ruki
 * @file        XMakeFileType.kt
 *
 */
package io.xmake.lang.xmake.language

import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.icons.XMakeIcons
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import javax.swing.Icon
import org.jetbrains.annotations.Contract

/** The project description file, bound to its one name whatever its case: xmake looks the file
 *  up through the file system. The analysis reads every file of this type as one whole
 *  description scope, the role xmake gives a file by loading it as one (`includes`,
 *  `add_subdirs`, `interpreter.api_builtin_includes`) and never by its name; a module a script
 *  imports runs sandboxed. Another `.lua` file stays out of the type until the analysis knows a
 *  file's role. */
object XMakeFileType : LanguageFileType(XMakeLanguage) {
    val INSTANCE = XMakeFileType

    override fun getName(): String = XMAKE_LUA_FILE_NAME

    override fun getDescription(): String = "XMake Lua file"

    override fun getDefaultExtension(): String = "lua"

    override fun getIcon(): Icon = XMakeIcons.XMAKE

    override fun getDisplayName(): String = "XMake Lua"

    @Contract("null->false")
    fun isFileOfType(file: VirtualFile?): Boolean {
        return file != null && FileTypeManager.getInstance().isFileOfType(file, XMakeFileType)
    }

}
