-- P2 src/lib: static lib + is_plat branches
target("libmath")
    set_kind("static")
    add_files("math.c")
    if is_plat("windows") then
        add_defines("MATH_WINDOWS")
    elseif is_plat("linux", "macosx") then
        add_defines("MATH_UNIX")
    else
        add_defines("MATH_OTHER")
    end
target_end()
