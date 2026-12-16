package io.xmake.lang.xmake.analysis.lookup

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ModulePath

internal sealed interface VisibleSymbol {
    val value: InferredValue?
    val inferredType: XMakeType? get() = value?.type

    data class LuaBinding(
        val declaration: LuaIdentifier,
        override val value: InferredValue? = null
    ) : VisibleSymbol

    data class ImportedModule(
        val name: String,
        val binding: ImportedModuleBinding,
        private val importCall: SmartPsiElementPointer<PsiElement>?,
    ) : VisibleSymbol {
        val modulePath get() = binding.modulePath
        override val value = InferredValue(binding)

        @get:RequiresReadLock
        val declaration: PsiElement?
            get() {
                ApplicationManager.getApplication().assertReadAccessAllowed()
                val pointer = importCall ?: return null
                if (pointer.project.isDisposed) return null
                return pointer.element?.takeIf { it.isValid && it.project === pointer.project }
            }
    }

    sealed interface Api : VisibleSymbol {
        val api: ApiModel
        override val value: InferredValue? get() = null
    }

    data class InheritedApi(val name: String, override val api: ApiModel) : Api

    data class BuiltinApi(override val api: ApiModel) : Api

    data class BuiltinModule(val modulePath: ModulePath) : VisibleSymbol {
        override val value = InferredValue(XMakeType.Module(modulePath))
    }
}
