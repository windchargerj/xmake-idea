function main()
    local t = import("tablet", {anonymous=true})
    print("surface",type(t),type(t.answer),type(t.inner),type(t.plain))
    local x = {}
    local function factory() return x end
    factory().value = 1
    print("assign", x.value)
end
