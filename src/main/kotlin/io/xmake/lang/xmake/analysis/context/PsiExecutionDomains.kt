package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.lookup.DomainState

/** All execution regions and diagnostics in this file, independent of a query position. */
internal fun PsiFile.xmakeScopes(): FileScope =
    withScopeSnapshot { _, snapshot -> snapshot.fileScope }

/** The execution state includes the scope opened by the statement at this position. */
internal fun PsiElement.domainState(): DomainState =
    withScopeSnapshot { _, snapshot -> snapshot.fileScope.stateAt(textRange.startOffset) }

internal fun PsiFile.domainStateAt(offset: Int): DomainState =
    withScopeSnapshot { _, snapshot -> snapshot.fileScope.stateAt(offset.coerceIn(0, textLength)) }

/** A script hook can be inside a configuration even while it executes in the script domain. */
internal fun PsiElement.enclosingConfigurationRegion(): DomainRegion? =
    withScopeSnapshot { _, snapshot -> snapshot.fileScope.enclosingConfigurationRegion(textRange.startOffset) }
