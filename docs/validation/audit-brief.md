# 新审计入口：系统现状

这份文件只说系统现在是什么、怎么验证，不下评价。上一轮审计的判断在别的文档里，列在第七节。先读代码和测试，形成自己的判断，再去对照它们。

**本轮审核范围（2026-12-15）**：只审 language 这一块，也就是第 48 到 91 个提交，以及最终树里 `io.xmake.lang.*` 的语言支持与和语言接合的改动。前 47 个底座提交、`clion/` 原生工作区、远程调试、IDE 实机与发布验收不在本轮，当作给定，只看语言部分与它们的接口边界。`docs/validation` 里除本文件和 `README.md` 外的文档都是旧线历史记录，每篇开头都有历史说明；其中的提交号、旧问题和旧设计选择不是 `preview-v6` 的现状，先独立形成判断再回来对照。

分支只有一个，就是 `preview-v6`。它于 2026-12-15 从 `dev` 新建：前 47 个提交是底座，后 44 个提交是语言部分。语言部分从最终树按依赖顺序一次写成，每个提交只加最终代码，不在后面的提交里删改；测试与文档各自在末尾的几个提交里。`preview-v6` 把独立审计发现的问题修好后重新折回引入它们的提交，历史形状与 `preview-v5` 相同。建法与验证见第五节末“这条线怎么建起来的（2026-12-15）”。

历史文档里的 `preview-v3`、`preview-v3-validation`、`preview-v4` 是之前几代线的名字；那些文档里的提交号属于旧线（`preview-v4` 与 `preview-v5` 分支仍留在仓库里），在新线里不是逐个对应。`preview-v6` 的代码在 `preview-v5` 的基础上带着这一轮审计发现的修复，包括 Lua 解析与标识符角色、作用域解释、补全与注释扫描、API 目录与模块路径、运行时目录刷新等；这些修复折在引入相关代码的提交里。

## 一、读的顺序

1. 构建与测试：`gradlew.bat --offline :test :tools:xmake-docs-snapshot:test buildPlugin`。
2. 平台入口：`src/main/resources/META-INF/plugin.xml`。解析器、高亮器、注解器、补全、参数提示、内联提示、面包屑、服务、设置页都在那里登记。
3. 分层：第二节。
4. 一条事实的路径：第三节。
5. 守着规则的测试：第四节。它把“客观事实”和“当时的设计选择”分开列。
6. 已知状态：第五节，每项带证据等级。

## 二、分层

| 层 | 回答的问题 | 入口 |
| --- | --- | --- |
| `lang.lua` 与 `xmake.language` | 文本怎样解析成 PSI，项目选了哪种 Lua 方言 | `LuaParserDefinition`、`ProjectLuaDialect` |
| `catalog` 与运行时服务 | 选中的 Xmake 提供哪些 API、策略、安装路径、项目事实，何时可用、何时过期 | `XMakeRuntimeCatalogService`、`CatalogSnapshot`、`ProjectApiIndex` |
| `analysis` | 光标在哪个域，名字或接收者指向什么，哪些导入可见，已解析 API 的参数有什么约束 | `PsiDomainContextQuery`、`IdentifierSemanticQuery`、`analysis/arguments` |
| `ide` | 按分析结果显示引用、文档、提示、诊断，为残缺输入推导补全 | `XMakeAnnotator`、`XMakeCompletionProvider`、`XMakeParameterInfoHandler` |

`LanguageArchitectureTest` 从 import 语句读这张表：模型层不认识平台，Lua 不认识 Xmake，上层只向下层导入，包之间没有环。

## 三、一条事实从 Xmake 到编辑器

