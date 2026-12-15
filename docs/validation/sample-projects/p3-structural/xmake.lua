-- P3: all six structural domains + namespace nesting + _end pairing
set_project("p3-structural")

-- [target]
target("p3-target")
    set_kind("binary")
    add_files("src/main.c")
    set_default(true)
    add_rules("p3.rule")
    on_load(function (target)
        print(target:name())
    end)
target_end()

-- [option]
option("p3-option")
    set_default(false)
    set_values(true, false)
    set_showmenu(true)
option_end()

-- [package]
package("p3-package")
    set_kind("library")
    set_homepage("https://example.com/p3")
    set_description("p3 sample package")
    set_license("MIT")
    on_install(function (package)
        import("package.tools.xmake").install(package)
    end)
    on_test(function (package)
        assert(package:has_cfuncs("p3func", {includes = "p3.h"}))
    end)
package_end()

-- [rule]
rule("p3.rule")
    set_extensions(".p3in")
    on_build_file(function (target, sourcefile, opt)
        print("building " .. sourcefile)
    end)
rule_end()

-- [task]
task("p3-task")
    set_category("plugin")
    set_menu({ projectdir = "." }, "p3 task", "Run the p3 sample task")
    on_run(function ()
        print("running p3-task")
    end)
task_end()

-- [toolchain]
toolchain("p3-toolchain")
    set_homepage("https://example.com/toolchain")
    set_description("p3 sample toolchain")
    set_toolset("cc", "gcc")
    set_toolset("cxx", "g++")
    on_check(function (toolchain)
        return true
    end)
toolchain_end()

-- [namespace] with nested configuration domain and nested namespace
namespace("p3")
    target("nested")
        set_kind("phony")
        add_deps("p3-target")
    target_end()

    namespace("inner")
        option("inner.opt")
            set_default("x")
            set_values("x", "y")
        option_end()
    namespace_end()
namespace_end()
