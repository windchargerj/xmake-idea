--!A Xmake project model exporter for IDE integrations.
--
-- Licensed under the Apache License, Version 2.0 (the "License");
-- you may not use this file except in compliance with the License.
-- You may obtain a copy of the License at
--
--     http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing, software
-- distributed under the License is distributed on an "AS IS" BASIS,
-- WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
-- See the License for the specific language governing permissions and
-- limitations under the License.
--
-- Copyright (C) 2015-present, Xmake Open Source Community.
--
-- Emits a versioned JSON description of the current configuration's project
-- model: configuration, toolchains (with run environments), targets and their
-- source batches with the fully expanded per-file compile commands.
--
-- Usage:
--     xmake lua model.lua <output.json>
--
-- Consumers (IDE plugins) rely on the "version" field: raise it only on
-- breaking schema changes, add fields backwards-compatibly.

-- imports
import("core.base.json")
import("core.base.option")
import("core.project.config")
import("core.project.project")
import("core.project.rule")
import("core.tool.compiler")
import("core.tool.toolchain")
import("core.language.language")
import("core.package.package")
import("private.utils.target", {alias = "target_utils"})
import("plugins.project.utils.target_cmds", {rootdir = os.programdir()})

-- the sandbox has no pcall; xmake's try/catch does the same job
function _safe(fn)
    local result = nil
    try {
        function () result = fn() end,
        catch { function () result = nil end }
    }
    return result
end

-- like _safe, but keeps every return value as a table: xmake's try only keeps
-- the first return, which would silently drop get_from's sources table
function _safe_all(fn)
    local result = nil
    try {
        function () result = {fn()} end,
        catch { function () result = nil end }
    }
    return result
end

-- the program as a launcher can find it: a Windows toolchain may report
-- "armclang" for "armclang.exe"; the IDE opens the program as a file, and a
-- name without its extension makes it skip the compiler probe.
function _canonical_program(program)
    if program == nil or program == "" then
        return program
    end
    if os.isfile(program) then
        return program
    end
    if is_host("windows") and not program:match("%.[%w]+$") then
        local candidate = program .. ".exe"
        if os.isfile(candidate) then
            return candidate
        end
    end
    return program
end

-- the batches the compiler actually builds; rule-generated batches
-- (scanner, builder, ...) carry no compilable sources for the model
local _build_batches = {
    "c.build", "c++.build", "asm.build", "cuda.build",
    "objc.build", "objc++.build"
}

-- this sourcebatch is built?
function _sourcebatch_is_built(sourcebatch)
    return table.contains(_build_batches, sourcebatch.rulename)
end

-- map a sourcekind to the batch's language kind ("cxx" -> c++, "cc" -> c)
function _language_kind_of(sourcekind)
    if sourcekind == "cxx" or sourcekind == "cpp" then
        return "c++"
    elseif sourcekind == "cc" or sourcekind == "c" then
        return "c"
    elseif sourcekind == "as" or sourcekind == "asm" then
        return "asm"
    elseif sourcekind == "mxx" or sourcekind == "objc++" then
        return "objc++"
    elseif sourcekind == "mm" or sourcekind == "objc" then
        return "objc"
    elseif sourcekind == "cu" or sourcekind == "cuda" then
        return "cuda"
    end
    return sourcekind
end

-- name -> path of every tool a toolchain exposes; nil when none resolve
function _toolchain_tools(tc)
    local tools = {}
    local found = false
    for _, kind in ipairs({"cc", "cxx", "ld", "sh", "ar", "as", "mrc"}) do
        local tool = _safe(function () return tc:tool(kind) end)
        if tool then
            tools[kind] = tostring(tool)
            found = true
        end
    end
    if found then
        return tools
    end
    return nil
end

-- the environment of one toolchain: runenvs plus per-tool programs
function _toolchain_info(tc)
    local info = {
        name = tc:name(),
        plat = tc:plat(),
        arch = tc:arch(),
        cross = tc:cross() or nil,
        kind = tc:kind() or nil
    }
    local sdkdir = _safe(function () return tc:sdkdir() end)
    if sdkdir then
        info.sdkdir = tostring(sdkdir)
    end
    local bindir = _safe(function () return tc:bindir() end)
    if bindir then
        info.bindir = tostring(bindir)
    end
    local runenvs = _safe(function () return tc:runenvs() end)
    if runenvs then
        local envs = {}
        for name, value in pairs(runenvs) do
            envs[name] = tostring(value)
        end
        info.runenvs = envs
    end
    local tools = _toolchain_tools(tc)
    if tools then
        info.tools = tools
    end
    return info
end