- **运行时**：`xmake lua xmake-api-dump-v2.lua` 输出十三类来源（API 清单、类型、注册表、反射签名、取值、检查器、策略、描述文件）。`XMakeRuntimeCatalogService` 在受信任的工程里调度它，发布一份 `CatalogSnapshot`。其中的反射签名回答实例方法与内建模块的参数个数和名字；dump 还把自己的两张 API 清单互校，对不上的写进 `errors`。
- **文档快照**：`src/main/resources` 里的快照由 `tools/xmake-docs-snapshot` 从 xmake-docs 生成，描述域的参数名、类型、取值只能来自这里。每条带出处（`docs` / `kept` / `manual`），文件带文档提交号，严格模式对没有登记的保留事实失败。
- **手写**：作用域种类、描述关键字、模块路径这些运行时回答不了的事实。

三者汇到 `ApiModel`，再由 `ProjectApiIndex` 建索引。编辑器一侧，`PsiDomainContextQuery` 回答域，`IdentifierSemanticQuery` 一次给出诊断和着色分类，注解器、补全、参数提示都只读这两个结果。

### 实验开关

两个来源的回答不是 Xmake 发布的契约，各挂一个开关，默认都开。位置在 Settings › Tools › XMake Experimental，存进应用级的 `xmake.experimental.xml`；改动后已打开的 `xmake.lua` 重新解析，上一种选择画出来的东西随之离开编辑器。上游发布正式数据之后，对应的开关连同它的来源一起删除。

| 开关 | 管什么 | 关掉以后 |
| --- | --- | --- |
| `documentedCalls` | 从 xmake-docs 转写的调用形状：参数名与类型、文档列出的取值、尾表的键 | 只剩 Xmake 自己回答的名字、可用范围与检查器接受的取值；快速文档的文字保留 |
| `reflectedParameters` | 运行中的 Xmake 对自己函数的反射：实例方法与内建模块的参数个数和名字 | 这些调用不再画参数名，Ctrl+P 与补全不列参数 |

开关之后的规则只有一条：会报错的判断以运行中的 Xmake 为准，文档与反射只给它认识的名字补充含义。

## 四、守着规则的测试

| 客观事实（换了实现也必须成立） | 守着它的测试 |
| --- | --- |
| 模型层不依赖平台，Lua 不依赖 Xmake，依赖只向下，包无环 | `LanguageArchitectureTest` |
| 域由描述文件与运行时作用域种类决定，不由词法决定 | `XMakePsiDomainInterpreter` 一组、`ScopePairsTest`、`ScopeClosingLabelsTest` |
| 名字存在与否、属于哪个域、接受哪些取值，以运行时目录为准 | `IdentifierSemanticDiagnosticsTest`、`XMakeDiagnosticAnnotatorTest` |
| 一条标识符最多一条语义错误，校验优先于未解析 | `IdentifierSemanticDiagnosticsTest` |
| 坏 token、未解析名字是红字，语法错误是波浪，弃用是删除线 | `LuaSyntaxHighlighterTest`、`XMakeDiagnosticAnnotatorTest`、`XMakeColorSchemeAttributesTest` |
| 文件末尾、作用域未闭合时按 Enter 缩进一级 | `XMakeLuaTypingBehaviorTest` |
| 文档提交后作用域两端重新高亮 | `XMakeScopePairHighlighterTest` |
| 成员调用的接收者类型由接收者的绑定推断，推断不出时按未知回答 | `MemberReceiverTypeInferenceTest` |

| 设计选择（可以换，换了要同步测试与文档） | 钉着它的测试 |
| --- | --- |
| 三色两字重的主题，DSL 取 `dedc96` | `XMakeColorSchemeTest` |
| 作用域色、DSL 色与主题各色的 OKLab 距离下界 | `XMakeColorSchemeTest` |
| 解析恢复之后的名字判定保持沉默 | `XMakeIncompleteInputTest` |
| 文档转写的调用形状挂在实验开关后 | `XMakeDocumentedCallsSwitchTest` |
| 运行时反射的参数名挂在实验开关后 | `XMakeReflectedParametersTest`、`XMakeReflectedParametersRecordingTest` |
| 文档事实按种类过门：参数名只看开关，取值还要版本不老于基线 | `XMakeDocsFactGateTest` |
| 文档快照每条带出处，严格模式对未登记的保留事实失败 | `DocsSnapshotGeneratorTest` |
| 刚成功过的 configure 不重复执行，换一个 configure 照常执行；构建配置、工程目录、工具包或已保存的描述文件变化使该记录失效 | `RecentConfiguresTest` |

