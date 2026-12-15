-- P5: long-bracket edge cases
local unclosed = [[never terminated
target("inside-string")
    set_kind("binary")
target_end()

local level1 = [=[one level]=] 
local eqmissing = [
target("after-lbracket")
    set_kind("phony")
target_end()
