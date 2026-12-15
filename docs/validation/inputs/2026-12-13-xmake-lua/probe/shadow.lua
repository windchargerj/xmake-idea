local real_target = target
local function target(x) print("shadow", x) end
target("ghost")
real_target("real")
    set_kind("phony")
