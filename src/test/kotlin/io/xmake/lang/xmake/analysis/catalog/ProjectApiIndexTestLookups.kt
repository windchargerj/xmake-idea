package io.xmake.lang.xmake.analysis.catalog

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project

internal fun Project.testProjectApiIndex(): ProjectApiIndex = service()
