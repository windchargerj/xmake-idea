-- P6: realistic project (cmsis-like: toolchain + armcc options + multi-target + packages)
set_project("p6-realistic")
set_xmakever("2.9.5")
set_allowedmodes("debug", "release")
set_allowedplats("windows", "linux", "mingw")

add_requires("cmsis-core", {configs = {device = "STM32F407"}})
add_requireconfs("cmsis-core", {override = true, configs = {vendor = "st"}})
add_requires("lua 5.4.6", {kind = "library"})

includes("toolchains/armcc.lua")
includes("targets/*/xmake.lua")

option("device")
    set_default("STM32F407VG")
    set_values("STM32F407VG", "STM32F429IG")
    set_showmenu(true)
    set_description("target device")
option_end()

if is_config("device", "STM32F407VG") then
    add_defines("STM32F407xx")
elseif is_config("device", "STM32F429IG") then
    add_defines("STM32F429xx")
end
