# IDE 行为矩阵（Preview V3 语言支持验证）

> **历史记录（旧线）。** 本文写于 Preview V3 及更早的线，提交号与判断属于旧线；新一轮审核从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。

> 判定图例：✅ 通过｜🛠 曾失败、已在本分支修复并有回归测试｜⚠️ 有瑕疵（见 issues.md）｜⬜ 未覆盖
> 证据标签同 syntax-matrix.md。沙箱（CLion 2026.2 runIde）阶段用于复核标注 🖥 的行。

## 一、补全（含打字中间态）

| 场景（语法面 × 行为）| 样例 | 期望 | 实际 | 判定 | 证据 |
|---|---|---|---|---|---|
| 描述域顶层补全 | `XMakeCompletionEditorBehaviorTest::testRootCompletionAfterDomainBlock` | 弹 target/option/os/math 等，不弹脚本专属 | 正确隔离 | ✅ | T:同上 |
| 域指令打到 `set_`（半截）| `testHalfTypedDomainDirectiveSetPrefixPopsDomainApi` | 弹 set_kind 等域 API，不弹 on_*/target_end | 单元级正确；🖥 沙箱实测（runIde 打开工程后）`set_` 无 API 候选——根因是 toolkit 检测无自动触发点（I-11）→ catalog 空，非补全管线缺陷（XMakeTestCase 注入 FakeXMakeCatalogSource 故单元测试绿）。根因 I-11 此后已修复（第七节第 7 条，提交 `0f2b63ef`），本行没有在沙箱里重测 | ⚠️（当时） | T:同上 + I-11 🖥 |
| 半截 API 名 `add_fi` | `testHalfTypedDomainDirectivePartialNamePopsDomainApi` | 弹 add_files | 正确 | ✅ | T:同上（新增）|
| `target:` 打到冒号后（hook 参数）| `testInstanceReceiverAfterColonMidTypingPopsInstanceMethods` | 弹实例方法 | 正确 | ✅ | T:同上（新增）|
| 局部别名接收者 `inst:tar` | `testLocalInstanceAliasAfterColonMidTypingPopsInstanceMethods` | 弹实例方法 | 正确 | ✅ | T:同上（新增）|
| import 别名模块成员 `json.s` | `testHalfTypedScriptModuleReceiverMidTypingPopsModuleMembers` | 弹模块成员 | 正确 | ✅ | T:同上（新增）|
| import 路径中间态（`import("co`→core；`"core.ba`→base）| `testImportPathSuggestsTopLevelModuleBeforeFirstSegmentComplete` / `testImportLikePathsSuggestNestedSegmentAfterQualifiedPrefix` | 分段路径补全 | 正确 | ✅ | T:同上 |
| import 本地模块 + rootdir 选项 | `testImportPathSuggestsLocalCurrentDirectoryModules` / `testImportPathRespectsRootDirConfiguration` | 本地模块文件名候选 | 正确 | ✅ | T:同上 |
| 不支持的接收者形态保持静默（`unknown.`、`get_path().`、`math:`、`json["encode"].`）| `testUnsupportedMemberAccessStaysIsolated` | 空，不误弹 | 空 | ✅ | T:同上 |
| 字符串/注释/option 参数位置不弹语句补全 | `testStringCommentAndOptionPositionsStayIsolated` | 静默 | 静默 | ✅ | T:同上 |
| 导入作用域隔离（兄弟 hook 间不漏）| `testImportedModuleMemberCompletionDoesNotLeakAcrossSiblingHooks` | 空 | 空 | ✅ | T:同上 |
| local 遮蔽 import 别名 | `testLocalShadowPreventsImportedModuleMemberCompletion` | 空 | 空 | ✅ | T:同上 |
| import 之前的引用不弹 | `testImportedModuleCompletionDoesNotAppearBeforeImportStatement` | 空 | 空 | ✅ | T:同上 |
| 不完整域块/命名空间函数形态补全 | `testIncompleteIsolatedTargetFunctionSyntaxUsesDomainCompletion` / `testIncompleteNamespaceFunctionSyntaxUsesNamespaceCompletion` | 域指令候选 | 正确 | ✅ | T:同上 |
| 表值位置成员补全 `path.` | `testTableValueAllowsMemberCompletion` | 弹 path 成员 | 正确 | ✅ | T:同上 |
| dumb 模式冒烟 | `XMakeCompletionDumbModeSmokeTest` | 索引未就绪时无异常 | 正常 | ✅ | T:同上 |
| 补全接收者双管线分歧（结构）| `CompletionReceiverResolver` 源码 | （无行为断言）| 行为层未复现早退/不弹；代码层分歧已于 2026-12-13 消除（类型回答统一走共享推断，见 issues.md） | 已消除 | I-03 |
| `includes("s` 字符串路径补全 | `testIncludePathTypedPrefixInsertsTheSibling`、`testIncludePathCompletionOffersSiblings` | 弹同目录的文件与目录名；不弹语句补全 | 修复前静默（引用的 `getVariants()` 返回空数组）；2026-11-21（`0f2b63ef`）起给出同目录的文件与目录名。`testIncludesStringPathMidTypingStaysQuiet` 钉的是字符串里不弹语句补全，不是路径补全为空（2026-12-06 核对时改正本行） | 🛠 | T:XMakeCompletionEditorBehaviorTest |