第一列是审计的前提。第二列是审美或取舍，新审计可以质疑它，但改它属于决策，不属于修缺陷。

## 五、已知状态（2026-12-15）

证据等级：**已验证**指有测试或真实运行；**已修**指本轮改动并有回归；**未验证**指只有代码阅读；**待定**指需要用户决定。

| 事项 | 状态 | 证据 |
| --- | --- | --- |
| 底座 | 已验证（构建与打包）；运行行为未验证 | 见本节末“这条线怎么建起来的（2026-12-15）” |
| 原生工作区在未受信任的工程里也重载模型 | 已修；只有读码与编译 | `XMakeWorkspace.reloadModel` 开头检查 `TrustedProjects.isProjectTrusted(project)`，未受信任时写日志并返回；`init` 里注册 `project.runWhenTrusted(project) { scheduler.scheduleAutoReload("the project was trusted") }`，用户信任工程后调度一次自动重载。`XMakeProjectTrust.kt` 提供 `runWhenTrusted`。提交是原生工作区阶段末尾的 `fix(clion): reload the xmake model only in a trusted project`。主模块四处信任判断（信息管理、运行时目录、编译数据库同步、执行目标同步）不在这一笔里。CLion 模块没有测试源码，这一条没有用例 |
| 根脚本名常量 | 已修 | `XMAKE_LUA_FILE_NAME` 只有 `ProjectDescriptionFile.kt` 一处定义，clion 的三个文件从 `io.xmake.lang.xmake.catalog` 读它；提交 `refactor(clion): read the root script name from the catalog` |
| 弃用的 include 别名怎么报 | 已验证 | 描述域和全部配置域都可用，仍报弃用警告加删除线：`XMakeApiCallValidation.unavailableApiIssue` 的严重度是 WARNING，经 `IdentifierDiagnosticProjection` 到 `XMakeDiagnosticKind.DEPRECATION`；`XMakeDiagnosticAnnotatorTest` 在根作用域和 target 作用域都期望只有警告，不报错误 |
| 全量测试 | 已验证 | 新尖端含打包全量：主模块 258 个测试类、1848 个用例，文档快照工具 17 个，零失败。语言部分的 44 个提交各自在独立检出里编译通过（主模块、测试、clion），底座重建的 29 个提交各自从干净状态构建并打包通过。`XMakeExecutionTargetSyncServiceTest` 在六路并行满载时曾等不到通知失败过一次，单独重跑通过；并行构建下 `ProjectLuaDialectTest` 偶发失败过，已改为等重新解析落地后再断言高亮 |
| 用例审查 | 已验证 | 2026-12-12 那一轮：全部 247 个测试文件扫过时序与 DSL 调用点，重点读了约 30 个类；结论与处置见发布清单的“用例审查”。当时新增一条：四个测试类在构造时取应用服务，过不过取决于运行顺序，单独跑就失败，已修。夜里又按模式扫了一遍全部 251 个文件，只多修一处 tearDown；源码里声明的 1723 个具名测试与 Gradle 实际执行的逐类对过，全部执行 |
| 文件末尾按 Enter 的缩进 | 已验证 | `XMakeLuaTypingBehaviorTest`，5 个用例 |
| 作用域两端高亮在输入后恢复 | 已验证 | `XMakeScopePairHighlighterTest` |
| 每个标识符都整文件扫描语法错误 | 已修 | 语法错误由 `PsiDomainFileModel` 一次读入，`IdentifierSemanticQuery` 只读这份结果 |
| dump 把半张官方清单当完整清单 | 已修 | dump 互校两张 API 清单，对不上的写进 `errors`；真实 xmake 3.1.2 上无错误 |
| 方言修改计数非原子 | 已修 | 方言计数在 `ProjectLuaDialect` 一处读写 |
| 解析恢复的抑制范围偏宽 | 有意的取舍，未改 | 见 `IdentifierSemanticQuery` 的注释与发布清单 A02 |
| 作用域配对高亮在目录刷新、拆分编辑器下的表现 | 已验证 | 目录给出另一个答案后重画，同一文件的两个编辑器各显示自己的配对 |
| `receiver:` 与未闭合参数表的补全恢复上下文 | 已验证 | 未闭合的选项表、实参字符串、接收者后的冒号，补全与闭合时一致 |
| 不可信工程下不启动读脚本的探测 | 门已有，用例已验证；沙箱首开未验证 | `XMakeRuntimeCatalogServiceTest`：未信任时不排队、不启动 dump、不记尝试。全新配置的隔离沙箱首开仍未做 |
| Plugin Verifier、IDEA 与远端实机、候选 ZIP 全新安装 | 未验证 | 发布清单“发布候选的验收” |
| CLion 编译数据库更新后的 `Cannot get compiler information` | 未定位 | 发布清单 A11 |
| 配色 | 待定 | `dedc96` 是“能接受”，不是定稿 |
| 版本门控的口径 | 已定并落地 | 参数名只看开关，取值与选项键还要版本不老于基线，读不出版本按更旧处理；`XMakeDocsFactGateTest` |
| 反射签名接到参数消费者 | 已验证 | 真实录音夹具 574 条、可用 549 条；`XMakeReflectedParametersTest`、`XMakeReflectedParametersRecordingTest` |
| 文档快照的出处与严格生成 | 已验证 | 按 xmake-docs `1be02635` 重生成并通过严格模式；`DocsSnapshotGeneratorTest` |
| 上游需求 U1 到 U7 | 待定 | knowledge-sources.md 第七节；提交前须项目负责人终审 |
| 同一件事只做一遍 | 已修 | 作用域调用由 `DescriptionScopeCallClassifier` 一处判定；Lua 字符串去引号、文件的标识、一级缩进的宽度、补全读的文件、补全副本背后的文件、`namespace` 关键字各只有一处；三个字符串引用共用一个提供者和一个基类；取目录与分析只有 `xmakeCatalogSource` 与 `xmakeApi` 两条入口 |
| 一个文件只讲一个故事 | 已修 | 110 行以上的 58 个文件与 110 行以下的 288 个文件都通读过。拆开的是：补全提供器、域解释器、名字可见性、`XMakeDescriptionDomainRules`、`LuaIdentifierCallSyntax`、`LuaCodeStyleSettings`、`ImportBindingDestinations`、`ImportDeclarationCollector`、`ResolvedImportModuleView`、`MemberCallKind`、`ModulePathHelpers`；另有寄居在别的文件里的共享符号各归自己的文件 |
| 判为一件事、没有拆 | 看过，未改 | `LuaCallArgumentShapes` 连同函数体所在的调用，`LocalModuleSearchStrategy` 连同它的搜索参数，`ImportModuleFileResolver` 的两半，`PsiDomainFileModel`：它们是同一个问题的值与读它的类，或同一次解读的结果 |
| Lua 支持的包环 | 已修 | Lua 分八层、17 个包，全部语言包都查环；`LanguageArchitectureTest` |
| 读入口的守卫 | 看过，未改 | 语言模块里 `assertReadAccessAllowed()` 18 处、`isDisposed` 判断 29 处，各入口检查的条件不完全相同。它们是平台的断言与守卫，不是对同一个问题的两种回答；统一会改动工程已释放或元素已失效时的行为，这一带没有测试 |
| xmake 的词表 | 看过，未改 | API 前缀在 5 个文件、API 类型名在 3 个文件、作用域关键字在 `ConfigurationDomainTypeKeywords` 之外的 2 个文件里各写了一遍。逐处核对，每处回答的是不同的问题：哪个前缀写属性、表的键依次试哪个前缀、注册的类型是什么、参数是什么形状、补全给什么。没有两处回答同一个问题 |

