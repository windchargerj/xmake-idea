-- P5 cycle A: includes B which includes A again
target("p5a")
    set_kind("phony")
    add_deps("p5b")
target_end()

includes("../b/xmake.lua")