## 二、解析诊断（红波浪线/PSI 错误）

| 场景 | 样例 | 期望 | 实际 | 判定 | 证据 |
|---|---|---|---|---|---|
| 半截输入的局部错误边界 | P:p5-malformed/p5-broken/xmake.lua | 错误不吞后续语句 | 局部化正确 | ✅ | T:XMakeParserBaselineTest 系列 |
| 未终止字符串后续行 | 同上:3 | 后续行可析（BAD 高亮于该行） | 修复前吞全文件；修复后行界定 | 🛠 | F:XMakeParserBaselineTest |
| 域配对错误（Unmatched end）| PsiDomainContextQueryTest 内嵌 | "Unmatched" 且域不丢 | 正确 | ✅ | T:PsiDomainContextQueryTest |
| 未知 API（`set_kindx`）| P:p5-malformed/p5-wrong-api/xmake.lua:4 | 解析层零错误（语义层提示）| 解析零错误；`set_kindx`/`add_filez` 保持普通调用 | ✅ | T:XMakeParserBaselineTest::testParserKeepsUnknownAndMisspelledApiCallsAsPlainCalls |
| 孤立 `target_end()` | P:p5-malformed/p5-unmatched-end/xmake.lua:2 | 解析零错误；域诊断报 Unmatched | 解析零错误 | ✅ | T:XMakeParserBaselineTest::testParserKeepsStructuralPairErrorsLocalizedToTheirStatements |
| 二进制垃圾文件 | P:p5-malformed/p5-garbage/xmake.lua（含 NUL/0xFF 字节）| 不崩溃 | 🖥 已实测：文件打开成功、IDE 存活（2.5GB 无插件异常，日志仅无关 oshi SEVERE） | ✅ | 🖥 06:06:01 fileOpened + 进程存活 |
| 循环 includes | P:p5-malformed/p5-cycle/ | 不死循环/不崩溃 | 遍历按文件去重防环；用例钉的是通配够到自身文件，a↔b 互相包含没有单独的用例 | ✅ | T:DescriptionIncludesLoadsTest（够到自身）+ 🖥 |

## 三、语义高亮与 unresolved 检查

| 场景 | 期望 | 实际 | 判定 | 证据 |
|---|---|---|---|---|
| 语义高亮（声明/参数/域 API 区分）| 按 IdentifierClassification 正确着色 | 正确 | ✅ | T:XMakeSemanticHighlightingTest + XMakeSemanticHighlightingAnalysisTest |
| 词法高亮 | 串/数/注释/关键字区分 | 正确；新增 UNTERMINATED token → BAD 色；没闭合的长字符串、长注释同为 BAD（2026-12-06） | ✅ | T:LuaSyntaxHighlighterTest + 🛠（本修复）|
| goto/label 校验误报 | `:: label ::` 带空格不误报 | 修复前误报 "Label not visible"/Unresolved；修复后无 | 🛠 | F:LuaIdentifierRolesWhitespaceLeavesTest |
| 域 API 误用分级 | hook 内调 set_kind → DOMAIN 警告而非 ERROR | 分级正确 | ✅ | T:XMakeApiCallValidationTest |
| 未声明变量候选排除 | label/字段访问/表键/参数/赋值目标不进 unresolved | 排除正确（含空白形态）| ✅ | T:IdentifierClassificationAnalyzer 系列 + F:LuaIdentifierRolesWhitespaceLeavesTest |

