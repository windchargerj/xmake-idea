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
 * @file        Drvfs.kt
 *
 */

package io.xmake.utils.path

/** Translates a WSL drvfs path (/mnt/<drive>/...) to its Windows equivalent; every
 *  other spelling passes through unchanged. A Windows compiler visible from WSL
 *  appears under /mnt/<drive>/..., and running it locally in its Windows spelling is
 *  its native mode. */
fun drvfsToWindows(path: String): String {
    val match = WSL_DRVFS.matchEntire(path) ?: return path
    val drive = match.groupValues[1].uppercase()
    val rest = match.groupValues[2].replace('/', '\\')
    return drive + ":" + "\\" + rest
}

private val WSL_DRVFS = Regex("/mnt/([a-z])/(.+)")