### 这条线怎么建起来的（2026-12-15）

底座 47 个提交：

- 编译器支持 18 个（第 1 到 18 个，沿用原提交，正文照旧）。
- 工程模型 3 个、工程目录 3 个、图标 1 个、原生工作区 21 个、远程调试 1 个，共 29 个重做。每段是单故事的提交，修的是哪一段的代码就写在哪一段里。工程目录段的两个提交带着两条原来落在后面阶段的修复：构建目录排除时记日志、被取消的建议不弄坏主机。
- 原生工作区段末尾是信任提交（`fix(clion): reload the xmake model only in a trusted project`）：`reloadModel` 开头检查工程是否受信任，未受信任时记日志并返回；`init` 里注册 `runWhenTrusted`，工程受信任后重新调度自动重载；同时加入 `XMakeProjectTrust.kt`。

原生工作区段的改法：

- 链接状态只有一个来源（平台的 `CidrWorkspace` 状态）和一扇门：`io.xmake.nativeModelSupport` 扩展点，核心模块读 `Project.hasNativeModel` 与 `Project.nativeModelTargets`，clion 内读 `Project.hasLinkedWorkspace`。`XMakeProjectModelLink` 服务与 companion 的 `getInstance` 去掉了。
- 重载级别用 `ReloadKind` 枚举，不再用布尔参数；等待中的重载只有一个变量 `pendingKind`。
- `XMakeWorkspace` 从 1272 行拆成工作区（483 行）、提交器 `XMakeModelCommitter`（287 行）、编译器映射与路径 `XMakeModelCompilers`、`XMakeModelPaths`（238、81 行）、调度器 `XMakeReloadScheduler`（257 行）。
- 旧版本的迁移路径去掉：那些状态从未落盘。
- 原先落在后面阶段的四条修复写回引入它们的提交：脚本暂存到构建主机读得到的位置（ssh 走参数，wsl 问发行版）、模型路径问发行版、描述文件变化时丢弃 configure 的复用、模型读不出时各有各的日志。它们的测试留在这条线有测试源码的地方。