## 四、导航 / 结构视图

| 场景 | 期望 | 实际 | 判定 | 证据 |
|---|---|---|---|---|
| go to declaration（本地标识符）| 跳到声明 | 正确 | ✅ | T:LuaSymbolDeclarationProviderTest + IdentifierDeclarationQuery 系列 |
| go to declaration（synthetic API）| 跳到合成声明 | 正确；代际失效正确（reload 后旧声明失效）| ✅ | T:XMakeApiDeclarationServiceReloadTest |
| 合成声明重复查询 | 等价但不同 Psi（契约）| 契约成立；代价=每次新建一份单条目的合成 PSI（微投影） | ⚠️ | I-05 |
| 结构视图（域→结构元素）| target/option/… 显示为结构节点 | 正确 | ✅ | T:XMakeDomainStructureViewElementTest + XMakeStructureViewFactoryTest |
| include 链接导航 | `includes("x")` → 目标文件 | 解析正确；长括号 range 修复后悬停/选中范围正确 | 🛠 | T:XMakeIncludeReferenceTest + F:XMakeIncludeReferenceRangeTest |
| import 路径导航（2026-12-06） | `import("x")` → xmake 为它找到的文件，模块是目录时是目录 | 解析走分析读模块的同一个查找（含 `rootdir`、`nolocal`、`add_moduledirs`）；选项表里的字符串、别的名字的调用、被遮蔽的 `import` 不带引用 | 🛠 | T:XMakeImportReferenceTest |

## 五、引用 / 重命名

| 场景 | 期望 | 实际 | 判定 | 证据 |
|---|---|---|---|---|
| 引用候选排除（六类）| 声明名/表键/label 等不建引用 | 排除正确 | ✅ | T:LuaReferenceProviderTest |
| import 绑定引用（别名/rootdir 冲突/遮蔽）| 绑定目的地解析 | 正确 | ✅ | T:XMakeImportedBindingReferenceTest + ImportBindingDestinationLookupTest |
| 重命名 | include 路径拒绝重命名（合理报错）| `handleElementRename` 抛 IncorrectOperationException（明确不支持）| ✅ | T:XMakePsiReferenceRenameTest |
| dumb 模式引用冒烟 | 无异常 | 正常 | ✅ | T:XMakeDumbModeReferenceSmokeTest |

## 六、格式化 / 折叠 / live template / 打字辅助

| 场景 | 期望 | 实际 | 判定 | 证据 |
|---|---|---|---|---|
| 格式化（缩进策略/块间距）| 域块体缩进稳定 | 正确 | ✅ | T:LuaFormattingModelTest + LuaBlockSpacingTest |
| 折叠 | 域块/注释折叠占位 | 正确 | ✅ | T:XMakeLuaFoldingBuilderTest |
| live template 上下文 | 域内/脚本内模板可用性区分 | 正确 | ✅ | T:LuaLiveTemplateContextTest |
| 括号匹配/引号处理 | `(`/引号敲入行为 | 正确 | ✅ | T:LuaBraceMatcherTest + LuaQuoteHandlerTest |
| 回车分块 | 块定界符间回车 | 正确 | ✅ | T:LuaEnterBetweenBlockDelimitersHandler（typing 包）|

## 七、未修复 / 遗留（跨行为汇总）

1. **I-03** 补全接收者双管线选择策略分歧（2026-12-13 已消除：类型回答统一走共享推断；行为层未复现缺陷）。
2. **I-04** 文件中部未闭合长括号吞到 EOF（2026-12-06 已修复：到 EOF 的 token 按 BAD 着色，见 issues.md）。
3. **I-05** synthetic API 每次查找新建一份单条目的合成 PSI（契约钉死；全量重建已改为微投影）。
4. **I-06** 域解释器不感知文件角色（角色模型已删除，实际误报面窄）。
5. **I-07** includes 字符串无路径补全（2026-11-21 已修复，`getVariants()` 给出同目录的文件与目录名；2026-12-06 核对时改正本条）。
6. **I-10** 非工程根目录打开时 API catalog 永不加载（沙箱实测）。
7. **I-11** toolkit 检测无自动触发点 → 开箱 API 补全/域校验静默失效（沙箱实测，P1；已修复，`XMakeToolkitDetectActivity` 注册为启动活动，提交 `0f2b63ef`；2026-12-06 核对时改正本条）。

