-- P4 private module for leading-dot import (import(".localhelper"))
function hint()
    print("local helper hint")
end

return {
    hint = hint,
}
