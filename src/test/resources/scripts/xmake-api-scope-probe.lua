-- xmake-api-scope-probe.lua -- which API names xmake's interpreter accepts in each scope kind
-- usage: xmake lua xmake-api-scope-probe.lua   (from an empty directory, no project needed)
-- For every name the interpreter knows, the probe sets the current scope kind and asks the
-- interpreter's own lookup (_PUBLIC[name]). An API generated for the root scope (its definition
-- type is not "custom") is then called with no arguments inside the scope: xmake raises
-- "... cannot be called in <kind>() ..." before it looks at the arguments. Nothing else is
-- called, because calling the other root APIs changes the very state being probed.

function main(...)
    local g = debug.global()
    local _pcall = g.pcall
    local _pairs = g.pairs
    local _ipairs = g.ipairs
    local _type = type
    local json = import("core.base.json", {try = true, anonymous = true})

    local core_project = debug.require("project/project")
    local interp = core_project.interpreter()
    local priv = interp._PRIVATE
    local scopes = priv._SCOPES
    local definitions = interp:api_definitions()
    local kinds = {"target", "option", "rule", "task", "toolchain", "package"}

    local universe, seen, modules = {}, {}, {}
    local function add(name)
        if not seen[name] then
            seen[name] = true
            universe[#universe + 1] = name
        end
    end
    for _, apis in _pairs(priv._APIS or {}) do
        for name in _pairs(apis) do add(name) end
    end
    for name in _pairs(priv._ROOTAPIS or {}) do add(name) end
    for name, value in _pairs(interp._PUBLIC) do
        add(name)
        if _type(value) == "table" then modules[#modules + 1] = name end
    end
    g.table.sort(universe)
    g.table.sort(modules)

    local function generatedForRoot(name)
        local apitype = definitions[name]
        return apitype ~= nil and apitype ~= "custom"
    end

    local function probe(place, kind)
        scopes._CURRENT = place
        scopes._CURRENT_KIND = kind
        local accepted, refused = {}, {}
        for _, name in _ipairs(universe) do
            local value = interp._PUBLIC[name]
            if value ~= nil then
                local guarded = false
                if kind and generatedForRoot(name) then
                    scopes._CURRENT = place
                    scopes._CURRENT_KIND = kind
                    local ok, err = _pcall(value)
                    guarded = (not ok) and tostring(err):find("cannot be called in", 1, true) ~= nil
                end
                if guarded then
                    refused[#refused + 1] = name
                else
                    accepted[#accepted + 1] = name
                end
            end
        end
        scopes._CURRENT = nil
        scopes._CURRENT_KIND = nil
        return accepted, refused
    end

    local result = {root_scope_kind = tostring(priv._ROOTSCOPE), scopes = {}, refused = {}, modules = modules}
    local ok, err = _pcall(function()
        result.scopes.root = probe(nil, nil)
        for _, kind in _ipairs(kinds) do
            local names, refused = probe({}, kind)
            result.scopes[kind] = names
            result.refused[kind] = refused
        end
    end)
    result.universe = #universe
    if not ok then
        result.errors = {tostring(err)}
    end
    print(json.encode(result))
end
