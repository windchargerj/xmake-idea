# 编辑器怎样读懂 xmake.lua

## 为什么这里能用 `add_files`？

```lua
target("app")
    add_files("src/*.c")
    if is_plat("windows") then
        add_files("win/*.c")
    end
target_end()
```

[作用域分析](../src/main/kotlin/io/xmake/lang/xmake/analysis/scopes/XMakePsiDomainInterpreter.kt)在外层查找 `target`，再进入 `app` 的目标配置。这里的 `add_files` 对应 Xmake 登记的 `target.add_files`，参数类型是 `paths`。输入 `src/` 时，[参数补全](../src/main/kotlin/io/xmake/lang/xmake/ide/completion/context/ArgumentContextDetector.kt)会列出文件和子目录。若前面定义了同名 Lua 局部函数，[调用解析](../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/IdentifierResolution.kt)就会选中它，路径提示也随之消失。

第二个 `add_files` 会执行吗？平台未知时，[可达性分析](../src/main/kotlin/io/xmake/lang/lua/analysis/LuaReachability.kt)保留这条可能的路径，[描述脚本分析](../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionTracer.kt)只记录确定执行的调用。[Lua 判真](../src/main/kotlin/io/xmake/lang/lua/analysis/LuaTruth.kt)时只有 `false` 和 `nil` 为假。把条件换成 `0`，分支就一定执行。换成 `false and is_plat("windows")`，连右侧调用也会跳过。遇到 `return` 时，先求返回值，再结束当前函数或文件的执行。

`target()` 选择根配置。命名空间外的 `target("")` 会报错，命名空间内的空名和 `target("  ")` 这样的纯空白名字由[可选检查](../src/test/kotlin/io/xmake/lang/xmake/ide/inspection/XMakeWhitespaceConfigurationNameInspectionTest.kt)提示。

## 输入 `h.` 时能补全什么？写完后能跳到哪里？

```lua
target("app")
    on_load(function (target)
        import("hello", {rootdir = "mods/a", alias = "h"})
        h.greet()
    end)
target_end()
```

`on_load` 注册回调，加载描述脚本时不会立即执行函数体。编辑器在回调的脚本环境里，从 `h` 的使用位置[查找可见名字](../src/main/kotlin/io/xmake/lang/xmake/analysis/names/VisibleSymbolResolver.kt)。先查 Lua 绑定，再查[此处可见的导入](../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/ImportLookup.kt)，最后查内置模块和 API。

`rootdir` 选中 `mods/a/hello.lua`，`alias` 让后面的代码用 `h` 引用它。若文件定义了 `function greet() end`，输入 `h.` 时[成员补全](../src/main/kotlin/io/xmake/lang/xmake/ide/completion/candidates/XMakeModuleCompletionSource.kt)会列出 `greet`。写完后，在 `greet` 上选择[转到声明](../src/main/kotlin/io/xmake/lang/xmake/analysis/identifiers/IdentifierReferenceQuery.kt)就能打开该定义。另一个回调即使从 `mods/b` 导入[同名模块](../src/test/kotlin/io/xmake/lang/xmake/ide/completion/XMakeSameNameModuleImportTest.kt)，也不会改变这里的跳转目标。

## 为什么不能从 `add_deps("lib")` 直接跳到声明？

```lua
-- defs/xmake.lua
local function link_lib()
    add_deps("lib")
end

function define_app()
    target("app")
        link_lib()
    target_end()
end

-- 项目根目录的 xmake.lua
includes("defs")
namespace("a")
    target("lib")
    target_end()
    define_app()
namespace_end()
namespace("b")
    target("lib")
    target_end()
    define_app()
namespace_end()
```

加载 `defs` 时创建的[闭包](../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionEnvironment.kt) `define_app` 保留对局部函数 `link_lib` 的绑定。等到根脚本调用 `define_app()`，函数体才在调用者的目录和命名空间里执行。[声明索引](../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DeclarationIndexer.kt)因此从同一行 `target("app")` 得到 `a::app` 和 `b::app`。

参数补全和声明索引按[同一套规则](../src/main/kotlin/io/xmake/lang/xmake/description/scope/XMakeDeclaredNameArguments.kt)解释 `add_deps`。在目标里找目标，在选项里找选项。这里没有全局的 `lib`，第一次调用指向 `a::lib`，第二次指向 `b::lib`。光标放在 `link_lib` 里的 `"lib"` 上时，[两个声明都成立](../src/test/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionExecutionContextTest.kt)，编辑器不会自动跳到其中一个。

函数名也可能有歧义。[描述模型](../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionModel.kt)按调用位置[合并执行绑定](../src/main/kotlin/io/xmake/lang/xmake/analysis/calls/DescriptionBindings.kt)。例如 `function run() helper() end` 中只有一处 `helper()`。若在两次 `run()` 之间重新定义全局函数 `helper`，这处调用就对应两个定义。编辑器会[阻止单独重命名](../src/test/kotlin/io/xmake/lang/xmake/ide/reference/XMakeGlobalFunctionRenameTest.kt)。

## 从哪里读代码

```mermaid
flowchart LR
    A["使用位置"] --> B["作用域与可见名字"]
    A --> C["此处可见的导入"] --> B
    D["project.xmakeAnalysis"] -->|执行绑定| B
    D -->|API 目录| B
    B --> E["调用解析"] --> F["高亮、诊断与跳转"]
```

- `lang/lua` 负责通用 Lua 语义。[LuaNameWrite](../src/main/kotlin/io/xmake/lang/lua/psi/shape/LuaNameWrite.kt) 把声明或赋值中的名字与值配对，[LuaWrites](../src/main/kotlin/io/xmake/lang/lua/analysis/LuaWrites.kt) 按源码顺序收集，执行时再决定哪些写入生效。
- [`project.xmakeAnalysis`](../src/main/kotlin/io/xmake/lang/xmake/analysis/project/XMakeProjectAnalysis.kt) 只提供 API 目录 `catalog` 和执行绑定 `descriptionBindings(file)`。项目服务刷新目录后，分析层从同一份 [`ProjectApiSnapshot`](../src/main/kotlin/io/xmake/lang/xmake/catalog/XMakeCatalogSource.kt) 读取 API、运行环境和项目路径。
- 导入从 `file.importsAt(place)` 查起，名字从 `VisibleSymbolResolver.resolve(identifier)` 查起。`ide` 从 `analysis` 获取结果，[高亮和诊断](../src/main/kotlin/io/xmake/lang/xmake/analysis/identifiers/IdentifierSemanticQuery.kt)共用同一份标识符分析结果。

## 文件放哪里，怎样命名

- 包名跟目录走。普通 Lua 脚本也适用的规则放在 `lang/lua`，如短路求值和局部变量的可见性。
- Xmake 自身的规则放在 `lang/xmake`。不依赖 IntelliJ 的模型按用途放入 `catalog`、`description`、`script` 或 `language/source`。例如 `description/scope` 规定 `add_deps` 引用哪类声明，`analysis` 结合脚本找出具体声明，`ide` 负责补全和跳转。
- 主要类型用名词，文件与类型同名。比如 `analysis/description/project/DeclarationIndexer.kt` 定义 `DeclarationIndexer`，名称里省去包名已说明的领域。
- 紧密相关的函数和类型放在一起。比如 `LuaStatement.nameWrites()` 把一条语句拆成多个 `LuaNameWrite`，两者同在 `LuaNameWrite.kt`。查询用动词，如 `resolve()`。布尔判断读作问句，如 `hasAmbiguousCallsFor()`。
