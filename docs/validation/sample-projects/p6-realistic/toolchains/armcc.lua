-- P6 armcc-style toolchain
toolchain("armcc")
    set_homepage("https://example.com/armcc")
    set_description("ARM Compiler 5 toolchain")

    set_toolset("cc", "armcc")
    set_toolset("cxx", "armcc")
    set_toolset("as", "armasm")
    set_toolset("ld", "armlink")
    set_toolset("sh", "armlink")
    set_toolset("ar", "armar")
    set_toolset("strip", "armstrip")

    on_check(function (toolchain)
        import("lib.detect.find_tool")
        local paths = os.getenv("ARMCC_HOME")
        if paths then
            local cc = find_tool("armcc", {paths = paths .. "/bin"})
            if cc then
                toolchain:set("bindir", cc.program:gsub("[/\\]armcc", ""))
                return true
            end
        end
        return false
    end)

    on_load(function (toolchain)
        os.setenv("ARMCC5_C99", "--c99")
    end)
toolchain_end()
