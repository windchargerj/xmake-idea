-- P5: Lua semantics edge cases (bitwise priority, label with spaces, ws field access)
local r1 = 1 | 2 == 2
local r2 = 1 & 2 ~= 3
local r3 = 2 << 1 + 1
local r4 = 8 >> 1 * 2
local r5 = 3 ~ 2 .. ""

do
:: label ::
    print("in label")
    goto done
end
::done::

local t = {field = 1}
print(t . field)
print(t  .  field)

local u = 5
local neg = #u
local idiv = 7 // 2
local pow = 2 ^ 3 ^ 2
local concat_num = 1 .. 2
