-- P5: structural pairing errors
target_end()
option_end()

target("p5orphan")
    set_kind("binary")

namespace("p5ns")
    target("p5inner")
        set_kind("phony")
namespace_end()