看过、没有改的：clion 模块里八处 `drvfsToWindows` 不是缺陷。五处在 `XMakeManagedCompilerKind` 里是“默认盘符挂载下的 Windows 原生编译器”的判定，其余路径走远程探测；`modelBaseDirectory` 的 `/mnt/` 特例是代码里写明的决定；`xmakeModelProjectRoot` 只会看到虚拟文件路径（一次性的平台测试实测，本地文件报告的是 `C:/Users/...`）。`displayNameOrType` 保留，因为 `displayName` 在根模块是 internal。

语言部分 44 个提交，从最终树按依赖顺序一次写成：

- 构建与工具 4 个：忽略本地 code graph 数据、整理 import 并固定编辑规则、文档快照的 Kotlin 子项目、ANTLR 与序列化插件。
- Lua 9 个：语法与 PSI 适配器、PSI、表达式形状、字符串与注释、解析器、声明与调用、高亮、格式化、输入与补全与导航。
- xmake 的模型 4 个：作用域与关键字、API 目录、clion 从目录读根脚本名常量、注册 xmake.lua 语言。
- 分析 7 个：域解释、标识符分类与诊断、API 模型索引、模块与导入、导入查找、可见符号与引用、校验与语义查询。
- IDE 5 个：高亮与注解、补全、文档与折叠与参数提示、导航与引用、设置与资源。
- 与底座接起来 8 个：工具类辅助（最新请求、命令行）、工作目录校验、编辑器动作、工具包与信息管理与工程文件、运行时目录服务、运行命令、视图装饰、移掉旧的预览实现 `io.xmake.file` 包。
- 测试 6 个：夹具（含工具子项目的构建脚本调整），Lua、目录与描述、分析、编辑器、工程集成各一组。
- 文档 1 个。

