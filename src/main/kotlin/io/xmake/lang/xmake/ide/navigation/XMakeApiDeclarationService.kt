package io.xmake.lang.xmake.ide.navigation

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.api.ApiModel

@Service(Service.Level.PROJECT)
class XMakeApiDeclarationService(private val project: Project) {

    @Volatile private var cachedIndex: SyntheticApiDeclarationIndex? = null

    private val lock = Any()
    private val apiSemantics: ProjectApiSemantics get() = project.xmakeApi

    fun syntheticDeclaration(api: ApiModel): XMakeSyntheticApiDeclaration? =
        currentIndex().syntheticDeclaration(api.fullName)

    fun isSyntheticApiDeclaration(element: PsiElement?): Boolean =
        element is XMakeSyntheticApiDeclaration &&
            element.project === project &&
            element.isValid

    fun syntheticApiFullName(element: PsiElement?): String? =
        (element as? XMakeSyntheticApiDeclaration)
            ?.takeIf { it.project === project && it.isValid }
            ?.fullName

    private fun currentIndex(): SyntheticApiDeclarationIndex {
        val generation = apiModificationCount()
        cachedIndex?.takeIf { it.generation == generation }?.let { return it }

        return synchronized(lock) {
            val snapshot = apiSemantics.apiDeclarationSnapshot()
            cachedIndex?.takeIf { it.generation == snapshot.modificationCount }?.let { return@synchronized it }
            val index = SyntheticApiDeclarationIndex.build(
                project = project,
                apis = snapshot.models,
                generation = snapshot.modificationCount,
                isGenerationCurrent = ::isCurrentGeneration,
            )
            cachedIndex = index
            index
        }
    }

    private fun isCurrentGeneration(generation: Long): Boolean =
        !project.isDisposed &&
            apiModificationCount() == generation

    private fun apiModificationCount(): Long =
        apiSemantics.apiModificationTracker.modificationCount

    companion object {
        const val SYNTHETIC_FILE_NAME = SYNTHETIC_API_DECLARATION_FILE_NAME
    }
}
