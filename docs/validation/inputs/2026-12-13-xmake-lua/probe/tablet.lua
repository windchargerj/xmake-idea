local M = {}
M.answer = 42
function M.inner() return 1 end
function plain() return 2 end
return M
