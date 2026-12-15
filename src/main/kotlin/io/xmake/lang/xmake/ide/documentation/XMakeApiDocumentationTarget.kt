package io.xmake.lang.xmake.ide.documentation

import com.intellij.model.Pointer
import com.intellij.openapi.project.Project
import com.intellij.platform.backend.documentation.DocumentationResult
import com.intellij.platform.backend.documentation.DocumentationTarget
import com.intellij.platform.backend.presentation.TargetPresentation
import io.xmake.lang.xmake.catalog.api.ApiModel

internal class XMakeApiDocumentationTarget(
    private val api: ApiModel,
    private val xmakeVersion: String?,
    private val project: Project? = null,
) : DocumentationTarget {

    override fun computeDocumentation(): DocumentationResult =
        DocumentationResult.documentation(buildHtml())

    override fun computePresentation(): TargetPresentation =
        TargetPresentation.builder(api.fullName).presentation()

    override fun createPointer(): Pointer<out DocumentationTarget> =
        Pointer.hardPointer(this)

    internal fun buildHtml(): String = XMakeApiDocumentationHtml.of(api, xmakeVersion, project)

    override fun toString(): String = "XMakeApiDocumentation(${api.fullName})"
}
