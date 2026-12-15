# Xmake Lua 设计复审

> **历史记录。** 这是上一轮审计的记录，含当时的判断。新一轮审计从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。


**保留 Lua 解析层、Xmake 分析层、运行时 Catalog 和 IDE 适配层。** 当前分层能约束依赖方向，但多个调用路径独立回答「这个位置能调用哪个 API」。最值得改的是让答案有明确的归属，特别是调用可用性、编辑器恢复信息及工程上下文。包移动和类型合并按已经观察到的行为问题推进。

审查基线为 `preview-v3-validation` / `4bf81842`。本轮重跑 8 个相关测试类，**228 个测试通过**。范围包括架构约束、Catalog 服务与索引、作用域模型、参数提示、参数补全、残缺输入和 import 导航。另在临时目录用本机 Xmake `3.1.2+HEAD.5d21e9daf` 跑了 7 个 `xmake show -l targets` 探针。下文区分 Xmake 实测行为、插件源码可断定的行为以及需要 IDE 回归的部分。

架构测试扫描整个语言模块的导入和注册。函数与类的细读沿解析、上下文、Catalog、调用解析、跨文件导入和 IDE 消费路径展开，覆盖的是关键链路。复跑本次 Gradle 检查可用以下命令。

```powershell
.\gradlew.bat --offline :test --tests '*LanguageArchitectureTest' --tests '*ProjectApiIndexReloadTest' --tests '*XMakeRuntimeCatalogServiceTest' --tests '*XMakeParameterInfoHandlerTest' --tests '*XMakeArgumentValueCompletionTest' --tests '*XMakeCompletionEditorBehaviorTest' --tests '*PsiDomainContextQueryTest' --tests '*XMakeImportReferenceTest' --rerun
```

## 1. 一行代码到一个类

