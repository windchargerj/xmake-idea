package io.xmake.project.language

import com.intellij.util.messages.Topic

/** Told once a refresh recorded an outcome that differs from the one before; the platform
 *  topic lives above the pure catalog model. */
object XMakeCatalogRefreshed {
    fun interface Listener {
        fun catalogsRefreshed()
    }

    @Topic.ProjectLevel
    val TOPIC: Topic<Listener> = Topic.create("XMake catalogs refreshed", Listener::class.java)
}
