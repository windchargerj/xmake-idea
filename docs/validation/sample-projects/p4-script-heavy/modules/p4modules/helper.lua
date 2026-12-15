-- P4 module imported as p4modules.helper (add_moduledirs root)
function setup(target)
    print("setup " .. target:name())
end

local function internal()
    return 42
end

return {
    setup = setup,
    internal = internal,
}
