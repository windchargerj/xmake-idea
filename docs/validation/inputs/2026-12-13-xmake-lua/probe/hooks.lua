target("one")
    set_kind("phony")
    on_load(function(t)
        local name = 5
        print("target",t:name(),name)
        if false then import("core.base.json") end
        print("branch", type(json))
        import("core.base.json",{["alias"]="lib"})
        print("alias",type(lib),type(json))
        inherit("core.base.json")
        print("inherit", type(_super),type(_super.encode))
        local a=t
        a=1
        print("after",type(a))
        local f=function() print("f called") end
        f()
    end)
target("two")
    set_kind("phony")
    on_load(function(t)
        import("core.base.json",{inherit=true,anonymous=true})
        print("anon", type(_super),type(encode))
    end)
