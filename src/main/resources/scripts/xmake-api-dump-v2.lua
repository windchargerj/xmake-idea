-- dump_v2.lua -- xmake runtime API dump (v2, evidence-based design)
-- usage: xmake lua dump_v2.lua   (in the directory of the project: project_scope_kinds and
--                                  description_files are read from the description xmake loads there)
-- api lists      : official plugins/show/lists/apis.lua -> apis() where the xmake in use
--                  ships it, otherwise the same enumeration through the raw modules
-- extras         : runtime_api_registrations, param signatures, version,
--                  value_enumerations (with the toolchains' runtimes), builtin_rules,
--                  api_value_checks, project_scope_kinds, engine_capabilities, install_layout,
--                  policies, description_files
-- degradation    : every source pcall-wrapped, per-source ok/error/elapsed

function main(...)
    local g = debug.global()
    local _pcall  = g.pcall
    local _pairs  = g.pairs
    local _ipairs = g.ipairs
    local _type   = type
    local _sort   = table.sort
    local _concat = table.concat
    local _insert = table.insert
    local _clock  = g.os.clock

    local result = {schema_version = 2, sources = {}, apis = {}, params = {}}
    local errors = {}
    local okjson, json = _pcall(import, "core.base.json", {try = true, anonymous = true})
    if not okjson or _type(json) ~= "table" or not json.encode then
        print("FATAL: core.base.json unavailable")
        return
    end

    -- pcall'd + timed source runner
    local function safe(name, fn)
        local t0 = _clock()
        local ok, res = _pcall(fn)
        local el = _clock() - t0
        if ok then
            result.sources[name] = {ok = true, elapsed_sec = math.floor(el * 1000) / 1000}
        else
            result.sources[name] = {ok = false, elapsed_sec = math.floor(el * 1000) / 1000}
            errors[#errors + 1] = name .. ": " .. tostring(res):gsub("%c+", " "):sub(1, 160)
        end
        return ok, res
    end

    -- debug.getinfo("u") + debug.getlocal parameter extraction (Lua 5.4)
    local function paraminfo(f)
        if _type(f) ~= "function" then return nil end
        local info = debug.getinfo(f, "u")
        if not info then return nil end
        local params = {}
        for i = 1, info.nparams do
            local n = debug.getlocal(f, i)
            params[#params + 1] = n
        end
        return {nparams = info.nparams, vararg = info.isvararg == true or info.isvararg == 1,
                params = params, cfunc = false}
    end

    -- the public functions of a table: what `pairs` sees without the underscores
    local function publicFunctions(value)
        local names = {}
        for k, v in _pairs(value) do
            if _type(v) == "function" and not k:startswith("_") then names[#names + 1] = k end
        end
        return names
    end

    -- a module as xmake's own require loads it, behind its sandbox name (`core.project.target`
    -- is `project/target`). The sandbox interface of these modules shows a script only what
    -- it may call: no `apis`, no `new`, and in older xmake not the built-in module tables.
    local function rawModule(name)
        local module = debug.require(name)
        assert(_type(module) == "table", name .. " not found")
        return module
    end

    -- [S1] the seven API lists, all of them or none: a name judged against half a catalog
    -- is judged wrong. xmake's own enumeration (plugins/show/lists/apis.lua) answers where
    -- the version ships it; an older version gets the same enumeration through the raw
    -- modules, which every version has.

    -- the built-in module table of the interpreter or of the sandbox: the functions it
    -- adds to a scope and the public functions of the modules it adds
    local function builtinModuleLists(modulename)
        local module = rawModule(modulename)
        local builtin = module.builtin_modules or module._builtin_modules
        assert(_type(builtin) == "function", modulename .. " names no builtin_modules")
        local functions_, members = {}, {}
        for name, value in _pairs(builtin()) do
            if name ~= "pairs" and name ~= "ipairs" then
                if _type(value) == "function" then functions_[#functions_ + 1] = name end
                if _type(value) == "table" then
                    for _, k in _ipairs(publicFunctions(value)) do members[#members + 1] = name .. "." .. k end
                end
            end
        end
        _sort(functions_)
        _sort(members)
        return functions_, members
    end

    -- the modules whose `apis()` the official list joins into the description scope apis;
    -- the package lists name their scope's APIs without the scope
    local scopeApiModules = {
        {name = "target",    path = "project/target"},
        {name = "option",    path = "project/option"},
        {name = "language",  path = "language/language"},
        {name = "rule",      path = "project/rule"},
        {name = "package",   path = "package/package"},
        {name = "toolchain", path = "tool/toolchain"},
    }

    -- one new instance of a kind, the way the official list makes them. `package.new` is
    -- current xmake only: before it the class is file-local in core/package/package.lua,
    -- the loaders close over it under its own name, and an instance is its public functions.
    local instanceFactories = {
        {kind = "target",    path = "project/target",  make = function(m) return m.new() end},
        {kind = "option",    path = "project/option",  make = function(m) return m.new() end},
        {kind = "rule",      path = "project/rule",    make = function(m) return m.new() end},
        {kind = "toolchain", path = "tool/toolchain",  make = function(m) return m.load("clang") end},
        {kind = "package",   path = "package/package", make = function(m)
            if _type(m.new) == "function" then return m.new() end
            local class
            local index = 1
            while true do
                local name, value = g.debug.getupvalue(m.load_from_project, index)
                if not name then break end
                if name == "_instance" then class = value end
                index = index + 1
            end
            assert(_type(class) == "table", "package instance class not found")
            return table.inherit(class)
        end},
    }

    -- script extension modules: each module file is imported for what it exports. A module
    -- exporting a function (or a callable table) is a callable module named by its path; a
    -- module exporting a table lists its public functions as `module.function`. Keeping the
    -- two apart preserves the module boundary and stops a callable module path from reading
    -- as a function of its parent module.
    local extensionScan
    local function extensionModules()
        if not extensionScan then
            local functions_, callable = {}, {}
            local module = import("core.sandbox.module", {try = true, anonymous = true})
            assert(_type(module) == "table" and _type(module.directories) == "function",
                   "core.sandbox.module names no directories")
            for _, moduledir in _ipairs(module.directories()) do
                moduledir = path.absolute(moduledir)
                local modulefiles = os.files(path.join(moduledir, "**.lua|**/xmake.lua|private/**.lua|core/tools/**.lua|detect/tools/**.lua"))
                for _, modulefile in _ipairs(modulefiles or {}) do
                    local modulename = path.relative(modulefile, moduledir)
                    if path.filename(modulename) == "main.lua" then modulename = path.directory(modulename) end
                    modulename = modulename:gsub("[\\/]", "."):gsub("%.lua$", "")
                    -- skip luajit modules in non-luajit runtime
                    if xmake.luajit() or not modulename:find("luajit%.") then
                        local exported = import(modulename, {try = true, anonymous = true})
                        if _type(exported) == "function" then
                            _insert(callable, modulename)
                        elseif _type(exported) == "table" then
                            local meta = g.debug.getmetatable(exported)
                            if meta and meta.__call then
                                _insert(callable, modulename)
                            else
                                for _, k in _ipairs(publicFunctions(exported)) do
                                    _insert(functions_, modulename .. "." .. k)
                                end
                            end
                        end
                    end
                end
            end
            _sort(functions_)
            _sort(callable)
            extensionScan = {functions = functions_, callable = callable}
        end
        return extensionScan
    end

    local function rawApiLists()
        -- description scope apis: what the official list joins, duplicates kept
        local scope = {}
        for _, item in _ipairs(scopeApiModules) do
            local module = rawModule(item.path)
            assert(_type(module.apis) == "function", item.path .. " names no apis")
            for _, names in _pairs(module.apis()) do
                for _, name in _ipairs(names) do
                    if item.name == "package" and _type(name) == "table" then
                        _insert(scope, "package." .. name[1])
                    else
                        _insert(scope, name)
                    end
                end
            end
        end
        _sort(scope)

        -- description builtins: the interpreter's module functions, four names of its own,
        -- and the root project apis
        local descriptionFunctions, descriptionMembers = builtinModuleLists("base/interpreter")
        local builtin = {}
        for _, name in _ipairs(descriptionFunctions) do builtin[#builtin + 1] = name end
        for _, name in _ipairs({"ipairs", "pairs", "includes", "set_xmakever"}) do builtin[#builtin + 1] = name end
        local project = rawModule("project/project")
        assert(_type(project.apis) == "function", "project/project names no apis")
        for _, names in _pairs(project.apis()) do
            for _, name in _ipairs(names) do
                builtin[#builtin + 1] = _type(name) == "table" and name[1] or name
            end
        end
        _sort(builtin)

        -- script builtins: the sandbox's module functions and the two iterator names
        local scriptFunctions, scriptMembers = builtinModuleLists("sandbox/sandbox")
        _insert(scriptFunctions, "ipairs")
        _insert(scriptFunctions, "pairs")
        _sort(scriptFunctions)

        -- script instance apis: the public methods of one new instance per kind
        local instance = {}
        for _, item in _ipairs(instanceFactories) do
            local ok, created = _pcall(item.make, rawModule(item.path))
            assert(ok and _type(created) == "table", "no instance of " .. item.kind)
            for _, k in _ipairs(publicFunctions(created)) do
                _insert(instance, item.kind .. ":" .. k)
            end
        end
        _sort(instance)

        local extension = extensionModules()

        return {
            description_scope_apis = scope,
            description_builtin_apis = builtin,
            description_builtin_module_apis = descriptionMembers,
            script_builtin_apis = scriptFunctions,
            script_builtin_module_apis = scriptMembers,
            script_extension_module_apis = extension.functions,
            script_callable_module_apis = extension.callable,
            script_instance_apis = instance,
        }
    end

    local API_LIST_KEYS = {"description_scope_apis", "description_builtin_apis",
        "description_builtin_module_apis", "script_builtin_apis", "script_builtin_module_apis",
        "script_extension_module_apis", "script_instance_apis"}

    local lists
    safe("official_apis_list", function()
        local mod = import("apis", {try = true, anonymous = true, rootdir = os.programdir() .. "/plugins/show/lists"})
        assert(_type(mod) == "table" and _type(mod.apis) == "function", "lists/apis.lua not found")
        local official = mod.apis()
        assert(_type(official) == "table", "apis() returned " .. _type(official))
        for _, key in _ipairs(API_LIST_KEYS) do
            assert(_type(official[key]) == "table", "apis() names no " .. key)
        end
        -- handed over only once every list answered: a half catalog that reached `lists`
        -- before an assertion failed would be judged against as if it were whole
        lists = official
    end)
    if not lists then
        safe("raw_apis_list", function() lists = rawApiLists() end)
    end
    if lists then
        safe("extension_module_boundaries", function()
            local scanned = extensionModules()
            lists.script_extension_module_apis = scanned.functions
            lists.script_callable_module_apis = scanned.callable
            result.apis = lists
        end)
    end
    result.apis = lists or {}

    -- [S2] runtime_api_registrations: every API with its xmake api_type.
    -- project.apis() covers the root table; the interpreter's own registry
    -- ("target.set_kind" => "values") covers all scope APIs and is the
    -- authoritative argument shape (values/keyvalues/paths/script/...).
    safe("runtime_api_registrations", function()
        local project = rawModule("project/project")
        assert(_type(project.apis) == "function", "project/project names no apis")
        local raw = project.apis()
        local regs = {}
        local seen = {}
        local function add(apitype, name, provider)
            local key = name .. "\0" .. apitype
            if seen[key] then return end
            seen[key] = true
            regs[#regs + 1] = {api_type = apitype, name = name, provider = provider}
        end
        for apitype, names in _pairs(raw) do
            for _, name in _ipairs(_type(names) == "table" and names or {}) do
                add(apitype, tostring(_type(name) == "table" and name[1] or name), "project.apis")
            end
        end
        _pcall(function()
            local definitions = project.interpreter():api_definitions()
            local typed = {}
            for name, apitype in _pairs(definitions) do typed[#typed + 1] = {apitype, name} end
            _sort(typed, function(a, b) return a[2] < b[2] end)
            for _, entry in _ipairs(typed) do add(entry[1], entry[2], "interpreter.api_definitions") end
        end)
        _pcall(function()
            local module = rawModule("base/interpreter")
            local builtin = module.builtin_modules or module._builtin_modules
            assert(_type(builtin) == "function", "interpreter names no builtin_modules")
            for name, value in _pairs(builtin()) do
                if _type(value) == "function" then
                    add("function", name, "interpreter.builtin_modules")
                end
            end
        end)
        result.runtime_api_registrations = regs
    end)

    -- [S2c] the interpreter root registry (`_ROOTAPIS`): every API registered at the root
    -- scope, including the aliases the official lister leaves out (add_subdirs, add_subfiles).
    -- The editor checks its source-verified fallback names against this list, so an alias a
    -- newer xmake removed stops being reported as callable, whatever the xmake version or
    -- install layout in use.
    safe("root_api_registrations", function()
        local project = rawModule("project/project")
        assert(_type(project.interpreter) == "function", "project/project names no interpreter")
        local interp = project.interpreter()
        local priv = interp._PRIVATE
        local roots = priv and priv._ROOTAPIS
        assert(_type(roots) == "table", "interpreter names no root registry")
        local names = {}
        for name in _pairs(roots) do names[#names + 1] = tostring(name) end
        _sort(names)
        result.root_api_registrations = names
    end)

    -- [S2a2] the two lists of the scope APIs checked against each other. The official list
    -- names what the interpreter registers, as `scope.name` or at the root under its short
    -- name. An API the list names that the interpreter registers nowhere is a list ahead of
    -- the interpreter: the editor must not take it for a fact, so it is an error. The other
    -- way round, a registration the list leaves out, is the list's own gap (the task scope is
    -- registered on first use): recorded, and no error.
    safe("api_list_consistency", function()
        if result.runtime_api_registrations == nil or result.root_api_registrations == nil then
            -- Their own sources said what went wrong; nothing here can add to it.
            return
        end
        local registered = {}
        for _, item in _ipairs(result.runtime_api_registrations) do registered[item.name] = true end
        for _, name in _ipairs(result.root_api_registrations) do registered[name] = true end
        local unregistered, unlisted, listed = {}, {}, {}
        for _, fullname in _ipairs(result.apis.description_scope_apis or {}) do
            listed[fullname] = true
            local name = fullname:match("^[%w_]+%.(.+)$") or fullname
            if not registered[fullname] and not registered[name] then
                unregistered[#unregistered + 1] = fullname
            end
        end
        for name in _pairs(registered) do
            if name:match("^[%w_]+%.[%w_]+$") and not listed[name] then unlisted[#unlisted + 1] = name end
        end
        _sort(unregistered)
        _sort(unlisted)
        result.api_list_consistency = {unregistered = unregistered, registered_not_listed = unlisted}
        assert(#unregistered == 0,
               "the official list names " .. #unregistered .. " API(s) the interpreter registers nowhere: " ..
               _concat(unregistered, ", "):sub(1, 160))
    end)

    -- [S2b] value enumerations xmake owns as data (unlike compiler vocabularies,
    -- which live inside the tools' flag-mapping functions): platforms, archs,
    -- build modes (the `mode.*` rules), toolchains, tool names, builtin rules.
    safe("value_enumerations", function()
        local req = debug.require
        local platform = req("platform/platform")
        local rule = req("project/rule")
        local platforms = platform.plats()
        local archs, seen = {}, {}
        for _, plat in _ipairs(platforms) do
            local oka, list = _pcall(platform.archs, plat)
            if oka and _type(list) == "table" then
                for _, arch in _ipairs(list) do
                    if not seen[arch] then
                        seen[arch] = true
                        archs[#archs + 1] = arch
                    end
                end
            end
        end
        _sort(archs)
        local modes, rules = {}, {}
        for name in _pairs(rule.rules()) do
            rules[#rules + 1] = name
            if name:startswith("mode.") then modes[#modes + 1] = name:sub(6) end
        end
        _sort(modes)
        _sort(rules)
        local tools = {}
        local tooldir = path.join(os.programdir(), "modules", "core", "tools")
        for _, file in _ipairs(os.files(path.join(tooldir, "*.lua")) or {}) do
            tools[#tools + 1] = path.filename(file):gsub("%.lua$", "")
        end
        for _, dir in _ipairs(os.dirs(path.join(tooldir, "*")) or {}) do
            if os.isfile(path.join(dir, "xmake.lua")) then tools[#tools + 1] = path.filename(dir) end
        end
        _sort(tools)
        -- the runtimes a target can set are whatever the toolchains declare; each
        -- instance answers with the values its set_runtimes stored
        local runtimes, seen_runtimes = {}, {}
        local oks, toolchain = _pcall(import, "core.tool.toolchain", {try = true, anonymous = true})
        if oks and _type(toolchain) == "table" and _type(toolchain.load) == "function" then
            for _, name in _ipairs(platform.toolchains()) do
                local okl, instance = _pcall(toolchain.load, name)
                if okl and _type(instance) == "table" then
                    local okg, values = _pcall(function () return instance:get("runtimes") end)
                    if okg and _type(values) == "table" then
                        for _, value in _ipairs(values) do
                            if _type(value) == "string" and not seen_runtimes[value] then
                                seen_runtimes[value] = true
                                runtimes[#runtimes + 1] = value
                            end
                        end
                    end
                end
            end
        end
        _sort(runtimes)
        result.builtin_rules = rules
        result.value_enumerations = {
            platforms = platforms,
            archs = archs,
            modes = modes,
            toolchains = platform.toolchains(),
            tools = tools,
            runtimes = runtimes,
        }
    end)

    -- [S2b2] the scope kinds the project's interpreter defines: the ones it is created
    -- with and the ones the project's includes register through interp_add_scopeapis(),
    -- e.g. `xpack` by includes("@builtin/xpack"). A kind is the scope of `kind.name`
    -- in the api definitions whose entry kind() and kind_end() are root apis. xmake
    -- loads the project file before it runs this script; when that file fails to
    -- load, the kinds are the built-in ones alone and the description is not loaded.
    safe("project_scope_kinds", function()
        local project = debug.require("project/project")
        assert(_type(project) == "table" and _type(project.interpreter) == "function")
        local interp = project.interpreter()
        local rootapis = interp:apis()
        local kinds, seen = {}, {}
        for name in _pairs(interp:api_definitions()) do
            local kind = name:match("^([%w_]+)%.[%w_]+$")
            if kind and not seen[kind] and rootapis[kind] and rootapis[kind .. "_end"] then
                seen[kind] = true
                kinds[#kinds + 1] = kind
            end
        end
        _sort(kinds)
        result.project_scope_kinds = kinds
        if _type(project._memcache) == "function" then
            result.project_description_loaded = project._memcache():get("rootinfo") ~= nil
        end
    end)

    -- [S2b6] the files xmake loaded as the project's description: the root xmake.lua and
    -- every file an includes reached (core/base/interpreter.lua, scriptfiles). An included
    -- file may carry any name, so what the description is cannot be read off the names alone.
    safe("description_files", function()
        local project = debug.require("project/project")
        local interp = project.interpreter()
        assert(_type(interp.scriptfiles) == "function", "the interpreter names no script files")
        local files = {}
        for _, file in _ipairs(interp:scriptfiles()) do
            _insert(files, tostring(file))
        end
        _sort(files)
        result.description_files = files
    end)

    -- [S2b3] what the compiler of the engine in use accepts. xmake reports its own
    -- version in place of the Lua one, so each capability is one line the engine was
    -- asked to compile and never run: `//` and the bitwise operators since 5.3, the
    -- attributes since 5.4, `global` and a named `...name` since 5.5. Lua 5.5 is
    -- usually built with LUA_COMPAT_GLOBAL, which keeps `global` a regular name: a
    -- declaration then starts only before `<`, a name, `*` or `function`.
    safe("engine_capabilities", function()
        local load = debug.global().load
        assert(_type(load) == "function", "load() is not in the global environment")
        local function compiles(lines)
            for _, line in _ipairs(lines) do
                local chunk = load(line, "=dump_probe")
                if not chunk then return false end
            end
            return true
        end
        result.engine_capabilities = {
            integer_division = compiles({"return 1 // 2", "local a = 8 // 3 return a"}),
            bitwise = compiles({"return (1 & 2) | (3 ~ 4) | (5 << 1) | (6 >> 1)",
                                "local a = 1 local b = a & 3 local c = b | ~a return c << 1"}),
            goto_and_labels = compiles({"do goto skip ::skip:: end"}),
            attributes = compiles({"local x <const> = 1", "local y <close> = nil"}),
            global_declarations = compiles({"global a", "global b <const> = 1",
                                            "global function f() end", "global *"}),
            named_vararg = compiles({"local f = function(a, ...rest) return rest end",
                                     "local function g(...args) return #args end"}),
            global_as_name = compiles({"local global = 1", "global = 1", "global.x = 1"}),
        }
    end)

    -- [S2b4] where the xmake in use keeps its files, each its own answer: the
    -- directories the engine reports for the program and the file, the global
    -- directory, the directory `@builtin/` resolves to (interpreter.lua,
    -- _find_builtin_includes), and the directories `import` searches, in that order.
    safe("install_layout", function()
        local module = import("core.sandbox.module", {try = true, anonymous = true})
        local global = import("core.base.global", {try = true, anonymous = true})
        local layout = {
            program_directory = os.programdir(),
            program_file = os.programfile(),
            builtin_includes_directory = path.join(os.programdir(), "includes"),
        }
        if _type(global) == "table" and _type(global.directory) == "function" then
            layout.global_directory = global.directory()
        end
        if _type(module) == "table" and _type(module.directories) == "function" then
            layout.module_directories = module.directories()
        end
        result.install_layout = layout
    end)

    -- [S2c] the string values xmake itself accepts, from its API checkers
    -- (modules/private/check/checkers/api/<scope>/<api>.lua, the code behind
    -- `xmake check api`). Every string literal in a checker's source is a
    -- candidate, with the c++/gnu spellings of the language standards; the
    -- checker then decides each one. A checker that accepts every candidate,
    -- the licence header included, checks something else (a path, a flag, a
    -- version) and contributes nothing. Values accepted only for a target on
    -- windows built with a cl tool are listed apart.
    safe("api_value_checks", function()
        local checkdir = path.join(os.programdir(), "modules", "private", "check", "checkers", "api")
        local function candidates(text)
            local seen, out = {}, {}
            local function add(value)
                if not seen[value] then
                    seen[value] = true
                    out[#out + 1] = value
                end
            end
            for literal in text:gmatch('"([^"\n]-)"') do
                local plus = literal:gsub("xx", "++")
                add(literal)
                add(plus)
                if literal:startswith("c") then
                    add("gnu" .. literal:sub(2))
                    add("gnu" .. plus:sub(2))
                end
            end
            return out
        end
        local function accepted(checker, scope, value, windows_cl)
            local reported
            local instance = {
                sourceinfo = function() return {file = "dump", line = 1} end,
                type = function() return scope end,
                name = function() return "dump" end,
                fullname = function() return "dump" end,
                extraconf = function() return nil end,
                is_plat = function() return windows_cl end,
                has_tool = function() return windows_cl end,
                get = function() return {value} end,
            }
            checker.main({[scope] = instance, show = function() reported = true return true end})
            return not reported
        end
        local checks = {}
        for _, scope in _ipairs({"target", "package"}) do
            local files = os.files(path.join(checkdir, scope, "*.lua")) or {}
            _sort(files)
            for _, file in _ipairs(files) do
                local api = path.filename(file):gsub("%.lua$", "")
                local checker = import("private.check.checkers.api." .. scope .. "." .. api, {try = true, anonymous = true})
                local okr, text = _pcall(function()
                    local handle = io.open(file, "r")
                    local content = handle:read("*all")
                    handle:close()
                    return content
                end)
                if _type(checker) == "table" and _type(checker.main) == "function" and okr then
                    local cands = candidates(text)
                    local values, windows_cl, taken = {}, {}, 0
                    for _, value in _ipairs(cands) do
                        local okd, default = _pcall(accepted, checker, scope, value, false)
                        local okw, on_windows_cl = _pcall(accepted, checker, scope, value, true)
                        default = okd and default
                        on_windows_cl = okw and on_windows_cl
                        if default then
                            taken = taken + 1
                            values[#values + 1] = value
                        elseif on_windows_cl then
                            taken = taken + 1
                            windows_cl[#windows_cl + 1] = value
                        end
                    end
                    if taken > 0 and taken < #cands then
                        _sort(values)
                        _sort(windows_cl)
                        checks[#checks + 1] = {scope = scope, api = api, values = values, windows_cl_values = windows_cl}
                    end
                end
            end
        end
        result.api_value_checks = checks
    end)

    -- [S2b5] the policies xmake defines, from the module that owns them: `xmake show -l
    -- policies` has no JSON form before 3.0.6.
    safe("policies", function()
        local policy = rawModule("project/policy")
        assert(_type(policy.policies) == "function", "project/policy names no policies")
        local policies = {}
        for name, definition in _pairs(policy.policies()) do
            _insert(policies, {name = name, description = definition.description, default = definition.default})
        end
        _sort(policies, function(a, b) return a.name < b.name end)
        result.policies = policies
    end)

    -- [S3] parameter signatures of script instance methods (per-kind pcall)
    safe("param_instance_methods", function()
        for _, item in _ipairs(instanceFactories) do
            local ok, instance = _pcall(function() return item.make(rawModule(item.path)) end)
            if ok and _type(instance) == "table" then
                for k, v in _pairs(instance) do
                    if _type(v) == "function" and not k:startswith("_") then
                        result.params[item.kind .. ":" .. k] = paraminfo(v)
                    end
                end
            else
                errors[#errors + 1] = "param_instance_methods/" .. item.kind .. ": factory failed"
            end
        end
    end)

    -- [S4] parameter signatures of sandbox builtin module functions
    safe("param_builtin_modules", function()
        local module = rawModule("sandbox/sandbox")
        local builtin = module.builtin_modules or module._builtin_modules
        assert(_type(builtin) == "function", "sandbox/sandbox names no builtin_modules")
        local bm = builtin()
        assert(_type(bm) == "table")
        for name, m in _pairs(bm) do
            if _type(m) == "table" then
                for k, v in _pairs(m) do
                    if not k:startswith("_") and _type(v) == "function" then
                        local pi = paraminfo(v)
                        if pi and pi.cfunc == false and pi.nparams > 0 then
                            result.params[name .. "." .. k] = pi
                        elseif _type(v) == "function" then
                            local info = debug.getinfo(v, "u")
                            if info and (info.what == "C" or info.what == "main") then
                                result.params[name .. "." .. k] = {nparams = 0, vararg = true, params = {}, cfunc = true}
                            end
                        end
                    end
                end
            end
        end
    end)

    -- [S5] environment metadata
    safe("env_metadata", function()
        result.xmake_version = tostring(xmake.version())
        result.xmake_version_short = tostring(xmake._VERSION_SHORT)
        result.luajit = xmake.luajit() == true
        local n = 0
        for _, list in _pairs(result.apis) do n = n + #list end
        result.total_api_entries = n
        result.total_param_entries = 0
        for _ in _pairs(result.params) do result.total_param_entries = result.total_param_entries + 1 end
    end)

    result.errors = errors
    result.elapsed_sec = math.floor(_clock() * 1000) / 1000
    -- whole-document encode; on failure bisect per key and degrade to line protocol
    -- note: via sandbox import, json.encode RAISES on failure (wrapper re-raises)
    local okenc, out, jerr = _pcall(json.encode, result)
    if okenc and out then
        print("DUMP_V2_LEN " .. #out)
        print(out)
    else
        print("ENCODE_ERROR " .. tostring(jerr):gsub("%c+", " "))
        local topkeys = {"schema_version", "sources", "apis", "params", "runtime_api_registrations",
                         "value_enumerations", "builtin_rules", "api_value_checks",
                         "project_scope_kinds", "project_description_loaded",
                         "engine_capabilities", "install_layout", "policies", "description_files",
                         "xmake_version", "xmake_version_short", "luajit",
                         "api_list_consistency",
                         "total_api_entries", "total_param_entries", "errors", "elapsed_sec"}
        for _, key in _ipairs(topkeys) do
            local okp, part = _pcall(function() return json.encode(result[key]) end)
            if okp and part then
                print("PART " .. key .. " len=" .. #part)
                print(part)
            else
                print("PART " .. key .. " FAILED err=" .. tostring(part):gsub("%c+", " "):sub(1, 200))
                -- deep bisect one more level for apis/params
                if _type(result[key]) == "table" then
                    local bad = 0
                    for k2, v2 in _pairs(result[key]) do
                        local okq, q = _pcall(function() return json.encode(v2) end)
                        if not okq or not q then
                            bad = bad + 1
                            print("BADITEM " .. key .. "/" .. tostring(k2) .. " err=" .. tostring(q):gsub("%c+", " "):sub(1, 120))
                            if bad >= 5 then break end
                        end
                    end
                end
            end
        end
    end
end
