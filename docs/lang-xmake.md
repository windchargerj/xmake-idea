# 从两段 xmake.lua 读懂语言支持

从 [lang/xmake](../src/main/kotlin/io/xmake/lang/xmake) 开始。看高亮和诊断，先读 `analysis/identifiers/IdentifierSemanticQuery.kt` 的 `view`。看“转到声明”，先读同目录的 `IdentifierReferenceQuery.resolve`。

## 为什么这里能调用 add_files？

```lua
target("app")
    add_files("src/*.c")
target_end()
```

1. 在 `analysis/scopes/LookupContext.kt` 看 `forIdentifier`。`target` 自身在父作用域查找，后面的 `add_files` 在刚打开的目标配置作用域查找。`scopes/model/ApiLookupView.kt` 记录查询时可能生效的作用域。
2. 在 `analysis/names` 看 `VisibleSymbolResolver.resolve`。先找 Lua 绑定，所以同名局部函数可以遮蔽内建 API。再看 `XMakeNames.resolve` 如何按名字查目录、按作用域筛选候选。
3. 若调用已识别却没有路径补全，看 `ide/completion/context/ArgumentContextDetector.kt`。`lookupUnqualifiedCall` 查到的 API 若带有 `paths` 类型，`apiArgument` 就把参数当作文件路径。

## 为什么能跳到 import 导入的方法？

```lua
target("app")
    on_load(function (target)
        import("hello_decl", {rootdir = "modules"})
        hello_decl.greet()
    end)
target_end()
```

假设 `modules/hello_decl.lua` 定义了 `function greet() end`。把光标放在 `greet` 上，从 `IdentifierReferenceQuery.resolve` 跟到 `analysis/resolution/identifier/IdentifierResolution.kt`。这里分两步查。

- **接收者是谁？** `analysis/imports/ImportLookup.kt` 按调用位置查可见绑定。把调用移到导入前，或移到另一个目标的回调里，就不能沿用这条绑定。
- **声明在哪里？** `analysis/modules/ModuleExportResolver.kt` 查模块导出。`ImportedModuleMemberLookup` 用接收者路径和成员名找本地声明，`findImportedMemberDeclaration` 把跳转位置交给引用查询。可对照 [引用测试](../src/test/kotlin/io/xmake/lang/xmake/ide/reference/XMakePsiReferenceResolveTest.kt) 的 `testRootDirImportedLocalModuleMemberResolvesToLocalDeclaration`。

## 文件放哪里，怎样命名

- `catalog`、`description`、`script` 和 `language/source` 放不依赖 IntelliJ 的模型。`language` 对接文件和语言，`analysis` 解释代码，`ide` 把结果展示给用户。
- 当前从 `project.xmakeAnalysis` 按需取 `catalog`、`imports`、`modules` 或 `names`。语言代码可以读取目录、监听变化，刷新由项目端发起。
- 同层目录按职责拆分，依赖保持无环。`analysis` 不依赖编辑器功能，Lua 支持独立于 XMake。查文件识别问题时，用相同内容对比 `xmake.lua` 和普通 Lua 模块。
- 包名跟目录走。单个主要类型用同名文件，紧密相关的顶层函数按职责放在一起。类型用名词，如 `ApiLookupView`，查询用动词，如 `resolvePath`，布尔值用 `isVisible`、`hasScriptScope`。包名已说明领域时，省去重复前缀。
