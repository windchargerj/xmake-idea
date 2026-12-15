package io.xmake.lang.xmake.ide.folding

import io.xmake.lang.XMakeTestCase

class XMakeLuaFoldingBuilderTest : XMakeTestCase() {

    fun testBuildsConfigurationFoldRegionForTargetBlock() {
        code {
            """
            target("demo")
                set_kind("binary")
                add_files("src/*.c")
            target_end()
            """
        }.folding {
            notEmpty()
            shows("target(\"demo\")")
        }
    }

    fun testBuildsFoldRegionForNamespaceBlock() {
        code {
            """
            namespace("demo")
                target("app")
                    add_files("src/main.cpp")
                target_end()
            namespace_end()
            """
        }.folding {
            shows("namespace(\"demo\")", "target(\"app\")")
        }
    }

    fun testBuildsFoldRegionForDynamicNamespaceProjection() {
        code {
            """
            local ns = "demo"
            namespace(ns)
                target("app")
                    add_files("src/main.cpp")
                target_end()
            namespace_end()
            """
        }.folding {
            shows("namespace()", "target(\"app\")")
        }
    }
}
