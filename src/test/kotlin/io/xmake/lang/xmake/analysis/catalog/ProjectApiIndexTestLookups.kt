package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import com.intellij.openapi.project.Project

internal fun Project.testProjectApiIndex(): ProjectApiIndex = xmakeAnalysis.catalog as ProjectApiIndex