-- collect the toolchain infos for a set of names, in first-use order
function _collect_toolchains(names, cache)
    local infos = {}
    for _, name in ipairs(names) do
        if not cache[name] then
            local tc = toolchain.load(name, {plat = config.plat(), arch = config.arch()})
            if tc then
                _safe(function () tc:load() end)
                cache[name] = _toolchain_info(tc)
            else
                cache[name] = {name = name}
            end
        end
        table.insert(infos, cache[name])
    end
    return infos
end

-- structured values with their origin, e.g. {"value": ..., "source": ...}.
-- a value may itself be a list (grouped adds); flatten those one level
function _values_with_source(target, name)
    local entries = {}
    local packed = _safe_all(function ()
        return target:get_from(name, "*")
    end)
    local values = packed and packed[1] or nil
    local sources = packed and packed[2] or nil
    if values then
        local seen = {}
        for idx, value in ipairs(values) do
            local source = (sources and sources[idx]) and tostring(sources[idx]) or "self"
            for _, item in ipairs(table.wrap(value)) do
                item = tostring(item)
                if not seen[item] then
                    seen[item] = true
                    table.insert(entries, {value = item, source = source})
                end
            end
        end
    end
    return entries
end

-- per-file compile commands of one source batch
function _batch_files(target, sourcebatch)
    local files = {}
    local sourcekind = sourcebatch.sourcekind
    for index, sourcefile in ipairs(sourcebatch.sourcefiles) do
        local objectfile = sourcebatch.objectfiles and sourcebatch.objectfiles[index] or nil
        local entry = {path = tostring(sourcefile)}
        if objectfile then
            entry.objectfile = tostring(objectfile)
        end
        -- the fully expanded command, exactly what the build runs; fileconfig
        -- and per-file values are already merged by the compiler layer.
        -- compargv returns (program, argv): flatten into one list
        local arguments = _safe(function ()
            local program, argv = compiler.compargv(sourcefile, objectfile, {target = target, sourcekind = sourcekind, rawargs = true})
            return table.join(_canonical_program(program), argv)
        end)
        if arguments and #arguments > 0 then
            local args = {}
            for _, arg in ipairs(arguments) do
                table.insert(args, tostring(arg))
            end
            entry.arguments = args
        end
        table.insert(files, entry)
    end
    return files
end

-- the run environments of one target: what `xmake run` would apply. The private
-- run action module keeps the full semantics (add vs set, package environments,
-- the Windows PATH of dependent libraries); a plain get is the fallback for an
-- xmake that moved it.
function _map_size(t)
    local count = 0
    for _ in pairs(t or {}) do
        count = count + 1
    end
    return count
end

function _target_runenvs(target)
    local addenvs, setenvs = nil, nil
    local made = _safe(function ()
        local runenvs = import("private.action.run.runenvs", {anonymous = true})
        return {runenvs.make(target)}
    end)
    if made then
        addenvs, setenvs = made[1], made[2]
    else
        addenvs = _safe(function () return target:get("runenvs") end) or {}
        setenvs = _safe(function () return target:get("runenv") end) or {}
    end
    local function flatten(envs)
        local result = {}
        for name, values in pairs(envs or {}) do
            local value = values
            if type(value) == "table" then
                value = path.joinenv(value)
            end
            result[name] = tostring(value)
        end
        return _map_size(result) > 0 and result or nil
    end
    local info = {}
    local add = flatten(addenvs)
    local set = flatten(setenvs)
    if add then
        info.add = add
    end
    if set then
        info.set = set
    end
    return _map_size(info) > 0 and info or nil
end

