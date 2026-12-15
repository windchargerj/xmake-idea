package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressManager

/** What every reference resolver of the package asserts before it reads: the read lock is
 *  held and the progress is alive. */
internal fun assertReadAccessAndNotCanceled() {
    ApplicationManager.getApplication().assertReadAccessAllowed()
    ProgressManager.checkCanceled()
}
