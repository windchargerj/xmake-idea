-- P4: script-heavy project (hooks + import forms + _super chain)
set_project("p4-script-heavy")
add_moduledirs("modules")
add_rules("p4rule", "p4rule2")

includes("rules/myrule.lua")

target("p4app")
    set_kind("binary")
    add_files("src/main.c")
    add_files("src/gen/*.p4in")

    on_load(function (target)
        import("p4modules.helper")
        helper.setup(target)
    end)

    on_config(function (target)
        import("core.project.config", {alias = "cfg"})
        print(cfg.mode())
    end)

    before_build(function (target)
        os.mkdir("$(buildir)/gen")
    end)

    on_build(function (target, opt)
        import("core.base.option")
        print("building p4app")
    end)

    after_build(function (target)
        os.cp(target:targetfile(), "$(projectdir)/out/")
    end)

    before_build_file(function (target, sourcefile, opt)
        print("pre " .. sourcefile)
    end)

    on_link(function (target, opt)
        import(".localhelper")
        localhelper.hint()
    end)

    before_run(function (target)
        print("pre-run")
    end)

    on_run(function (target)
        print("run p4app")
    end)

    after_run(function (target)
        print("post-run")
    end)

    on_package(function (target, packagedir)
        os.cp(target:targetfile(), packagedir)
    end)

    before_install(function (target)
        print("pre-install")
    end)

    on_install(function (target)
        print("install p4app")
    end)

    after_test(function (target)
        print("post-test")
    end)

    on_test(function (target)
        import("core.base.task", {anonymous = true})
        print("test p4app")
    end)
target_end()

-- long-bracket string used as hook body documentation
local doc = [[
p4 covers:
  import alias/rootdir/anonymous/try/nocache
  before_/after_ variants
]]
print(doc)
