package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.imports.ImportLookup

internal fun Project.testImportLookup(): ImportLookup =
    ImportLookup(this)