-- one target of the model
function _target_info(target)
    local info = {
        name = target:name(),
        kind = target:kind(),
        plat = target:plat(),
        arch = target:arch()
    }
    -- the same default-selection rule targetpath.lua applies to an unnamed target
    local default = target:get("default")
    if default ~= nil then
        info.default = default
    end
    -- xmake may report both relative to the project directory; the IDE needs the
    -- build host's absolute spelling, exactly like targetpath.lua.
    local targetfile = _safe(function () return target:targetfile() end)
    if targetfile then
        targetfile = tostring(targetfile)
        if not path.is_absolute(targetfile) then
            targetfile = path.absolute(targetfile, os.projectdir())
        end
        info.targetfile = targetfile
    end
    local rundir = _safe(function () return target:rundir() end)
    if rundir then
        rundir = tostring(rundir)
        if not path.is_absolute(rundir) then
            rundir = path.absolute(rundir, os.projectdir())
        end
        info.rundir = rundir
    end
    local deps = {}
    for _, dep in ipairs(target:get("deps") or {}) do
        if type(dep) == "table" then
            dep = dep[1] or dep.name
        end
        if dep then
            table.insert(deps, tostring(dep))
        end
    end
    if #deps > 0 then
        info.deps = deps
    end
    local names = {}
    for _, tc in ipairs(target:toolchains()) do
        table.insert(names, tc:name())
    end
    if #names > 0 then
        info.toolchains = names
    end
    info.includedirs = _values_with_source(target, "includedirs")
    info.defines = _values_with_source(target, "defines")
    info.undefines = _values_with_source(target, "undefines")
    info.links = _values_with_source(target, "links")
    info.syslinks = _values_with_source(target, "syslinks")
    info.frameworks = _values_with_source(target, "frameworks")
    -- precompiled headers per language kind, when configured; the IDE feeds them
    -- back as a plain `-include` switch, so give it the build host's absolute path
    local pch = nil
    for _, langkind in ipairs({"c", "cxx"}) do
        local header = _safe(function () return target:pcheaderfile(langkind) end)
        if header then
            header = tostring(header)
            if not path.is_absolute(header) then
                header = path.absolute(header, os.projectdir())
            end
            pch = pch or {}
            pch[langkind] = header
        end
    end
    if pch then
        info.pch = pch
    end
    -- the environments `xmake run` would apply: add_runenvs/set_runenv, package
    -- environments and the Windows PATH of dependent libraries
    info.runenvs = _target_runenvs(target)
    -- the arguments `xmake run` would pass when the launcher sets none
    local runargs = _safe(function () return target:get("runargs") end)
    if type(runargs) == "table" and #runargs > 0 then
        info.runargs = {}
        for _, arg in ipairs(runargs) do
            table.insert(info.runargs, tostring(arg))
        end
    end
    -- source batches with their per-file commands
    local batches = {}
    for _, sourcebatch in pairs(target:sourcebatches()) do
        if sourcebatch.sourcekind and _sourcebatch_is_built(sourcebatch) and sourcebatch.sourcefiles then
            local files = _batch_files(target, sourcebatch)
            if #files > 0 then
                table.insert(batches, {
                    rulename = sourcebatch.rulename,
                    sourcekind = sourcebatch.sourcekind,
                    language = _language_kind_of(sourcebatch.sourcekind),
                    files = files
                })
            end
        end
    end
    if #batches > 0 then
        info.sourcebatches = batches
    end
    return info
end

-- make the model of the current configuration
function _make_model(outputfile)
    -- load the configuration first, like the main flow; project and targets
    -- load lazily on first access (project.targets())
    config.load()

    -- rule-generated sources need the build preparation to exist
    _safe(function () target_cmds.prepare_targets() end)

    local targets_info = {}
    local toolchain_cache = {}
    local toolchain_names = {}
    local toolchain_seen = {}
    -- xmake >= 3.x has get_project_targets; older versions (2.8.x) use ordertargets
    local project_targets = nil
    if target_utils.get_project_targets then
        project_targets = target_utils.get_project_targets()
    else
        project_targets = project.ordertargets()
    end
    for _, target in pairs(project_targets) do
        if not target:is_phony() then
            for _, tc in ipairs(target:toolchains()) do
                if not toolchain_seen[tc:name()] then
                    toolchain_seen[tc:name()] = true
                    table.insert(toolchain_names, tc:name())
                end
            end
            table.insert(targets_info, _target_info(target))
        end
    end

    local id = string.format("%s/%s/%s", config.plat() or "", config.arch() or "", config.mode() or "")
    local model = {
        version = 1,
        xmake = {
            -- the semver object cannot be serialized in the sandbox; stringify
            version = _safe(function () return tostring(xmake.version()) end) or "",
            host = os.host(),
            arch = os.arch()
        },
        project = {
            dir = os.projectdir(),
            name = project.name() or nil,
            file = os.projectfile()
        },
        configuration = {
            id = id,
            name = id,
            plat = config.plat(),
            arch = config.arch(),
            mode = config.mode(),
            builddir = path.join(os.projectdir(), config.builddir and config.builddir() or "build"),
            toolchains = _collect_toolchains(toolchain_names, toolchain_cache)
        },
        targets = targets_info
    }

    -- write, replacing the previous model atomically enough for an IDE reader:
    -- write to a temporary name, then move over the target
    local data = json.encode(model, {pretty = true, orderkeys = true})
    local tmpfile = outputfile .. ".tmp"
    io.writefile(tmpfile, data)
    os.rm(outputfile)
    os.mv(tmpfile, outputfile)
    print("xmake model written to %s", outputfile)
end

function main(outputfile)
    if not outputfile then
        raise("usage: xmake lua model.lua <output.json>")
    end
    outputfile = path.absolute(outputfile)
    _make_model(outputfile)
end