## 八、沙箱动态实测记录（2026-11-16，CLion 2026.2 runIde + 电脑控制真实键入）

> 这一节是当时的观察记录，判定列保留当时的结果。其中记到的问题此后有的已修复（I-07、I-11、I-14、I-15），现状见第七节与 issues.md 的汇总表。

### 第一轮（catalog 未加载状态，toolkit 未注册）

| 用例 | 操作序列 | 观察 | 判定 |
|---|---|---|---|
| D1 补全暂态 | target 块内真实键入 `s`→`e`→`t`→`_`，及 Ctrl+Space | 单字符 `s` 即自动弹窗（644×121，文件内词）；`set`/`set_` 无 API 候选 → 根因 I-11（catalog 空）| ⚠️ I-11 |
| D5 半截字符串 | 键入 `local s = "abc`（不闭合）→ 回车 → 键入 `print("alive")` | 下一行正常着色（字符串绿色/标识符正常），未被吞入字符串；未闭合行 BAD 信号 | 🛠 实机生效（I-08）|
| D6 空白 label/字段 | 键入 `do`/`:: lab ::`/`goto lab`/`end`/`local t = {}`/`print(t . field)` | `lab`（声明+goto）与 `field` 均无红色下划线，无 Unresolved/Label 误报 | 🛠 实机生效（I-02）|
| D9 位运算 | 键入 `local r = 1 \| 2 == 2` | 无解析错误高亮（修复前该式会产生 PSI error） | 🛠 实机生效（I-01）|
| P0 垃圾文件 | 打开含 NUL/0xFF 字节的 xmake.lua | 文件正常打开，IDE 存活无插件异常 | ✅ |
| internal actions | Ctrl+Shift+A → "PSI" → 回车首项 | **PSI Viewer** 打开（1591×742 窗口），实时显示 xmake.lua 的 ANTLR→PSI 树 | ✅ 可用于后续深度检查 |
| 工程打开链路 | runIde 分别以 XMake 根目录/p1-minimal 为工程打开 | 两种方式均无 toolkit 检测日志；XMakeCompileCommandsSynchronizer 报 toolkit unavailable | ⚠️ I-10/I-11 |

### 第二轮（toolkit 已被手工注册，catalog 加载，全链路集成激活）

触发背景：06:42 手工触发后 compile_commands.json 生成、Sync 工具窗出现，
`xmake config -y -m release` 实时运行（保存触发），API catalog 加载。

| 用例 | 操作序列 | 观察 | 判定 |
|---|---|---|---|
| D-A 域 API 补全 | target 块内键入 `set_` | 自动弹窗列出 set_arch…set_extension（右侧 `target` 类型标签）；`kin` 过滤唯一 `set_kind`；回车插入 `set_kind()` 带括号、光标居中 | ✅ |
| D-C1 冒号空 prefix | `on_load(function (target) target:` 后 Ctrl+Space | **无任何候选**（空 prefix 实例方法列表不弹） | ❌ 新缺陷候选 I-12 |
| D-C2 冒号后字母 | `target:` 后键入 `na` | 自动弹窗：name/name_set/namespace/basename/filename/fullname/is_binary/is_enabled/linkname/rule_is_enabled… 全带 `target` 标签 | ✅ |
| D-B import 路径 | 键入 `import("core.` | 弹出嵌套段补全：base/cache/compress/language/package/platform/project/sandbox/theme/tool/ui（`module` 标签） | ✅ |
| D-E includes 路径 | 键入 `includes("` | **无任何补全**（对照 import 有 11 项）——I-07 实机证实（当时的代码；2026-11-21 起给出同目录的文件与目录名，见第一节） | ❌ I-07（已修复） |
| D-J 未闭合串内敲引号 | `local s = "abc` 光标在串内键入 `"` | 得到 `"abc"` 单引号闭合（非双插）；错误数 2→1 | 🛠 S20 修复实机生效 |
| D-K 孤立 end 域诊断 | 新行键入 `target_end()` | `target_end` 红波浪线 + 右侧红条（域 Unmatched 诊断实机触发） | ✅ |
| 保存触发同步 | 每次编辑自动保存 | Build/Sync 工具窗实时跑 `xmake config`：脏文件报 `error: ./xmake.lua:11: function arguments expected near ')'`（带文件行号链接）；干净文件报 `✓ Compilation database project successfully imported` | ✅ 全链路集成 |
| D-M 折叠 | 点击行 5 折叠箭头 | 箭头需悬停显示，点击驱动不可达（折叠已有单元测试 XMakeLuaFoldingBuilderTest 背书） | ➖ 不可达 |

