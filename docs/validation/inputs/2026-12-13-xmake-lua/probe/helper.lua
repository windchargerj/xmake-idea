local function setup()
    add_defines("FROM_HELPER")
end
target("demo")
    set_kind("phony")
    setup()
    on_load(function(t)
        print("helper",t:name(),t:get("defines"))
        local function f(nx) nx() end
        f(function() print("cb-ok") end)
        repeat local done = true until done
        print("bits", 1 | 2 & 4, (function() return 2 & 1 == 0 end)())
    end)
