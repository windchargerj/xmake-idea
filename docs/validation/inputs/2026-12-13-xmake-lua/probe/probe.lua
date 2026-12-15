function main()
    print(_VERSION)
    local cap = import("helpers", {["alias"]="lib"})
    print("alias",type(lib),type(helpers),type(cap),lib.hello(),cap())
    inherit("helpers")
    print("inherit",type(_super),_super.hello(),hello())
end