| 代码 | 判断与最小调整 |
| --- | --- |
| `firstStringArgument(args)` 递归寻找第一个 `LuaString` | **改。** 名字承诺「第一个参数是字符串」，实现却允许从第二个参数、嵌套表达式或动态拼接里拿到字符串。`target:set(key, "kind")` 的属性即 `key` 的值。只读 `arguments.firstOrNull()`，再验证该实参整体是受支持的静态字符串。把无首参、动态首参、后续字符串和复杂接收者作为反例。 [修复后的参数形态](../../src/main/kotlin/io/xmake/lang/xmake/analysis/calls/InstancePropertyCall.kt#L10) |
| `Surface.acceptsAt(name, scopeName)` 以 `null` 代表任何缺少配置类型的位置 | **改。** `null` 同时可能是描述根、脚本域，或没有证据。三者不能共用 `scopeName == null` 这条放行规则。当前 API 索引已经把描述根视作 target scope，再复用其可用性规则；脚本和未知环境继续明确区分。`typeOf` 的后缀回退也应限定在已选定的 API 上，避免任取同名 scope 的类型。 [参数用的视图](../../src/main/kotlin/io/xmake/lang/xmake/analysis/arguments/XMakeArgumentCatalog.kt#L41) · [正式可用性](../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/ApiContextualAvailability.kt#L19) |
| `globalsOf` 用 `LuaFunctionDefinition` 过滤函数体内的赋值 | **改。** ANTLR 的命名函数声明是 `stat → funcbody`，`LuaFunctionDefinition` 对应匿名函数表达式。注释承诺排除函数体内赋值，当前过滤漏过命名函数。用覆盖两种语法的 `LuaFunctionBody` 边界判定，再用命名、局部和匿名函数三组夹具复验。 [全局名采集](../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionFiles.kt#L60) · [Lua 语法](../../src/main/antlr/io/xmake/lang/lua/grammar/LuaParser.g4#L48) |
| `CallAnalysis` 同时记录 `intent` 和 `source` | **顺手收敛。** 两个枚举目前表示同一组选择，构造器允许 `EDITOR_RECOVERY_CALL_HEAD` 搭配默认的 `STABLE_PSI`。生产代码主要读 `source`，`intent` 的读点在测试。让一个字段表达这一事实，或由一处构造器推导另一字段。保留「恢复结果只能用于编辑辅助」的行为。 [调用事实](../../src/main/kotlin/io/xmake/lang/xmake/analysis/classification/call/CallAnalysis.kt#L5) · [引用门控](../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/reference/IdentifierReferenceQuery.kt#L35) |
| `XMakePsiDomainInterpreter` 集中维护域的进入、退出和作用区间 | **保留主体。** 命名空间、scope、hook 和普通函数调用相互影响，状态推进保持在一个可顺读的地方有价值。类的长度不足以说明要拆。只有当「从 PSI 找事件」和「按事件推进状态」能分别给出不变量及测试时，才抽独立边界。 [域解释器](../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/XMakePsiDomainInterpreter.kt#L33) |

## 2. 调用设计

现在参数提示用 `LuaArgs → apiNameOf → Surface → signatures`。参数值补全有自己的局部遮蔽、导入形态、接收者和作用域判断。文档走引用解析，诊断和高亮则已经共享 `IdentifierFactSnapshot`，但引用的导航投影仍单独找实际目标。由此得到两条不同的修改依据。

- **同名局部函数问题应先修参数提示。** Xmake 探针里的 `local function set_kind(my_value) ... end` 确实走本地 Lua 函数。参数提示路径没有相应的遮蔽检查，参数值补全已有普通调用的遮蔽门和回归测试。应保留那条测试，并补参数提示的同名反例。 [参数提示查询](../../src/main/kotlin/io/xmake/lang/xmake/ide/parameterinfo/XMakeCallParameters.kt#L17) · [补全已有检查](../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/CompletionContextDetector.kt#L57) · [补全回归](../../src/test/kotlin/io/xmake/lang/xmake/ide/completion/XMakeArgumentValueCompletionTest.kt#L305)
- **已解析调用和编辑器候选可以共用事实，必须保留不同的查询。** 完整调用查询回答「这个调用解析到哪个 Lua 声明、Xmake API 或实例方法，有没有足够证据」。候选查询回答「在此位置和前缀下可以建议什么」。源码文档、参数提示和实参检查复用完整调用的结论，补全使用相同的上下文和符号解析规则；输入不完整时可额外使用恢复信息。导航生成 PSI 目标和参数提示显示活动参数行依然由各自的适配器处理。 [引用查询](../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/reference/IdentifierReferenceQuery.kt#L11) · [名称解析](../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/XMakeIdentifierResolver.kt#L26)

先修最小行为差异，再看哪个查询形态被两个消费者共用。`target:set("kind", value)` 既是对实例方法 `set` 的调用，也是对 `kind` 属性的操作。保留这两个事实，导航可定位 `set`，参数功能可解释 `kind`。只把它扁平化成 `set_kind` 会让后一层重新猜接收者和作用域。对于普通 `set_kind` 和实例属性，两条路径可以共享参数含义，适用范围和调用身份仍各自有根据。

## 3. 模块内部与模块组合

| 边界 | 判断与审查方法 |
| --- | --- |
| Lua PSI → Xmake | **保留。** 语法、词法作用域、字符串字面量、括号输入各有可复用实现。`XMakeParserDefinition` 指定 Xmake 文件和项目语法能力。编辑时恢复与运行时语法可以不同，验证边界应覆盖同一片段在不同 Lua 引擎的表现及改方言后的重解析。 [解析入口](../../src/main/kotlin/io/xmake/lang/xmake/language/XMakeParserDefinition.kt) · [方言](../../src/main/kotlin/io/xmake/lang/xmake/language/ProjectLuaDialect.kt#L48) |
| Catalog → 索引、域、合成声明、方言 | **改发布和读取契约。** `Unavailable()` 的对象身份导致 API 索引重复读取无法提交。运行时还分开发布 `answeredFor`、API 与策略快照，期间读者可能按新归属读到旧数据。以一次发布提交对外可见的不可变状态，记录回答者和代数。一项语义查询以同一份有效输入为准，API 与策略可以保留各自的内容版本。方言按实际生效的前后状态比较，避免 A、B 为同一引擎时，等待阶段临时按 5.5 解析的 PSI 在 B 成功后未重解析。也可以定义等待期间保持前一语法的明确策略，但须覆盖已打开文件和新打开文件，固定方言优先。 [运行时发布](../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogService.kt#L277) · [索引重试](../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/ProjectApiIndex.kt#L32) · [域缓存版本戳](../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/PsiDomainModelCache.kt#L22) |
| 共享分析 → IDE | **缩小 API 直达路径。** 保留 `ProjectAnalysisParts` 作为组合位置。现有 `XMakeProjectSemantics` 给不同消费者提供 Catalog、导入和类型接口，直接拆成多项全局 service 只会增加查找。新增行为优先经有明确输入的查询，签名和参数规则从 `ide.completion` 移到共有的使用点。项目依赖名的事实放回描述分析，`ide.reference` 保留 PSI 跳转适配。对新的依赖方向加自动约束，先让错误用例失败，再移动实现。 [项目接口](../../src/main/kotlin/io/xmake/lang/xmake/analysis/project/XMakeProjectSemantics.kt#L18) · [组合位置](../../src/main/kotlin/io/xmake/lang/intellij/project/ProjectAnalysisParts.kt#L15) · [项目名称查询](../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/XMakeDeclaredNames.kt#L19) |
| import 语句 → 文件、绑定、成员 | **保留阶段。** 模块文件路径、`alias` 引入的名字、`local x = import(...)` 的返回值捕获和 `inherit` 暴露的成员各回答不同问题。导航已有共同文件解析器，绑定选择和按读点可达性也分开。保留这些区分。`ImportLookupView` 每次查询打开读操作、内部又惰性派生多个映射，是否合并取决于调用点量测和读锁审查。应先给每个查询写清读锁及结果寿命。 [文件解析](../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/ImportModuleFileResolver.kt#L17) · [绑定索引](../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportBindingDestinationIndex.kt) · [查询视图](../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportLookupView.kt#L20) |

Catalog 的信任检查归在**启动运行时进程的边界**。首读只是触发入口，具体探针会加载项目描述，因此要核实安全模式确实阻止进程并在授权后触发一次刷新。JetBrains 的 SDK 明确要求会自动执行项目代码的功能受 Trusted Project 保护。当前源码未找到插件自己的门，安全模式本轮未实机检查。 [JetBrains Trusted Project](https://plugins.jetbrains.com/docs/intellij/trusted-projects.html) · [刷新路径](../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogService.kt#L194) · [描述探针](../../src/main/resources/scripts/xmake-api-dump-v2.lua#L355)

## 4. 与 Xmake 实际行为对齐

| Xmake 探针观察 | 设计结论 |
| --- | --- |
| 描述根 `set_kind("binary")` 成功；根 `set_showmenu(true)` 报未知接口；在 `option()` 里调 `set_kind` 也报未知接口 | Xmake 的描述根具有 target 语义。`ProjectApiModelIndex` 和 `ApiContextualAvailability` 这条路径应保留。实参补全里「根接受所有 scope API」的分支应该修。 |
| 局部 `set_kind` 执行的是 Lua 定义 | 同名 Xmake Catalog 命中只能在可见的 Lua 声明之后考虑。 |
| 嵌套目录只设 cwd 选 `outer`，显式 `-P .` 选 `inner` | 当前插件常规命令只设 cwd，静态分析向上找最外层的规则与这次实测一致。撤销「嵌套工程一律改成最近根」这一改动方向。仅在明确支持显式工程选择、或已知运行时使用了其他根时，补一致性夹具。配置目录与实际 root 是否需要严格绑定应先明确产品行为。 |
| `if false then includes("skipped.lua") end` 不加载文件；同一个 `count.lua` 连续被 include 两次会执行两次 | `DescriptionFiles.walk` 的静态候选和 Xmake 实际执行过的描述文件是两种证据。当前图逐文件去重，`DescriptionIncludesLoads` 只验证静态参数，不判断执行守卫。可保留从字面量导航到潜在文件，跨文件名字解析不要把明确未执行的 include 当成确定可见。若要保留重复执行顺序，用路径上的环检测作终止条件，文件集合和加载事件分开。先覆盖可证明的分支、未调用函数和重复 include；一般动态 Lua 继续保守处理。 |

复现用命令为 `xmake show -l targets`，显式根对照为 `xmake show -P . -l targets`。最后一组从 `n = 0` 开始，每次加载 `count.lua` 做 `n = n + 1`，最终只看到 `loaded_2`。对照实现见 [项目根搜索](../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionFiles.kt#L140)、[命令工作目录](../../src/main/kotlin/io/xmake/run/command/XMakeCommandFactory.kt#L277)、[include 参数观察](../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionIncludesCallObservation.kt#L48) 和 [描述图遍历](../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionFiles.kt#L200)。还需把这些反例落成插件夹具，以确认每个 IDE 入口的旧行为和修复后行为。

## 对 Luna 清单的复审结论

| 任务 | 裁决 |
| --- | --- |
| **L01** | **必须改。** 热查询要有界返回，快照归属一致。新增同引擎 A/B 切换、等待期间打开文件和固定方言用例。 |
| **L02** | **发布前验证。** 若安全模式可自动运行 dump，在进程边界加信任门，连同授权后刷新一起验收。 |
| **L03** | **必须改。** 先处理参数提示不看遮蔽、属性首参识别错误、实参补全放宽 root 三个具体问题。已有正确行为的前端继续复用原有规则。 |
| **L04** | **分开做。** 共享调用与参数规则随 L03 落地。运行时反射参数的接入单独判断收益，包装器参数不在未验证时覆盖文档和 DSL 注册。 |
| **L05** | **缩小工程根改动，补跨文件正确性。** 保留默认最外层规则，先修函数体全局名泄漏和静态 include 证据等级。一般动态执行和精确重复语义以出现可复现的用户问题再扩展。 |
| **L06** | **待量测。** 功能正确性场景先断言，缓存粒度、共享描述图、查找性能再凭冷/热数据决定。 |
| **L07** | **随行为收尾。** 用测试锁住新增规则，移动确有多个消费者的逻辑。保留 Lua 薄适配器、导入阶段、域解释器主状态推进。 |

每个改动的审查问题是：变量和函数名是否准确描述它读的对象，调用方是否能从签名知道事实的来源和适用范围，同一规则能否在一处改全，出现未知状态时能否解释为什么只给候选或暂不判断。先用反例钉住这四点，再决定是否引入新类型或新包。
## 错误与高亮（2026-12-11）

这一轮把“标红”拆开看了。编辑器里的红色不是一条链路，而是四个平台通道叠加的结果：词法坏 token 走 `BAD_CHARACTER`，语法错误走 `ERRORS_ATTRIBUTES`，语义校验走注解器的 `GENERIC_ERROR_OR_WARNING`，未解析名字走本地检查的 `LIKE_UNKNOWN_SYMBOL` → `WRONG_REFERENCES_ATTRIBUTES`。后两者在 Darcula 下一个只有波浪、一个只有红字，在 Default 下一个只有波浪、一个红字加波浪；坏 token 在 Default 下还是粉底。用户看到的组合全部能从平台的 `DefaultColorSchemesManager.xml` 里对上。

裁决：语义诊断只保留一个展示器。注解器已经为每个标识符算了一次诊断，原先却把未解析那一半交给检查，并用 `DiagnosticPresentationPolicy` 在两个展示器之间分流；这是历史实现，不是语义上的区别。现在 `IdentifierSemanticQuery` 一次算出诊断与着色分类，`IdentifierDiagnosticProjection` 规定一个标识符最多一条语义错误（校验优先于未解析），`DiagnosticAnnotationStage` 给所有语义错误同一个 `ProblemGroup`，视觉交给 `DiagnosticAnnotationPresentation`。本地检查、分流策略、描述文件一并删除。词法坏 token 改用 `XMAKE_LUA_BAD_TOKEN`，fallback 到 `WRONG_REFERENCES_ATTRIBUTES`。

2026-12-12 用户追问红色波浪线好不好看、Kotlin 是怎么做的，视觉又定了一次。读本机 IDEA 2026.3 的 Kotlin 插件，`KotlinDiagnosticHighlightVisitor.getHighlightInfoType` 按诊断种类决定视觉：未解析家族是红色文字，弃用是删除线，其余错误按严重度走波浪。xmake 的词汇表正好同构，`interpreter.lua` 把 Lua 的 nil 调用改写成 `unknown interface: x(), please check the api name or its scope`，名字不存在与 API 放错作用域是同一条错误。所以这三类合成一个未解析家族，画红色文字。坏 token 跟 Kotlin 对未闭合字符串的做法，也是红色文字。

半截输入按证据分级：含语法错误的最外层语句里，未解析名字沉默（`target:name` 的恢复树不可信）；校验错误保留（未闭合 `on_load` 里的 `add_files` 确实不在脚本域）。文件级“是否有语法错误”用缓存，正常文件不重复扫树。另一个被合并通道暴露出的缺陷是本地函数变量遮蔽 API：`local set_policy = function(...) end` 的调用此前被报未解析，现在可见的本地声明先回答调用。

主题这边，亮色“像没高亮”有确切原因：Default 方案的 `PREDEFINED_SYMBOL` 只有斜体、`CLASS_NAME` 回退黑色、`FUNCTION_CALL` 为空、`FUNCTION_DECLARATION` 缺省。新增 `xmake-lua-light.xml` 给描述域 API、配置域入口、内建、脚本 API、函数声明和表键明确前景色；Darcula 保留原调色板，把 `baseAttributes` 从错误的短名改成真实的 `DEFAULT_*` 外部名。演示文本补上 `scriptApi` 和一条未闭合字符串。完整通道表、颜色表与验证见 [error-and-highlighting.md](error-and-highlighting.md)。
