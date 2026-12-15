-- P2: nested project (root + src/*/xmake.lua + includes with wildcards)
set_project("p2-nested")
set_xmakever("2.8.2")
add_moduledirs("modules")

includes("src/*/xmake.lua")
includes("src/lib/xmake.lua")
