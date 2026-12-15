# Xmake Lua 上线审查与 Luna 执行清单

> **历史记录。** 这是上一轮审计的记录，含当时的判断。新一轮审计从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。


审查基线为 `preview-v3-validation` / `4bf81842`（2026-12-11）。本轮优先交付 Language 的修复计划，其他插件模块的发现留在文末。本清单中的「静态确认」指已追到具体代码路径，「待复现」需要先用夹具或 IDE 验证。逐项保留复现、结果和测试命令，发布前由项目负责人审核。上游 PR 和评论交由项目负责人做最后审核。

执行前看 [设计复审](language-design-audit.md#对-luna-清单的复审结论)。复审确认 L01/L03 要改，调整了 L04/L05 的范围，并补充了 Xmake 实测与针对性测试。

## 本轮落地

| 任务 | 已实现 | 交接时继续核对 |
| --- | --- | --- |
| L01 | 运行时一次发布回答者、API 和策略。API 与合成声明查询都从一个快照完成，避免等待 Catalog 对象身份稳定。等候的新安装报告相同 Lua 引擎也能通知重解析。 | 候选 IDE 中手动切 profile，检查已打开和新打开文件的方言、文档及导航。 |
| L02 | 未信任时跳过自动 dump，排队后进入命令前再检查一次，授予信任后申请刷新。 | 从干净沙箱走一次 Safe Mode → Trust 的完整流程，包括插件其他启动任务。 |
| L03 / L04 | 参数提示与参数补全共享普通调用的解析，复用同一套 scope 可用性。实例属性从第一个完整静态实参识别。共享签名、参数规则、项目声明查询移到分析层，并加依赖约束。 | 运行时反射参数的接入与来源优先级见 K01。 |
| L05 | 跨文件全局名收集区分已经执行的外层和函数体内部。默认根规则保留。 | 条件及重复 include 的证据模型待实现；继续保留现有路径导航和循环防护。 |
| L06 / L07 | 本轮把有多个消费者的参数及项目声明规则归入分析层。 | 用冷、热及编辑后的量测决定缓存粒度，并更新历史问题复现状态。 |

本轮运行 `./gradlew --offline :test :tools:xmake-docs-snapshot:test --rerun buildPlugin` 成功。主模块 1,701 个测试通过（2026-12-12 重跑），文档快照工具 7 个测试通过，生成 `build/distributions/xmake-idea.zip`。新增回归覆盖信任前不排队、同引擎工具链切换、等价未就绪快照、同名 Lua 函数、实例属性首参、描述根作用域和函数体全局名，以及共享规则的依赖方向。错误与高亮新增两套方案、统一错误装饰、半截输入与本地遮蔽回归，以及 DSL 调用的色相范围（100° 到 115°，不偏橙）与它和主题各色的距离下界。IDE 手工冒烟和 Plugin Verifier 仍属于发布验收。

### 错误与高亮（2026-12-11）

| 已实现 | 验收 |
| --- | --- |
| 语义诊断合并到注解器一个通道，本地检查与分流策略删除。视觉按诊断种类决定：未解析家族是红色文字，弃用是删除线，其余错误是波浪 | `XMakeDiagnosticAnnotatorTest` 断言两类错误都是 `HighlightInfoType.WRONG_REF`、弃用别名是 `DEPRECATED`。`XMakeUnresolvedSymbolDiagnosticTest` 与 `...AnalysisTest` 全绿 |
| 词法坏 token 统一为 `XMAKE_LUA_BAD_TOKEN`，fallback 是未解析引用样式，两套附加方案都不覆盖它 | `LuaSyntaxHighlighterTest`、`XMakeColorSchemeTest`、`XMakeColorSchemeAttributesTest` |
| 亮色新增独立配色；暗色修正 `baseAttributes` 的真实外部名；演示覆盖全部语义标签 | `XMakeColorSchemeTest`、`XMakeColorSettingsPageTest` |
| 半截输入：含语法错误语句里的未解析沉默，真实作用域错误保留 | `XMakeIncompleteInputTest` |
| 可见的本地声明回答函数调用，不再误报未解析 | `XMakeDiagnosticAnnotatorTest.testAVisibleLocalDeclarationAnswersACall`、`PolicyDiagnosticContractTest` |

详细原因、平台默认值与颜色表见 [error-and-highlighting.md](error-and-highlighting.md)。

### 视觉引导（2026-12-12）

| 已实现 | 验收 |
| --- | --- |
| 面包屑：`xmake.lua › target core › on_load`。作用域与函数固定在编辑器顶部，文件不固定 | `XMakeBreadcrumbsProviderTest`，15 个用例，走平台自己的面包屑收集器 |
| 作用域结束标签：`target_end() core`，小号灰字，可在 Settings › Editor › Inlay Hints 里单独开关 | `XMakeClosingLabelHintsProviderTest`，9 个用例，走编辑器自己的内联提示通道。`ScopeClosingLabelsTest`，3 个 |
| 块关键字匹配：`function`、`if`、`do`、`repeat` 与 `end`、`until` | `LuaBlockKeywordBraceMatchingTest`，8 个用例，用平台自己的匹配。`LuaBraceMatcherTest` 列出 7 对 |
| 作用域两端互相指认：光标在 `target` 或 `target_end` 上时两端高亮，配对来自域模型，词法层保持纯 Lua | `ScopePairsTest`，9 个用例。`XMakeScopePairHighlighterTest`，2 个用例，走真实的标记模型 |

| 主题三色两字重：作用域粗体、与主题各色相隔 0.12 以上，DSL 淡黄斜体 `dedc96`（色相 100° 到 115°，不偏橙），xmake 提供的名字正文色斜体，表键唯一的浊色。不要再提紫色、黄橙、琥珀、饱和黄、玫瑰、大红：前六种用户否过，大红还占着错误的红字 | `XMakeColorSchemeTest`（取值、字重、作用域色的距离下界、DSL 的色相范围与距离下界）、`XMakeColorSchemeAttributesTest` |
| 文档转写的调用形状进实验开关：Settings › XMake › Experimental，默认打开，关掉后参数名提示、Ctrl+P、签名后缀、文档取值与选项键消失 | `XMakeDocumentedCallsSwitchTest`（5 个）、`XMakeExperimentalConfigurableTest`（2 个） |

沙箱 CLion 2026.3 实测，Islands Dark 与 Light 两套主题下逐项截图核对：面包屑随光标在根层、`target`、`on_load` 之间变化，结束标签出现在 `option_end()` 与 `target_end()` 后面，光标落在 `end` 上时对应的 `do`、`if`、`function` 高亮。原因与取舍见 [error-and-highlighting.md](error-and-highlighting.md) 的修订记录第 7 条。

### 知识来源稳定性（2026-12-12）

审计原文与证据见 [knowledge-sources.md](knowledge-sources.md)。数字来自本机 Xmake 3.1.2+HEAD.5d21e9daf 的真实 dump 与入库文档快照的对照。

- [x] **K01 · P1 · 运行时级 · 把已导出的反射签名交给参数消费者。** dump 的 `params` 有 574 条（脚本实例方法 393、内建模块 181），其中 357 条带 `self` 以外的参数名，例如 `target:fileconfig(self, sourcefile, opt)`、`io.open(filepath, mode, opt)`。目前解码后只进日志，文档快照对这些函数的覆盖是 0。给同一个 `ApiModel` 定签名合并规则：运行时取值与检查器决定取值，运行时反射给出参数个数与名字（方法去掉 `self`），文档给出类型与说明，API 类型给通用形状。包装器函数的形参名没有语义时不采用，例如 `path.join` 反射出来的第一个名字是 `p`。C 标准库函数反射取不到名字，单列一张 Lua 标准库签名表放在 `lang.lua`。验收：实例方法与内建模块的调用出现参数名提示与 Ctrl+P，零参数方法不出现提示，来源优先级有夹具。 [解码处](../../src/main/kotlin/io/xmake/project/language/XMakeApiDump.kt#L178) · [签名合并](../../src/main/kotlin/io/xmake/lang/xmake/analysis/arguments/XMakeApiSignatures.kt#L39) 2026-12-12 已落地（`cc3ea9a5`）：反射签名进参数提示、Ctrl+P、补全签名与快速文档，合并规则只有一处，实例方法与内建模块调用经既有成员解析找到 API，占位名整条不用，独立开关 `reflectedParameters` 默认开。真实录音夹具 574 条、可用 549 条，编辑器用例齐备。未做：Lua 标准库签名表，归入 K07。
- [x] **K02 · P1 · 静态确认 · 文档快照记录出处，生成器能因漂移失败。** 快照文件只有 `xmake_version`，没有文档提交号，条目分不清来自当前文档、上一版快照还是手工保留。生成器把旧取值并入新取值、把页面不再覆盖的条目原样留下，只打印不阻断。今天已有两条死条目：`add_projectdirs` 在 3.1.2 源码里不存在，`is_subarch` 的运行时名字是 `os.is_subarch`。做四件事：顶层写 `docs_commit`，每条写 `origin`（docs / kept / manual），加 `--strict`（死条目与新增保留值即失败），删掉或登记这两条。 [生成器](../../tools/xmake-docs-snapshot/src/main/kotlin/io/xmake/tools/snapshot/Main.kt#L559) 2026-12-12 已落地（`b20d873d`）：`docs_commit`、每条 `origin`、`--strict` 与登记文件。按 xmake-docs `1be02635` 重生成 242 条并通过严格模式，再生成字节相同。`add_projectdirs` 与 `gb2312` 已删，`is_subarch` 登记为文档领先于运行时。
- [x] **K03 · P1 · 静态确认 · 统一文档事实的版本门控。** 取值与选项键要求安装版本不老于基线，参数名、参数说明、摘要不做判断。版本读不出时前者关闭、后者照常显示，同一份数据两种态度。把判断收成一个函数，按事实种类回答能不能用，版本读不出按同一种口径处理，并在快速文档的来源行写出快照基线。 [门控](../../src/main/kotlin/io/xmake/lang/xmake/analysis/arguments/XMakeDocsSignatures.kt#L65) 2026-12-12 已落地（`cc3ea9a5`）：一个函数按事实种类回答，版本读不出按更旧处理，快速文档来源行写出快照对应的 Xmake。
- [x] **K04 · P2 · 运行时级 · dump 报告来源的完整性。** `sources.<name>.ok` 只表示这一步跑通了。官方清单只断言七个键都是表，`task` 不在它的合并范围里，架构与运行库逐项 `pcall`，失败只是少给值。用解释器注册表与官方清单互校：差集里出现没有登记过的名字时写进 `errors`，并显示在刷新结果里。3.1.2 上两者一致，差集只有 `task` 的三项。 [dump](../../src/main/resources/scripts/xmake-api-dump-v2.lua#L235) · [刷新结果](../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogService.kt#L251) 2026-12-12 已落地（`4f219f95`）：dump 互校两张清单，未登记的名字进 `errors`，设置页写明回答不完整。真实 3.1.2 上无错误，清单只漏 `task` 三项。
- [ ] **K05 · P2 · 源码级 · 弃用知识按源码补全。** 现在只有根别名一族。xmake 源码里至少还有三类：若干 `remove_x` 写法让位给 `del_x`（`interpreter.lua` 1593、`scopeinfo.lua` 477），`rule.before_load` 让位给 `rule.on_load`（`target.lua` 95），`target:get_from(name, "dep:*"` 这类写法让位给 `get_from_deps`、`get_from_opts`、`get_from_pkgs`（`target.lua` 631 起）。逐条以运行时清单门控后加入。 [现有判定](../../src/main/kotlin/io/xmake/lang/xmake/analysis/validation/identifier/XMakeApiCallValidation.kt#L77)
- [ ] **K06 · P2 · 运行时级 · 同名多类型的确定性投影。** `option.add_includedirs` 与 `toolchain.add_linkdirs` 的类型随加载顺序变化，同一天三次 dump 得到 values、paths、values。现在靠一张按名字写死的表把类型抹掉。改成规则：dump 把 `language.apis()` 这类声明方给出的类型一并收进来，同名有多个类型时全部输出。投影时取更具体的那个，paths 优先于 values，任何加载顺序都得到同一个答案，然后删除名字表。 [名字表](../../src/main/kotlin/io/xmake/lang/xmake/catalog/api/XMakeApiCatalog.kt#L130)
- [ ] **K07 · P3 · 静态确认 · 手写事实集中登记。** 表键解析顺序、API 前缀、六种配置域、整文件作用域、参数位语义、hook 接收者、弃用别名、task 三项分散在六个文件。收成一个登记处，每条带证据（Xmake 版本、文件、行号）与门控方式，发布审查逐条对。整文件作用域 `platform`、`language`、`theme` 是其中唯一无法从二进制得到的。 [现有兜底](../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/ProjectApiModelComposition.kt#L15)
- [ ] **K08 · P2 · 工程级 · 把文档漂移变成定时可见的失败。** 用最新的 xmake-docs 与最新的 Xmake 生成快照（`--strict`），与入库快照做 diff。差集非空时任务失败或开 issue，由人决定何时更新基线。

需要 xmake 上游增强才能解决的部分见 [knowledge-sources.md 第七节](knowledge-sources.md#七需要向-xmake-上游提的需求)：带版本号的自省接口、`api_define` 发布参数元数据、可枚举的弃用登记、整文件作用域可枚举、确定性的类型注册、结构化检查器。这些只是需求草稿，向上游提 PR 或发评论之前交项目负责人终审。

## 保留的结构

| 层 | 应回答的问题 |
| --- | --- |
| `lang.lua` 与 `xmake.language` | 文本如何解析成 PSI，项目选择了哪种 Lua 方言。保留 `xmake.lua` 的文件名绑定以及复用 Lua 的输入处理。 |
| `catalog` 与运行时服务 | 选中的 Xmake 提供哪些 API、策略、安装路径和项目事实，这份回答何时可用、何时过期。 |
| `analysis` | 光标处在哪个域，名字或接收者指向什么，哪些导入可见，已解析 API 的参数有什么约束。 |
| `ide` | 根据已解析结果显示引用、文档、提示和诊断，并为残缺输入推导补全候选。 |

自动扫描覆盖主插件和 CLion 的 542 个 Kotlin 源文件。按现有层级，Lua 到 Xmake 的反向导入为零，向上导入为零，71 个 Xmake 语言包未发现显式导入环。当前问题集中在运行时状态约定、功能间语义一致性和跨文件失效。沿用现有的 [LanguageArchitectureTest](../../src/test/kotlin/io/xmake/lang/LanguageArchitectureTest.kt)，按下面的行为问题补约束。

## 执行顺序

- [x] **L01 · P1 · 静态确认 · 消除切换工具链时 Catalog 索引忙等。** `apiCatalog()` 在安装不匹配时每次构造一个 `Unavailable`。`ProjectApiIndex.currentState()` 用引用比较 `!==` 检验二次读取，比较一直失败就会循环。统一生产方与消费方对快照版本和可用状态的约定，同时检查合成声明索引的提交条件及 `PsiDomainModelCache` 的独立版本戳。验收用真实运行时服务加可控回答源覆盖 A 已就绪、切 B 等待、B 失败、B 成功、切回 A，另覆盖同内容刷新与不同工具链同版本号。每次索引读取有时限，且不会串用旧工具链的 API、策略或方言。 [服务](../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogService.kt#L113) · [索引](../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/ProjectApiIndex.kt#L32) · [既有服务测试](../../src/test/kotlin/io/xmake/project/language/XMakeRuntimeCatalogServiceTest.kt#L294) 2026-12-12 已随 `feaf2c47` 落地：`currentState()` 只读一次快照，加锁后复读一次，不再循环；回归覆盖同引擎工具链切换与等价未就绪快照。
- [ ] **L02 · P1 验证项 · 首开与不可信项目。** 验证全新 IDE 配置中打开项目、首次读取和切换 profile 的行为。Catalog 首读会发起后台探测，而且 dump 会尝试加载项目描述。插件自己的信任门已落地：`refreshCatalogs` 排队前和 dump 执行前各查一次 `TrustedProjects.isProjectTrusted`，授予信任后由 `TrustedProjectsListener` 触发刷新。没有验证的是全新配置首开和不可信工程下确实没有进程调用。验收在隔离沙箱里记录进程调用，未信任项目保持纯编辑能力，授予信任后才允许启动会读项目脚本的探测。另覆盖主动选择工具链、无工具链、版本拒绝、描述脚本加载失败、修复后自动恢复。 [服务](../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogService.kt#L194) · [dump](../../src/main/resources/scripts/xmake-api-dump-v2.lua#L355) · [历史问题 I-10、I-11](issues.md#i-10-非工程根目录打开时-api-catalog-永不加载语言支持只剩词法层--遗留-️沙箱实测发现) 进度（2026-12-12 晚，`598718b0`）：信任门有度量了。服务记录它启动过几次 dump；用例表明未信任的工程不排队、不启动、不记尝试，授予信任后刷新开跑，停在该工程没有选中 Xmake 这一步。仍未覆盖：全新配置在隔离沙箱里的首开与进程调用记录，以及主动选择工具链、版本拒绝、描述加载失败后的恢复。
- [x] **L03 · P2 · 静态确认并与 Xmake 行为对照 · 统一调用身份与可用性。** 参数提示按字面名拼签名，应跟随已有的 Lua 遮蔽判定，补全已有遮蔽回归。实参补全的 `acceptsAt` 把描述根放宽到所有 scope API，对照 Xmake 实测的根 `set_kind` 成功、根 `set_showmenu` 失败。实例属性必须读第一个实参整体，`target:set(key, "kind")` 的第二个参数不参与识别属性。先写反例，再复用现有名字、接收者和可用性规则。补全在 `receiver:`、未闭合参数表等位置可使用明确区分的恢复上下文。 [参数路径](../../src/main/kotlin/io/xmake/lang/xmake/ide/parameterinfo/XMakeCallParameters.kt#L17) · [参数补全](../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/CompletionContextDetector.kt#L45) 进度（2026-12-12）：参数提示已走共享的 `XMakeArgumentCatalog` 与 `XMakeApiSignatures`，实例属性只读第一个实参整体。2026-12-12 晚补齐（`40b610a5`）：未闭合的选项表、未闭合的实参字符串、接收者后只有冒号这三处恢复位置各有用例，补全与闭合时一致。描述根的宽窄由 `ApiContextualAvailabilityTest` 与 `XMakeDiagnosticAnnotatorTest` 的根 `set_kind`、根 `set_showmenu` 用例守着。
- [x] **L04 · P2 · 静态确认 · 签名和参数规则归到共享层。** 参数提示与文档引用 `ide.completion`，补全的 `XMakeArgumentCatalog` 又直接把原始 Catalog 转成自己的可用性和类型视图。运行时 `params` 已解码，但当前投影没有把它交给签名消费者。给同一个 `ApiModel` 定义并测试签名合并规则。运行时注册和检查器负责存在性、作用域及可验证的取值，适用版本的文档提供参数含义，运行时反射只有形状证据时作回退。只有资料能确定时才给确定结论。先测试来源优先级，再移动代码。架构测试禁止展示功能从 `ide.completion` 取语义实现，补全项传递已解析 API 数据属于展示协议。 [实参数据](../../src/main/kotlin/io/xmake/project/language/XMakeApiDump.kt#L178) · [参数视图](../../src/main/kotlin/io/xmake/lang/xmake/analysis/arguments/XMakeArgumentCatalog.kt#L27) · [现有签名合并](../../src/main/kotlin/io/xmake/lang/xmake/analysis/arguments/XMakeApiSignatures.kt#L39) 2026-12-12 已落地：签名与参数规则在 `analysis/arguments`，展示层只取已解析的数据，架构测试钉住。运行时反射参数交给签名消费者另列 K01。
- [ ] **L05 · P2 · 静态确认并与 Xmake 行为对照 · 校正跨文件事实。** 默认只设 cwd 时 Xmake 向上选最外层 `xmake.lua`，保留现有静态根规则。显式 `-P` 的项目选择另列为条件用例。先覆盖命名函数体赋值不会在加载描述时产生全局、明确不执行的 include 不产生确定绑定，以及重复 include 的文件集合与加载顺序可区分。保留静态路径导航、循环防护和普通 `.lua` include 的读取能力。 [描述文件图](../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionFiles.kt#L60) · [实测结论](language-design-audit.md#4-与-xmake-实际行为对齐) 进度（2026-12-12）：命名函数体内的赋值不再成为描述全局。未验证：不执行的 include、重复 include 的文件集合与加载顺序。
- [ ] **L06 · P2/P3 · 量测后决定 · 审查语言热点与缓存。** `DescriptionFiles` 按当前 PSI 文件缓存整棵 `includes` 图，对全局 PSI 修改失效。`ImportLookupCache` 同时依赖全局 PSI、VFS 和 API revision。`XMakeModuleSearchStrategy` 缓存安装目录搜索根，仅依赖 API revision。先测冷/热结果和失效次数，再决定是否按工程根复用图、分开缓存文件事实与位置查询，或补模块根的 VFS 依赖。验证新建、删除、移动模块根和文件后结果更新。保证索引期间、半截 Lua、坏项目及取消读取都能及时返回。 [描述图缓存](../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/DescriptionFiles.kt#L151) · [模块根缓存](../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/XMakeModuleSearchStrategy.kt#L26) · [样例工程](sample-projects/)
- [ ] **L07 · P3 · 整理历史问题与包边界。** I-05 关于合成声明每次重建的描述已有后续缓存及重载测试。I-12 的空冒号前缀已有编辑器测试。I-03、I-10、I-13 以当前分支重新复现后再更新状态。I-06 不直接扩大文件类型覆盖，先核对运行时文件角色与静态分析的既定边界。清理 `ide.reference` 内被补全消费的描述声明查询，保留 UI 的查找项、插入、呈现。每次移动都先有行为断言，避免同一提交混入语义变化和大规模文件重命名。 [历史问题](issues.md) · [合成声明失效测试](../../src/test/kotlin/io/xmake/lang/xmake/ide/navigation/XMakeApiDeclarationServiceReloadTest.kt) · [冒号补全测试](../../src/test/kotlin/io/xmake/lang/xmake/ide/completion/XMakeCompletionEditorBehaviorTest.kt#L317) 进度（2026-12-12）：描述声明的名字规则已从 `ide.reference` 移到 `analysis/description/project/XMakeDeclaredNames`。未做：I-03、I-10、I-13 的复现和 I-06 的边界核对。

### 2026-12-12 复审新增

复审从五处看：分层与依赖方向、这一轮新加的五块实现、并发与缓存、测试覆盖、清单与代码的对账。分层成立。`LanguageArchitectureTest` 扫 542 个 Kotlin 源文件，Lua 到 Xmake 的反向导入为零，向上导入为零，没有导入环，模型层不认识平台。问题都在下面这些具体位置。

这一轮的修复都在表内的状态里，提交依次是 `c2e5d450`、`db97942d`、`378a5c7d`、`9085ab9c`、`1fb6f549`、`8ef1ff4c`、`ba925e27`。知识来源每一条的处理决定在 [knowledge-sources.md](knowledge-sources.md) 的 1.1 节。新一轮审计从 [audit-brief.md](audit-brief.md) 进入。

| 编号 | 级别 | 问题与验收 | 位置 |
| --- | --- | --- | --- |
| A01 | P1 | **已修** `db97942d`。平台只在换行后还有内容时才问格式化器要缩进，xmake 的作用域对解析器又不是块，所以文件末尾按 Enter 落在第 1 列。Lua 的 Enter 委托加了“宿主语言打开的块”这个谓词，xmake 侧认出未闭合的作用域入口后自己补一行。5 个新用例。 | [缩进策略](../../src/main/kotlin/io/xmake/lang/xmake/ide/formatting/XMakeLuaBlockIndentation.kt#L25) |
| A02 | P1 | **性能已修** `c2e5d450`：语法错误按文件读一次，一条标识符不再扫整份文件。**抑制范围没有收窄**，它是取舍：解析恢复之后报红的代价比漏报大。要收窄得先有真实键入的对照实验，列为后续。 | [查询](../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/IdentifierSemanticQuery.kt#L78) |
| A03 | P2 | **已修** `1fb6f549`。官方清单在全部断言通过后才交出，失败走原始枚举。真实 xmake 3.1.2 上验证：13 个来源全回答。 | [dump](../../src/main/resources/scripts/xmake-api-dump-v2.lua#L234) |
| A04 | P2 | **已修** `c2e5d450`。两个只剩测试在用的查询包装删除，测试直接问语义查询，跑到对象外的函数回到对象里。 | [查询](../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/IdentifierSemanticQuery.kt#L81) |
| A05 | P2 | **已修** `9085ab9c`，改 `AtomicLong`。 | [方言](../../src/main/kotlin/io/xmake/lang/xmake/language/ProjectLuaDialect.kt#L44) |
| A06 | P2 | **已修** `378a5c7d`。文档提交后立即重画，新用例覆盖输入后两端仍在。目录刷新不会触发重算，留作后续。 | [配对高亮](../../src/main/kotlin/io/xmake/lang/xmake/ide/highlighting/XMakeScopePairHighlighter.kt#L74) |
| A07 | P3 | **部分修** `8ef1ff4c`。`getState` 返回副本，变更整体替换状态。重解析的触发仍在 `language` 层：开关在哪里被改都要重解析，留在设置类里最不容易漏；挪到 ide 层监听器列为可选。 | [设置](../../src/main/kotlin/io/xmake/lang/xmake/language/XMakeExperimentalSettings.kt#L39) |
| A08 | P3 | **已修** `8ef1ff4c`。改用 `CodeStyle.getSettings`，不再压制弃用告警。 | [插入](../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/insert/XMakeCompletionInsertHandlers.kt#L299) |
| A09 | P3 | **已做** `ba925e27`。`.editorconfig` 钉住 import 排序，209 个文件归位，只动 import。CI 检查留作后续。 | 全仓库 |
| A10 | P2 | 待定。`dedc96` 是“还行、能接受”，不是用户喜欢的；已否的色相和硬约束见 [error-and-highlighting.md](error-and-highlighting.md)。 | error-and-highlighting.md |
| A11 | P2 | 未定位。沙箱每次编译数据库更新后仍弹 `Cannot get compiler information`。编译器种类的稳定 id 已补，是否顺带消除没有验证。 | [编译器种类](../../clion/src/main/kotlin/io/xmake/clion/compdb/XMakeManagedCompilerKind.kt#L79) |

没有做的还有两类不在这张表里。知识来源侧是 K01 到 K06，以及向 xmake 上游提的 U1 到 U7（草稿在 [knowledge-sources.md](knowledge-sources.md)，提交前必须经用户审核）。验收侧是 Plugin Verifier（离线缺 CLion 依赖）、IDEA 与远端工具链的实机冒烟、候选 ZIP 的全新安装。

### 2026-12-12 用例审查

审查分两步：对全部 247 个测试文件扫了 sleep、顺序依赖和测试 DSL 的调用点；再重点读了约 30 个类，从注解器、配色、设置、输入，到语义查询、架构测试，逐条对照被测代码。判断只看被测代码和它声称对应的 Xmake、Lua 语义，不看历史文档的结论。

**结论。** 这套用例能支撑一次独立审计。错误通道、半截输入、弃用、作用域模型、目录刷新都有行为断言。需要读的人知道下面三件事。

| 发现 | 处置 |
| --- | --- |
| **设计选择写成了断言**：主题色值、OKLab 距离下界、`WRONG_REF` 红字契约、语法高亮的键名。它们钉的是当时的决定，不是语言的客观事实。 | 保留。`audit-brief.md` 把“客观事实”和“设计选择”分成两张表，质疑后者属于决策，不属于修缺陷。 |
| **半截输入的豁免偏宽**：`XMakeIncompleteInputTest.testCallsAfterAnUnclosedCallbackStaySilent` 钉住“解析恢复错误之后的名字判定全部沉默”，后面一条真实的作用域错误也被压住。 | 保留并写明取舍，见 A02。每标识符整文件扫描的性能问题已修。 |
| **测试 DSL 里有没有人调用的辅助函数**：最近的标识符、补全过滤、消息查找等七个。 | 已删，`d100377a`。 |
| `ProjectLuaDialectTest.awaitUntil` 用 20 毫秒的间隔泵事件，10 秒上限。 | 保留。有界轮询，不是固定等待。 |
| 作用域配对高亮只测了移动光标、输入后恢复、释放。 | 当时缺的两条已补（`2cbd37b6`）：目录给出另一个答案后重画，以及同一文件的两个编辑器各显示自己光标的配对。补的时候发现并修了一个缺陷：目录换了答案而光标和文档都没动时，配对停在旧答案上。 |
| `receiver:` 与未闭合参数表的恢复上下文没有反例。 | 已补（`40b610a5`），行为本来是对的，缺的是回归。 |
| 四个测试类在字段初始化里取应用服务（`XMakeExperimentalSettings.getInstance()`），JUnit 在 `setUp()` 之前构造用例，能不能过取决于前面有没有别的用例把 IDE 留着。单独跑这个类就失败。 | 已修（`cc3ea9a5`）：改为在 `setUp()` 里取。全量运行时被运行顺序掩盖，这次把两个类单独跑才暴露。 |
| 三个测试在系统临时目录里建目录，不向任何人登记，每跑一次留一个。自 11 月起攒了 720 个。 | 已修：测试向基类要目录，结束时删除，与测试自己的安装目录同一做法。旧的 720 个目录是空的或只有几 KB，已在用户同意后删除。 |
| 2026-12-12 夜里第二次审查测试，按模式扫全部 251 个测试文件，找的是会整类出现的问题。 | 没有再发现同一类问题：字段初始化或伴生对象里取服务 0，伴生对象可变状态 0，被注解关掉的测试 0，固定等待 0（8 处 `Thread.sleep` 都在有界轮询里），临时文件 20 处都有清理，没有断言的测试 0，空 `catch` 4 处都是“断言会抛”的写法。修了一处：`XMakeCommandFactoryTest.tearDown` 的 `super.tearDown()` 不在 `finally` 里，测试自己的清理一失败就跳过平台的清理。另把源码里声明的测试和 Gradle 实际执行的对了一遍：两边都是 241 个类，1723 个具名测试全部执行，另加 9 个带 `@Test` 的方法，共 1732 个。前面留下的 720 个空目录已在用户同意后删除，修复后再跑全量，新漏 0 个。 |

## 发布候选的验收

### CLion 2026.3 实机键入冒烟（2026-12-11）

使用 `runIde` 中的开发插件，在临时工程的真实编辑器内逐段输入，使用本机 Xmake 3.1.2。助手用按键和界面操作触发补全、参数提示、诊断及跳转；测试没有替换仓库中的 `xmake.lua`。

| 操作 | 实测结果 |
| --- | --- |
| 在 `target` 内输入 `set_lang`，通过 IDE 的 Basic Completion 操作补全 | 插入 `set_languages()`，光标停在括号内，并出现 `languages: string\|array` 参数提示。直接 `Ctrl+Space` 在这次测试中没有观察到界面变化，通过 IDE 菜单触发成功，快捷键的原因未判定。 |
| 手敲双引号和 `c`，从候选选择 `c++17` | 引号自动配对，出现版本候选，按 Enter 后得到 `set_languages("c++17")`。`set_kind` 的 Ctrl+P 也显示 `kind: string`。 |
| 把 `set_showmenu(true)` 从描述根移入 `option(...)` | 在根域标红，错误明确指出应该位于 `option` 配置域；移入后红线消失，出现 `showmenu` 参数标签。 |
| 在 `option_end()` 前输入未闭合的 `set_description("smoke)`，再补引号 | 错误局限在短字符串所在行，下一行 `option_end()` 仍有结构高亮。补引号后回到绿色检查状态。完整的多行长括号字符串和带表达式键的表也被接受。 |
| 在 `on_load` 内输入 `t:set("kind", "binary")` 和本地 `import` | 实例调用的第二个参数显示 `kind`。外部创建的 Lua 文件还没进入 IDE 项目视图时，Ctrl+B 无法跳转；重新扫描后同一操作打开了模块文件。 |
| 从头输入文件最后一个 `target("typing_at_eof")`，再按 Enter | **操作体验问题：光标落在下一行第 1 列。** 先前在已有 `target_end()` 的 target 内插入新行，则按四个空格缩进。未先写 `option_end()` 时也观察到类似表现。下一步用真实 Enter handler 夹具对照 EOF 前后、新旧 closing call、根域和命名空间，检查 [Xmake 缩进策略](../../src/main/kotlin/io/xmake/lang/xmake/ide/formatting/XMakeLuaBlockIndentation.kt#L25)。 |

最终保存的文件由 `xmake show -l targets` 读取成功，退出码为 0，列出 `language_smoke` 和 `typing_at_eof`。CLion 在 compilation database 更新后还弹过 `Cannot get compiler information`，这一轮未定位原因。此冒烟只覆盖已信任的本地 CLion 工程，未覆盖工具链切换、IDEA、远端工具链或候选 ZIP 的全新安装。

- 在干净沙箱运行 `./gradlew :test :tools:xmake-docs-snapshot:test buildPlugin :verifyPlugin`，保存对候选 ZIP 的验证结果。Windows 用 `gradlew.bat`。分开记录单测、Plugin Verifier 和手工冒烟，三者分别作证。
- 用候选 ZIP 在声明支持的 IntelliJ IDEA 和 CLion 版本安装。Language 走打开项目、选工具链、编辑 `xmake.lua`、补全/参数/文档/导航、保存 include、切 profile、等待刷新、重启 IDE。至少覆盖最小项目、嵌套项目、脚本密集项目和畸形输入。把现有支持范围内的旧版 Xmake、不同 Lua 引擎、无工具链和不可信项目单列记录。 [现有行为矩阵](ide-behavior-matrix.md) · [语法矩阵](syntax-matrix.md)
- 2026-12-12 晚用 `--offline --no-build-cache :clean :test --rerun :tools:xmake-docs-snapshot:test --rerun buildPlugin` 从干净状态全量重跑并生成 ZIP：主模块 241 个测试类 1732 个用例通过，文档快照工具 17 个通过。七个代码提交各自在独立检出里编译并跑了对应的用例。此前记录：主模块 237 个测试类 1701 个用例通过，文档快照工具 7 个通过。CLion 子模块没有测试源码。离线 `:verifyPlugin` 缺少 CLion `2026.3.0.3` 依赖，未完成兼容性验证。 同日晚上在线再试一次：它下载了 CLion 2026.3.1 与 IDEA 263.9005.22 两个发行包（约 4.1 GB，留在 Gradle 缓存里），17 分钟内没有产出验证报告，也没有新的网络活动，已中止。兼容性验证仍未完成，下次先确认网络能连上 JetBrains 的发行包与验证器仓库，再单独跑这一项。DSL 的 `dedc96`、`dad35d`、`d8cb46` 三档、正体变体和玫瑰 `efbcb5` 都在沙箱 CLion 的 Islands Dark 下看过实际渲染，定稿回到 `dedc96` 斜体；此轮没有针对其余新发现逐条运行 IDE 或 SSH 复现。

## 其他模块待办

这些项目保留给 Language 之后的整插件发布审查。若发布包仍启用对应功能，应按影响评估其中的高风险项。

| 待办 | 证据与验收 |
| --- | --- |
| **R01 · P0 数据风险 · SSH 上传和镜像删除分开** | 更新生成文件的操作有前置上传，SSH 上传会先递归删除远端独有内容，远端目录校验只判断是否以 `/` 开头。普通上传和生成元数据应保留远端独有文件。显式镜像模式应有目标归属校验和删除计划，无法确认路径或符号链接时停止。只用隔离 SSH 目录或假 SFTP 验证远端独有文件、上传失败、取消与符号链接。 [命令入口](../../src/main/kotlin/io/xmake/actions/XMakeCommandAction.kt#L74) · [SSH 实现](../../src/main/kotlin/io/xmake/utils/extension/SshToolkitHostExtensionImpl.kt#L88) · [路径校验](../../src/main/kotlin/io/xmake/project/directory/XMakeProjectDirectoryValidation.kt#L11) |
| **R02 · P1 · 构建命令真正按操作串行** | `limitedParallelism(1)` 只能约束线程并行，命令等待进程期间另一操作可进入。用可控假进程验证 build/reload/clean 不会交叉；改动时先消除外层 `submit` 等待会再次 `submit` 的 `ProjectTaskRunner` 路径，再引入跨挂起点的互斥，防止死锁。用 barrier 覆盖配置执行中被失效的情况，旧配置的成功不得计入新 generation。 [执行器](../../src/main/kotlin/io/xmake/run/command/XMakeExecutor.kt#L94) · [构建入口](../../src/main/kotlin/io/xmake/build/XMakeProjectTaskRunner.kt#L69) · [Kotlin 调度器契约](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines/-main-coroutine-dispatcher/limited-parallelism.html) |
| **R03 · P1 · CLion 模型成功提交后再接管** | `linkAndReload` 在 reload 前标记已链接，reload 的失败路径通知后正常返回，调用方仍执行 compilation database detach。验收新模型失败时保留用户原有 CompDB，成功后只交接归插件管理的模型，切 profile 和重开 IDE 仍得到相同归属。 [链接与失败路径](../../clion/src/main/kotlin/io/xmake/clion/native/XMakeWorkspace.kt#L387) |
| **R04 · P2 · 远程模型传输绑定同一个 profile** | 模型生成捕获 profile，但 SSH 拉回时重新读活动 profile 决定本地保存位置；`readText()` 在 `waitFor(10s)` 之前，读流自身可能阻塞。验收生成中切换 profile、掉线、远端进程不退出、坏 JSON 都不会跨 profile 或覆盖最后一份有效模型。 [模型生成与拉取](../../src/main/kotlin/io/xmake/run/command/XMakeProjectModel.kt#L150) |
| **R05 · P2 · 项目目录、迁移与 CompDB 输出契约** | 项目目录缓存只识别直接 `xmake.lua` 事件，漏掉包含它的目录移动；CompDB 选项的目录/文件契约和本地、SSH 的路径校验需一致。覆盖包装目录、旧 profile/SSH ID、重新打开、绝对/相对目录、名称含空格、合法空 JSON 数组。 [目录缓存](../../src/main/kotlin/io/xmake/project/directory/XMakeProjectDirectoryResolutionService.kt#L26) · [输出路径](../../src/main/kotlin/io/xmake/run/command/XMakeCommandFactory.kt#L359) · [远端文件下载](../../src/main/kotlin/io/xmake/utils/execute/Sync.kt#L147) |
| **R06 · 发布验证 · 声明与构建范围一致** | README 声明从 2026.2 起，Gradle 标的是 `since-build=263`，对应 2026.3。先确定支持范围，再统一 README、描述和验证矩阵。CI 当前在 Ubuntu 打包，需用候选包补测 IDEA 与 CLion。Clion 加测链接/重载/接管、Native 和 DAP 启动、取消和结束清理。若发布说明继续承诺 WSL/SSH，至少跑各一个真实冒烟。 [README](../../README.md#introduction) · [Gradle 配置](../../gradle.properties) · [CI](../../.github/workflows/build.yaml) · [JetBrains 构建号](https://plugins.jetbrains.com/docs/intellij/build-number-ranges.html) |
