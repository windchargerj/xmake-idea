package io.xmake.run.command

import io.xmake.project.toolkit.ToolkitInstallationKey
import java.util.concurrent.ConcurrentHashMap

/** The xmake installations a completed run proved cannot answer a listing form, kept so the
 *  fallback form runs without repeating the rejected command: these read `show` listings as
 *  plain output instead of `--json`, these answer template listings through the bundled lua
 *  exporter instead of `create --list`. Per IDE run. */
internal val PLAIN_LISTING_INSTALLATIONS = ConcurrentHashMap.newKeySet<ToolkitInstallationKey>()

internal val EXPORTER_LISTING_INSTALLATIONS = ConcurrentHashMap.newKeySet<ToolkitInstallationKey>()
