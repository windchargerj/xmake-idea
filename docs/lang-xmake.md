# 编辑器怎样读懂 xmake.lua

项目服务负责向 Xmake 查询并刷新 API 目录。语言分析从同一份 [`ProjectApiSnapshot`](../src/main/kotlin/io/xmake/lang/xmake/catalog/XMakeCatalogSource.kt) 读取 API 目录、运行环境和项目路径，避免混用两次刷新的结果。

## 为什么这里能用 `add_files`？

```lua
target("app")
    add_files("src/*.c")
target_end()
```

编辑器在外层查找 `target`，再通过[作用域分析](../src/main/kotlin/io/xmake/lang/xmake/analysis/scopes/XMakePsiDomainInterpreter.kt)确定接下来的代码在配置目标 `app`。如果省略参数，`target()` 会选择目标的根配置，可以在这里为后续目标设置默认值。

在命名空间之外，`target("")` 的名字为空，编辑器会报错。Xmake 能加载命名空间内的 `target("")`，也能加载名字只含空白字符的目标，如 `target("  ")`。这两种情况下，编辑器只通过[可选检查](../src/test/kotlin/io/xmake/lang/xmake/ide/inspection/XMakeWhitespaceConfigurationNameInspectionTest.kt)建议换个看得见的名字。

[查找可见名字](../src/main/kotlin/io/xmake/lang/xmake/analysis/names/VisibleSymbolResolver.kt)时，先看 Lua 代码里有没有同名绑定。这里没有，编辑器便从 API 目录里查到 `add_files` 可用于目标配置。[高亮和诊断](../src/main/kotlin/io/xmake/lang/xmake/analysis/identifiers/IdentifierSemanticQuery.kt)共用这次[调用解析](../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/IdentifierResolution.kt)的结果。

Xmake 将 `target.add_files` 登记为 `paths` 类型的 API，[参数补全](../src/main/kotlin/io/xmake/lang/xmake/ide/completion/context/ArgumentContextDetector.kt)就会在输入 `src/` 后列出文件和子目录。若前面定义了同名局部函数，调用就指向它，Xmake 的路径提示也随之消失。

## 输入 `h.` 时能补全什么？写完后能跳到哪里？

```lua
target("app")
    on_load(function (target)
        import("hello", {rootdir = "mods/a", alias = "h"})
        h.greet()
    end)
target_end()
```

进入 `on_load` 回调后，编辑器按脚本环境解析名字。`rootdir` 让这次导入选中 `mods/a/hello.lua`，`alias` 让后面的代码用 `h` 引用它。假设这个文件定义了 `function greet() end`，模块分析会记下导出的名字和声明位置。

输入 `h.` 时，[成员补全](../src/main/kotlin/io/xmake/lang/xmake/ide/completion/candidates/XMakeModuleCompletionSource.kt)列出 `greet`。写完 `h.greet()` 后，在 `greet` 上选择[转到声明](../src/main/kotlin/io/xmake/lang/xmake/analysis/identifiers/IdentifierReferenceQuery.kt)，就会跳到这个文件里的定义。即使另一个目录也有 `hello.lua`，[同名模块的补全和跳转](../src/test/kotlin/io/xmake/lang/xmake/ide/completion/XMakeSameNameModuleImportTest.kt)也各自跟随对应的导入。

## 同一个函数为什么能引入两个目标？

```lua
-- defs/xmake.lua
function load_lib()
    includes("lib")
end

-- lib/xmake.lua
target("core")
target_end()

-- 项目根目录的 xmake.lua
includes("defs")
namespace("a")
    load_lib()
namespace_end()
namespace("b")
    load_lib()
namespace_end()
```

[描述脚本分析](../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionTracer.kt)按执行顺序记录每次调用。`load_lib` 定义在 `defs`，但两次调用都发生在项目根目录，所以都加载 `lib/xmake.lua`。如果改在 `sub/xmake.lua` 里调用，就会查找 `sub/lib/xmake.lua`。

每次加载都从描述域开始，并保留调用时的命名空间。[声明索引](../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DeclarationIndexer.kt)据此把同一行 `target("core")` 分别登记为 `a::core` 和 `b::core`。

参数补全和声明索引共用[同一套规则](../src/main/kotlin/io/xmake/lang/xmake/description/scope/XMakeDeclaredNameArguments.kt)，根据当前作用域和被调用的 API 判断该找哪类声明。比如 `add_deps("lib")` 在目标里找目标，在选项里找选项。若辅助函数里的同一处 `"lib"` 随调用地点指向[不同的声明](../src/test/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionExecutionContextTest.kt)，编辑器就不自动跳转。

函数名本身也可能有多个目标。[描述模型](../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionModel.kt)按调用位置[合并多次执行的结果](../src/main/kotlin/io/xmake/lang/xmake/analysis/calls/DescriptionBindings.kt)。如果同一处 `f()` 先后调用了不同函数，只改其中一个全局函数的名字可能改变下次调用的行为，因此编辑器会[阻止这次重命名](../src/test/kotlin/io/xmake/lang/xmake/ide/reference/XMakeGlobalFunctionRenameTest.kt)。

## 文件放哪里，怎样命名

- 通用 Lua 语义放在 `lang/lua`。例如 [`LuaNameWrite`](../src/main/kotlin/io/xmake/lang/lua/psi/shape/LuaNameWrite.kt) 把声明或赋值中的名字和对应的值配对，[`LuaWrites`](../src/main/kotlin/io/xmake/lang/lua/analysis/LuaWrites.kt) 按源码顺序汇总，二者都不依赖 Xmake。
- 在 `lang/xmake` 下，`catalog`、`description`、`script` 和 `language/source` 放不依赖 IntelliJ 的模型。排查文件识别时，从 `language` 入手，用同一段代码对比 `xmake.lua` 和普通 Lua 模块。
- `analysis` 通过 [`project.xmakeAnalysis`](../src/main/kotlin/io/xmake/lang/xmake/analysis/project/XMakeProjectAnalysis.kt) 查询 API、导入、模块和名字。`ide` 用分析结果提供补全和跳转，分析层不反向依赖这些功能。
- 包名跟目录走。主要类型用名词，文件同名，如 `DeclarationIndexer.kt`，不用重复包名里的领域。紧密相关的函数就近放置，如 `nameWrites()` 和 `LuaNameWrite` 放在一起。查询用动词，如 `resolve()`，布尔判断写成问句，如 `hasAmbiguousCallsFor()`。
