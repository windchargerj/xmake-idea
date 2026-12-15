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
 * @file        XMakeLanguage.kt
 *
 */
package io.xmake.lang.xmake.language

import com.intellij.lang.Language
import io.xmake.lang.lua.parser.LuaElementTypes

object XMakeLanguage : Language("xmake.lua") {
    private fun readResolve(): Any = XMakeLanguage
    val INSTANCE: XMakeLanguage = XMakeLanguage
    internal val elementTypes = LuaElementTypes.defineFor(this)

    override fun getDisplayName(): String = "XMake Lua"
}