每个提交只加上最终树里的文件与内容，不在后面的提交里删改；唯一的删除是移掉旧的预览实现。依赖顺序由最终树文件之间的 import 决定，每个提交之后编译通过。同一条线里没有修复跨阶段存活：原来落在底座代码上的修复，或在底座阶段里带着（信任检查、两个工程目录修复），或在语言部分的集成提交里带着（主模块的四处信任判断、根脚本名常量、描述文件变化时重问 xmake 等）。

`preview-v6` 沿用同一套 47 个底座提交和 44 个语言提交的消息与依赖顺序，把独立审计发现的问题折回引入相关代码的提交，而不是另加修复提交。修复涉及：Lua 解析恢复不再误伤调用结果赋值、表键与赋值目标的角色判定、成员名不参与词法可见性、注释与长字符串扫描、补全插入字符与字符串内容替换；域解释器对遮蔽或成员结构调用的门卫、局部函数作用域计算改为不可变、描述文件加载顺序与模块搜索回退；API 目录的空类型规范化、废弃 include 别名的可用域、全局 set_policy 不再合成假模型、注册提供者投影与内置函数识别、调用链与调用目标定义统一；扩展模块区分可调用模块与成员函数、apiType 为空时的签名回退、运行时目录刷新接口合并与所属工具包判断、缓存依赖与模块搜索环境；IDE 侧的结构视图图标与位置、选项设置页的层级、策略解码的向前兼容与 dump 长度按字节校验。

验证（构建与测试为已验证，运行行为为未验证）：

- 底座的 47 个提交各自从干净状态构建并打包，全部通过：编译器支持 18 个，重做的 29 个。
- 语言部分的 44 个提交各自在独立检出里编译通过（主模块、测试、clion）。
- 语言部分 8 个阶段的尖端各跑过一次含打包的验证：六个没有测试源码的尖端（构建工具、Lua、xmake 模型、分析、IDE、集成）跑 `:clean buildPlugin`，测试与文档两个尖端跑含打包的全量。全量从干净状态通过：主模块 258 个测试类、1826 个用例，文档快照工具 17 个用例，零失败（`gradlew.bat --offline --no-build-cache :clean :test --rerun :tools:xmake-docs-snapshot:test --rerun buildPlugin`）；新尖端的树与那次全量的树相同。`preview-v6` 的独检出 44 个语言提交逐个编译通过，底座的 47 个提交沿用 `preview-v5` 的构建验证，8 个阶段尖端与最终尖端重新验证。
- 新底座的代码没有在 IDE 里运行过：链接、解除链接、重载、WSL 与 SSH 上的行为只有编译和单元测试这一层。
- 新写的 44 个语言提交都使用 Conventional Commits 标题，不超过 72 字符，没有正文；其中两个构建整理提交（`chore: ignore the local code graph data` 与 `style: order Kotlin imports and pin the layout`）没有 scope，其余 42 个是 `type(scope): subject`；编译器支持的 18 个提交正文照旧。

## 六、给新审计的规则

- 一条发现要带代码位置或复现步骤。没有位置的判断不写进结论。
- 测试声明的是一条不变量。测试与真实语义冲突时，先判断哪一方对，再改；不要为了让测试通过去改语义，也不要因为测试绿就认定语义对。
- 历史文档只作对照。它们记录的是当时的判断，其中一部分已经被后面的实现更新。
- 不向上游提交 PR 或评论，除非用户审核过。

### 验证时怎么做

这一节只写会浪费时间的坑。