### 第三波（wave 2 完整跑通：playground t1/xmake.lua + 磁盘播种 + event 策略派发）

**驱动关键发现**：此 Java 窗口上 CUA 默认输入派发会静默失败，必须 `strategy:"event"`；
OS 前台可能被其它应用占据（ZCode 终端），键入前需 AppActivate 并验证前台 pid。

| 用例 | 操作 | 结果 |
|---|---|---|
| W6 `bef` 钩子候选 | 行 5 `bef` 后键入 `o` | ✅ 弹出 before_build/build_file/buildcmd/clean/config/install/link… 全家族（`target` 标签） |
| W1 `set_policy("` 策略名 | 行 31 引号内 Ctrl+Space | ❌ **无候选** → I-14（策略名管线实机为空） |
| W2a `goto `（块外） | 行 32 | 空 = 正确（pg_label 块作用域不可见） |
| W2b `goto `（块内） | 行 26 Ctrl+Space | ❌ **无候选**（pg_label 同块可见）→ I-14（标签管线未实现） |
| W2c `goto add_` | 行 34 键入 ` add_` | ❌ **弹出语句 API 补全**——goto 后应补标签/无候选 → 上下文错配（并入 I-14） |
| W3 注释内隔离 | 行 35 注释尾键入 ` add_` | ✅ 无弹窗，整行保持注释灰 |
| W4 `a` 前缀（干净上下文） | 行 31 键入 `a` | ✅ 弹 add_* 全家族（global/target 作用域标签区分）；顶层位置 offering target 域 API 记为过度供给观察项 |
| W5 `path.` 成员（干净上下文） | `local q = path.` 后 Ctrl+Space | ✅ 弹 absolute/basename/cygwin/directory/extension/filename…（`path` 标签）；损坏上下文抑制弹窗（合理） |
| W7 Ctrl+B → 合成声明 | `option` 上 Ctrl+B | ✅ 跳转 `__xmake_api_declarations__.lua`:2362 `function option() end`；导航即时 |
| W7-副产 合成文件质量 | 到达即见 | ❌ **合成文件自身被标 467 个错误**（红 gutter）——`function net.ping()` 非末段名（net/async）被 unresolved 标红 → I-15（isFunctionDeclarationName 只豁免末段名） |
| W8 Ctrl+Q | （落在合成文件，未在目标 API 上测成） | ➖ 未取得结论 |
| 重命名/格式化动态 | 未执行 | ⬜ 留待后续（单元级有背书） |

### 驱动经验（复现指南）

- 补全弹窗会吞 Return：键入路径中每次弹窗后必须 Escape 再回车换行。
- Project 树的 type-ahead 搜索易被误触发并吞键盘（曾误触 Delete File 对话框——已取消）；
  焦点被树搜索吞掉时，多次 Escape 退出后再用 Ctrl+G 定行把焦点带回编辑器最可靠。
- 编辑器内干净重置：关标签页（Ctrl+F4）→ 覆写磁盘 → VFS 自动刷新重载。

> 沙箱实测的键入暂态均已通过磁盘重置还原；样例工程文件与 build.gradle.kts 临时参数已还原。
> 沙箱内测试无法使用 idea MCP（其连接宿主 IDE 实例），全部经电脑控制 + idea.log 取证。
