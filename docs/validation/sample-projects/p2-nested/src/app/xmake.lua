-- P2 src/app: option + has_config + add_deps
option("use-zlib")
    set_default(true)
    set_values(true, false)
    set_showmenu(true)
    set_description("enable zlib support")
option_end()

target("app")
    set_kind("binary")
    add_files("main.c")
    add_deps("libmath")
    if has_config("use-zlib") then
        add_defines("USE_ZLIB")
    end
    on_load(function (target)
        print("app loaded: " .. target:name())
    end)
target_end()