- **增量编译会留下过期的测试类。** 主代码改了公开签名而测试源码没动时，`compileTestKotlin` 可能只重编改动的测试文件，运行时报 `NoSuchMethodError`，看起来像代码错了。改过主代码的签名后先跑 `gradlew.bat :compileTestKotlin --rerun`，或者从 `:clean` 起步。
- **不带 `--no-build-cache` 的全量同样会这样。** 2026-12-15 在一个新建的检出里，同一个提交不带这个参数时 1805 个用例里 1464 个在 `XMakeTestCase.tearDown` 报 `NoSuchMethodError`，带上以后一个都没有，即使两边都从 `:clean` 起步。没有追到 Gradle 里是哪一份输出过期，所以单独跑一个用例、一个类时也带上它。
- **ANTLR 的增量生成也会错位。** `LuaParser.tokens` 与 `LuaLexer.tokens` 的编号可能对不上，语法面忽然大面积 `mismatched input`。`:clean` 之后重新生成即恢复，不是语法或代码错了。
- **可信的全量验证只有一种。** `gradlew.bat --offline --no-build-cache :clean :test --rerun :tools:xmake-docs-snapshot:test --rerun buildPlugin`，然后看 `build/test-results/test` 里文件的时间，确认结果确实是这一次写的。离线可用，依赖都在本机缓存里。
- **逐提交验证要在独立检出里做。** `git worktree add --detach <目录> <提交>`，再在那个目录里跑 `gradlew.bat -p <目录> …`。不切目录的脚本量的是当前工作树，不是那个提交。
- **`:verifyPlugin` 在线会卡住。** 2026-12-12 它下载了两个 IDE 发行包之后 17 分钟没有产出，也没有网络活动，没有完成过。要跑就单独跑并给时间上限。
- **等异步变化的测试不要在循环里调用夹具的 `doHighlighting()`。** 它在高亮期间自己派发排队的事件，而这段时间平台禁止模型变化，排队的重新解析落进去就报 `PSI/document/model changes are not allowed during highlighting`。等 PSI，最后调用一次，见 `ProjectLuaDialectTest`。
- **多路并行验证按树哈希逐个对账。** 结果的条数不等于覆盖到的位置：几路工人各按步长取提交，停在中途时没有验证到的是分散的那些。
- **提交前只编译不够，架构测试要跑。** `LanguageArchitectureTest` 读的是源文件的 import 与包名，移动符号、换用别的层的类型时最容易被它拦下。2026-12-14 第二轮有两条分层违规因为只编译没跑测试而进了历史，撤掉一条提交、改了一条提交之后重排。
- **等真实时间的用例在并行验证里可能失败。** `XMakeExecutionTargetSyncServiceTest` 等的是 10 秒内的一条通知；六路并行时它失败过一次，单独重跑通过。并行验证里失败的提交先单独重跑，再判断是不是提交的问题。
- 构建开头那句 `configuration cache cannot be reused because file '.intellijPlatform\...' has changed` 每次都有，无害，不用查。
- 验证完 `gradlew.bat --stop`，不给下一次留守护进程。

## 七、历史文档

下面都是上一轮的记录，含当时的判断。这些文档写于 `preview-v4` 及更早的线，其中的提交号属于那些线（`preview-v4` 与 `preview-v5` 分支仍在仓库里），在 `preview-v6` 里没有逐个对应的提交。`issues.md`、`ide-behavior-matrix.md`、`syntax-matrix.md` 与 `inputs/` 下的报告同样是旧线记录，只作对照。

| 文档 | 内容 |
| --- | --- |
| [error-and-highlighting.md](error-and-highlighting.md) | 错误通道与主题的迭代，按题目收拢过 |
| [language-design-audit.md](language-design-audit.md) | 语言设计的自上而下审查 |
| [language-release-checklist.md](language-release-checklist.md) | 执行清单与验收 |
| [knowledge-sources.md](knowledge-sources.md) | 每条事实的来路与漂移风险 |
| [completion-deep-dive.md](completion-deep-dive.md) | 补全链路的长期记录 |
| [first-session-brief.md](first-session-brief.md) | 第一轮验证会话的交接简报，2026-11-21，已从仓库根目录归档 |
| [inputs/2026-12-13-xmake-lua/README.md](inputs/2026-12-13-xmake-lua/README.md) | 2026-12-13 对旧预览（preview-v2）的架构审查。那上面有一轮没有进这条线的语义修复，报告记了它们的做法、复现实验、探针和逐文件索引；它自述全量 2249 个用例零失败，没有做 IDE 运行时验收 |
