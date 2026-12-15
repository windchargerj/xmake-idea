# 问题清单（Preview V3 语言支持验证）

> **历史记录（旧线）。** 本文写于 Preview V3 及更早的线，提交号与判断属于旧线；新一轮审核从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。

> 每条 = 复现步骤 + 证据 + 严重度 + 处置。严重度：P0 崩溃/数据破坏｜P1 主流程功能错误｜P2 明显但可绕过｜P3 瑕疵/设计债。
> "已修复"条目均在 `preview-v3` 分支（修复时名为 `preview-v3-validation`），含先红后绿回归测试。

---

## I-01 位运算优先级与真实 Lua 5.4 相反 —— 已修复 🛠

- **复现**：解析 `local x = 1 | 2 == 2`，检查 `==` 的父表达式文本。
- **修复前行为**：`==` 的父表达式是 `2 == 2`（即 `1|(2==2)`）；`1 ~ 2 << 3` 解析为 `(1~2)<<3`。根因：`LuaParser.g4` exp 规则中 bitwise 候选排在最后（= 最低优先级），且五个运算符共用一层。
- **期望**：Lua 5.4 §3.4.8：`<< >>` > `&` > `~` > `|` > 比较，各层左结合。
- **证据**：`LuaBitwisePrecedenceTest` 修复前红（`expected:<[1 | 2 == 2]> but was:<[2 == 2]>`）。
- **严重度**：P1（解析树错误 → 依赖解析树的一切分析失真）。
- **修复**：`LuaParser.g4` exp 备选按 Lua 5.4 优先级重排（拆分 bitwise 为 `<< >>`/`&`/`~`/`|` 四层）；回归 `LuaBitwisePrecedenceTest`（6 用例）。

## I-02 空白叶子谓词误报（`:: label ::` 与 `t . field`）—— 已修复 🛠

- **复现**：
  1. `do\n:: label ::\nend` → `label` 标识符；
  2. `local t = {}\nprint(t . field)` → `field` 标识符。
- **修复前行为**：`LuaIdentifierRoles.isLabel`/`isTableFieldAccess` 用裸 `prevLeaf`+`trim`，相邻空白叶 trim 后不等于锚点 → `isUnresolvedVariableCandidate` 不排除 → Unresolved variable 误报；goto 侧 `resolveLabelReference` 找不到带空格的 label → "Label '…' is not visible" 误报。
- **证据**：`LuaIdentifierRolesWhitespaceLeavesTest` 修复前 3 用例红。
- **严重度**：P2（特定书写风格下持续误报）。
- **修复**：改用 `PsiTreeUtil.prevVisibleLeaf`/`nextVisibleLeaf`（与 `isGotoLabelReference` 同语义）；回归 5 用例（含紧凑拼写控制组）。

## I-03 补全接收者双管线标识符选择策略分歧 —— 已消除（2026-12-13）

- **现象（代码层，消除前）**：`CompletionReceiverResolver` 中 `resolveReceiverBindingType` 用 `identifiersInRange(...).firstOrNull()`（只试 offset 最大的一个标识符），`resolveReceiverExpressionType` 用 `firstNotNullOfOrNull`（逐个试直到有类型）且带 `SIMPLE_IDENTIFIER` 全文门槛（复合接收者整段跳过）。
- **复现尝试**：6 个中间态行为用例（`set_` 半截、`add_fi`、冒号后、局部别名接收者、模块成员、includes 字符串）+ 既有 ~15 个补全行为用例——全部绿，未复现"早退/不弹"。
- **证据**：`XMakeCompletionEditorBehaviorTest`（本验证新增 6 例全绿）；当时的源码分歧见 `CompletionReceiverResolver.kt:114,161,169`。
- **严重度**：P3（结构瑕疵，未发现行为缺陷）。
- **处置**：已消除（2026-12-13）。接收者的类型回答统一走 `MemberReceiverTypeInference` 与 `MemberCallClassifier`，`resolveReceiverExpressionType` 与 `SIMPLE_IDENTIFIER` 全文门槛删除，两条管线不再有分歧。行为无变化，上述中间态用例保持全绿。

## I-04 文件中部未闭合长括号吞噬到 EOF —— 已修复 🛠（2026-12-06）

- **复现**：xmake.lua 中部写 `local s = [[未闭合`（其后仍有正常代码）。
- **行为（修复前）**：词法 `LuaLexerBase.read_long_string_content` 一路吞到 EOF（词法动作向词法器的错误监听器报 unfinished long string，插件没有装自己的监听器），其后全部代码失活，PSI 里没有错误元素，编辑器里没有任何信号。
- **证据（修复前）**：`LuaLexerBase.java:103-112` 的 `read_long_string_content`（修复后读长括号的是 `read_long_bracket`）；P:p5-malformed/p5-longbracket/xmake.lua。
- **严重度**：P2（多行文档字符串打到一半/漏 `]]` 时大段失活；频率低于短字符串场景）。
- **处置**：2026-12-06 修复，提交 `815c6fa0`。xmake 3.1.2 对没闭合的长字符串、长注释一律拒绝加载（`unfinished long string`、`unfinished long comment`，运行时级），所以吞到 EOF 本身没有错，错在没有信号。修法不是原来设想的“行界定错误 token”：词法器给没闭合的长字符串、长注释各自的 token（`UNTERMINATED_LONGSTRING`、`UNTERMINATED_LONG_COMMENT`），范围仍到 EOF，按 BAD 着色；登记点 8 处。红测 `LuaSyntaxHighlighterTest::testLongBracketsTheirCloserNeverComes`；9 个变异里 8 个抓住，第 9 个是等价变异，说明见 completion-deep-dive.md 第二十五节 25.6。对照：短字符串同类问题已在 I-08 修复。

## I-05 synthetic API 声明每次引用解析新建一份 PSI —— 遗留 ⚠️

- **现象（现状）**：`SyntheticApiDeclarationIndex.syntheticDeclaration` 每次调用 `SyntheticApiDeclarationProjectionBuilder.createFile`，但只投影被请求的那一条目（微投影，单条目的小文件，不再解析整份合成文件）；索引按目录代缓存（`XMakeApiDeclarationService` 同代复用），每次查找新建的只是一份单条目的 PSI。
- **重要发现**：这是**契约钉死的故意设计**——`XMakeApiDeclarationServiceReloadTest::testSyntheticDeclarationsFromSameGenerationAreEquivalentButNotSamePsi` 断言同代两次查找"等价但不同 Psi 实例"。加缓存会破坏该契约。
- **用户可感知**：原先"每次全量解析 ~千行合成文件"的开销已被微投影取代；剩下的是单条目 PSI 的重建，代价很小。
- **严重度**：P3（性能项，非正确性；成本已收窄）。
- **处置**：记录。契约不变（同代两次查找仍是两个 Psi 实例）；若要进一步优化需先改契约，属设计决策。

## I-06 域解释器不感知文件角色 —— 遗留 ⚠️

- **现象（现状）**：`XMakePsiDomainInterpreter` 无条件以 `DomainKind.DESCRIPTION + DomainRoot.Global` 起步（`XMakePsiDomainInterpreter.kt:51-52`）；角色模型（`XMakeFileRole`、`ExecutionDomain`、`XMakeExecutionContextDerivation`）已随死模型删除（`074747c1`），生产管线没有文件角色概念。
- **实际影响面修正**：fileType 只按文件名 `xmake.lua` 注册（`plugin.xml:92-94`；不分大小写，见 I-17），import 的 `.lua` 模块文件不进入 XMake 分析——简报预期的"模块文件误报"在常规工程中**不会出现**（模块文件根本没有该语言）。角色感知缺失保持为范围边界。
- **严重度**：P3。
- **处置**：记录。若未来把语言注册扩展到 `.lua` 或引入模块文件分析，先重建文件角色（按可达性推导：根文件与经 `includes` 到达的是描述文件，经 `import` 到达的是模块），未知角色只给 Lua 功能。

## I-07 `includes(...)` 字符串无路径补全 —— 已修复 🛠（2026-11-21，`0f2b63ef`）

- **复现**：`includes("s<caret>")` 触发补全。
- **行为（修复前）**：无候选。`XMakeIncludePsiReference.getVariants()` 返回 `emptyArray()`；import 路径有分段补全而 includes 没有，体验不一致。
- **证据（修复前）**：2026-11-16 沙箱实测无候选（ide-behavior-matrix.md 第八节 D-E）。`XMakeCompletionEditorBehaviorTest::testIncludesStringPathMidTypingStaysQuiet`（本验证新增）钉的是字符串里不弹语句补全，不是路径补全为空，今天仍然如此。
- **严重度**：P3（功能缺口，非正确性）。
- **处置**：已修复。`XMakeIncludePsiReference.getVariants()` 给出同目录的文件与目录名，`XMakeCompletionEditorBehaviorTest::testIncludePathCompletionOffersSiblings` 与 `XMakeIncludeReferenceTest::testIncludeReferenceOffersSiblingVariants` 覆盖。2026-12-06 核对时发现本条的标题与汇总仍写着“遗留”，已改正；其余仍写“遗留”的条目这一轮没有逐条核对。

## I-08 未终止短字符串吞噬后续全部代码 —— 已修复 🛠

- **复现**：
  ```lua
  target("broken")
      add_files("src/*.c
  target("after-error")
      set_kind("binary")
  target_end()
  ```
- **修复前行为**：`target_end` 等后续调用全部不可达（`NORMALSTRING` 否定类允许换行，词法吞到下一个引号或 EOF——本例吞掉两段到 EOF）。打字打到 `add_files("src/` 一半时整个文件其余部分失活（无补全/无高亮/无诊断），违反"半截输入暂态"要求。
- **根因**：`LuaLexer.g4` `NORMALSTRING/CHARSTRING: '"' (EscapeSequence | ~('\\'|'"'))* '"'` 中 `~(...)` 匹配换行。
- **修复**：否定类排除 `[\r\n]`（保留 `\` + 真实换行的合法转义）；新增行界定的 `UNTERMINATED_NORMALSTRING/UNTERMINATED_CHARSTRING` token；parser `string` 规则接受之使解析存活；词法高亮将两个新 token 映射为 BAD 色（诚实信号）。
- **修复收尾（静态审计轮补充，S20）**：`LuaQuoteHandler` TokenSet 与 `LuaASTFactory.createLeaf` 映射漏加两个新 token——未闭合引号内敲引号会双插而非闭合（打字体验回归）。已补并加回归测试 `testRecognizesUnterminatedLineBoundedStringTokensAsLiterals`（先红后绿）。
- **附带发现（构建卫生）**：antlr gradle 插件对 lexer/parser 两个 .g4 的增量生成可能产生**词表错位的成对产物**（`LuaParser.tokens` 与 `LuaLexer.tokens` 对同一 token 记不同编号）——表现为此前全绿的语法面用例突发大面积 mismatched input。清空 `build/generated-src/antlr` 后同轮重生成即恢复对齐。改文法后若见无法解释的全面解析错乱，先怀疑词表错位。
- **证据**：`XMakeParserBaselineTest::testParserRecoversFromUnterminatedStringAndKeepsLaterCallsReachable` 修复前红（`target_end must stay reachable`）；修复后绿 + 全语法面回归绿。
- **严重度**：P1（常见中间态输入，大面积失活）。

## I-09 includes 长括号字符串引用 range 越界 —— 已修复 🛠

- **复现**：`includes([[first.lua]])`，取引用 `rangeInElement`。
- **修复前行为**：`TextRange.create(1, textLength - 1)` 硬编码 1 字符边界 → range=`[first.lua]`；`[=[…]=]` 与首换行形态同理越界。悬停/选中/重命名目标错位。
- **修复**：`LuaStaticStringLiterals.exactUnescapedStaticContentRange`（与 `exactUnescapedStaticContentText` 同语义：引号对/长括号 opener-closer 对/首换行跳过）；`XMakeIncludePsiReference.getRangeInElement` 改用之。
- **附带发现**：include 引用注册在 `LuaString` 的**内层字面叶**上（`XMakeIncludeReferenceProvider` 取 `element.parent as? LuaString`），对规则节点直接问 `references` 得空——消费者需走 caret 式查找。行为正确但易踩坑，已记入矩阵注记。
- **证据**：`XMakeIncludeReferenceRangeTest` 修复前 3 用例红（`expected:<(2,11)> but was:<(1,12)>` 等）；修复后 4 用例绿。
- **严重度**：P2（导航/悬停体验错位）。

## I-10 非工程根目录打开时 API catalog 永不加载，语言支持只剩词法层 —— 遗留 ⚠️（沙箱实测发现）

- **复现**（沙箱 CLion 2026.2，runIde 带目录参数直接打开 `E:/Projects/ClionProjects/XMake`——该目录**根下无 xmake.lua**，样例工程全在子目录）：
  1. 工程以 text editor 模式打开、索引完成后，打开任意子工程 xmake.lua；
  2. target 块内真实键入 `s` → 自动弹出小补全窗（644×121，仅文件内标识符）；
  3. 继续键入 `et_` → 弹窗消失；在 `set`/`set_` 上 Ctrl+Space → **无任何候选**。
- **根因链**：`XMakeRuntimeCatalogService.refreshCatalogs` 要求
  `project.activeOrSingleXMakeBuildProfile` 非空且 `resolveToolkit` 成功，否则直接
  return（无日志）→ API catalog 恒为 `Unavailable` → API 补全/域校验全部为空；
  文件内词法候选（LuaCompletionCandidateSource）仍在，造成"有语言、无 API"的
  半支持状态。用户感知：xmake.lua 有 Lua 高亮，但 `set_` 不弹任何域 API，且无
  任何提示解释原因。
- **证据**：idea.log 中无任何 toolkit/catalog 行；源码
  `XMakeRuntimeCatalogService.kt:97-99`（profile/toolkit 早退）；
  沙箱实测截图序列（D1 用例）。
- **严重度**：P2（常见打开方式之一即触发；非崩溃但语言支持静默失效，无用户可感知诊断）。
- **处置**：记录。修复方向（择一/组合）：①工程根无 xmake.lua 但子目录存在时，
  catalog 退化为"全局 toolkit 目录扫描"；②至少在无 catalog 时给出一次性提示或
  状态栏图标；③补 `refreshCatalogs` 早退路径的日志，便于诊断。

## I-11 toolkit 检测无自动触发点，开箱语言支持静默失效 —— 已修复 🛠（修复见文末"修复轮"附注）

- **复现**（沙箱 CLion 2026.2，runIde 分别打开 `E:/Projects/ClionProjects/XMake`（无根
  xmake.lua）与 `.../p1-minimal`（**有**根 xmake.lua）两轮，结论一致）：
  1. 工程打开、索引完成后，idea.log 中**无任何** ToolkitDetector 日志行
     （`Host: ... ExitCode: ...` / `Found path ...` / `Detect version ...`）；
  2. `XMakeCompileCommandsSynchronizer` 报
     `The XMake toolkit for profile 'Default' is unavailable: XMake toolkit is not set...`；
  3. 打开 xmake.lua，target 块内真实键入 `s`→仅文件内词补全弹窗；`set`/`set_` +
     Ctrl+Space → **无候选**（API catalog 恒 Unavailable，D1 用例）；
  4. 在设置里搜索并尝试进入 "XMake Profiles" 页仍未触发（Enter/树点击未可靠选中页；
     组件未实例化则 `addNotify` 不跑）。
- **根因**：`ToolkitManager.detect()` 全仓库仅两处调用，全在 `ToolkitComboBox`
  （`addNotify` 与 popupMenuWillBecomeVisible，`ToolkitComboBox.kt:75,93`）。没有
  StartupActivity/ProjectActivity 在工程打开时触发检测；xmake 装在
  `C:\Program Files\xmake`（PATH 可见，`where.exe xmake` 可命中）却永不被发现。
  链路：无检测 → toolkit registry 空 → profile 解析 toolkit 失败 →
  `XMakeRuntimeCatalogService.refreshCatalogs` 早退 → API catalog 空 → API 补全/
  域校验/unresolved 检查全部静默失效（与 I-10 同一末端表现，但根因更靠前）。
- **用户感知**：打开任意 XMake 工程，xmake.lua 只有 Lua 词法高亮；`set_` 不弹 API；
  错误 API 不标红；直到用户碰巧打开某个含 ToolkitComboBox 的 UI（新工程向导、
  特定设置页）语言支持才"复活"。
- **证据**：两轮沙箱 idea.log（时间窗 05:52:36 起）grep ToolkitDetector 零命中；
  `ToolkitComboBox.kt` 调用点事实；D1 截图序列。
- **严重度**：**P1**（默认安装+默认打开路径下，preview 的核心卖点——语言支持——
  完全不工作；非崩溃但属于主流程功能失效）。
- **处置**：记录（属 CLion 工作区特性侧，与语言支持强相关）。修复方向：注册一个
  LightweightProjectActivity 在 smart mode 入口触发一次 `ToolkitManager.detect(project)`
  （或 catalog 早退路径上按需触发），即可让 I-10/I-11 两个末端表现一起消失。

## 附：静态审计轮（2026-11-16 第二轮）排除项与卫生债

对 lang/ 做了逐文件静态审计（词法/文法/谓词/shape/文本扫描/补全上下文/域解释器/
EntryCall/编辑器特性），除上文已修项外，以下疑点经源码推演+测试证伪/降级：

- **S1/S2 长括号扫描器死循环嫌疑**：`skip_sep` 的消费路径推演——closer 不匹配时
  default 分支保证前进，EOF 兜底，无死循环。排除。
- **S3/S4 注释扫描不识别长字符串**（`isInSingleLineComment`）：长字符串内容里的
  `--` 会被误判为注释起点，但 `skipLongComment` 恰好跳到字符串 closer，所有可构造
  路径结果与正确值一致（closer 巧合掩盖）。降级为代码卫生。
- **S5 `skipQuotedString` 跨行与 I-08 行界定词法不同步**：`isInsideLongBracketString`
  的预处理会把上一行未闭合引号吞到下一行同种引号处。净影响为零——smart 补全路径
  走 PSI 判定、dumb 路径的行内版 `isInsideUnclosedShortStringOnCurrentLine` 与
  TypedHandler 的 `isInsideOrdinaryString` 均为行界定实现，双检测互补掩盖。记为
  一致性卫生债（修复需动两个正确互补的检测器，风险大于收益）。
- **S7 `detectCallStringPrefix` 回扫引号歧义**：闭引号前必为内容字符或开引号，
  `(` 前置检查在所有可构造形态下幸存。排除（结构不严谨但无误判路径）。
- **S8/S19 `..`/`...`/vararg 与方法名/限定名声明**：`findMemberAccessSeparatorIndex`
  的相邻排除、`isFunctionDeclarationName` 的 `lastOrNull` 均正确。排除。
- **S10-S12 for 循环变量/local 前缀/table 键谓词**：回扫边界推演正确。排除。
- **S13-S16 域解释器**：表达式右值里的域调用不误开帧、SCRIPT 相位不识别域指令、
  EOF 隐式闭合/namespace 必须显式 end、不匹配 `_end` 报 issue 不掉域——与 xmake
  语义一致。排除。
- **S17/S18 `hasStableArgumentList`**：尾逗号/错误元素判定合理。排除。
- **S21-S23/S25 Commenter/BraceMatcher/Enter/TypedHandler**：行为符合预期，
  TypedHandler 的字符串/注释检测为行界定（与 I-08 一致）。排除。

## I-12 实例方法补全在 `receiver:` 空 prefix 位置无候选 —— 遗留 ⚠️（动态实测发现）

- **复现**（沙箱 CLion 2026.2，catalog 已加载状态）：钩子内真实键入
  `on_load(function (target) target:`（光标停在冒号后），按 Ctrl+Space。
- **行为**：无任何候选。紧接着键入字母（如 `na`）则自动弹出完整的 target 实例方法
  列表（name/basename/fullname/…均带 target 标签）——即空 prefix 路径失败、
  非空 prefix 路径正常。
- **证据**：动态矩阵 D-C1/D-C2（第二轮）截图序列；对照单元测试
  `XMakeCompletionEditorBehaviorTest::testInstanceReceiverAfterColonMidTypingPopsInstanceMethods`
  用的是带字母的 prefix（`na`/`tar`），恰好绕过了空 prefix 分支，故单元全绿。
- **疑似根因**：`CompletionContextDetector` → MemberAccess 上下文识别成功，但
  `instanceMethodAccessResult` 在空 prefix 时被 prefix matcher/候选收集过滤为空
  （`result.withPrefixMatcher("")` 类路径仅 import 补全使用）。
- **严重度**：P3（用户在冒号后停顿再显式补全的场景；字母键入即恢复）。
- **处置**：记录。修复方向：成员访问上下文下空 prefix 时返回全量实例方法
  （import 路径的空 prefix 处理可作参照）。

## I-13 import 绑定标识符在实时 IDE 中被标红 unresolved —— 候选缺陷（动态实测发现，待确认）

- **复现**（沙箱 CLion 2026.2，catalog 已加载）：
  ```lua
  on_load(function (target)
      import("core.base.json")
      json.encode({})
      import(".helper")
      helper.boot()
  end)
  ```
- **行为**：`json` 与 `helper` 标识符显示红色下划线（unresolved 错误样式）；同文件中
  `:: pg_label ::` / `goto pg_label` 的标签解析**无红色**（标签管线着色正确）；
  域 API 金色、关键词蓝色、注释灰色均正常。
- **疑点**：import 绑定的引用解析（导航）有单元测试背书
  （XMakeImportedBindingReferenceTest 全绿），但 **unresolved 变体判定路径**疑似
  未消费 import 绑定知识 → 实时 IDE 误报。或为警告级样式而非错误级（右上角错误
  计数 7 中 json/helper 的贡献数待 hover 确认——驱动被前台竞争阻断）。
- **严重度**：P2（若证实为误报）/ 待定级。
- **处置**：记录；需一次 hover/PSI Viewer 确认（当前输入焦点竞争阻断）。

### 附：本轮修正

- **I-11 表述修正**：发现 "XMake project detected — Link it to use the native
  XMake project model" 通知（含 **Link XMake Project** 按钮）确实存在——但仅在
  "以文件路径启动"的打开形态下出现（此前两种工程目录启动形态均未见）。I-11 的
  "无任何引导"结论收窄为"引导通知出现形态不一致，且 toolkit 自动检测仍缺失"。

## I-14 三条补全管线实机为空 / 上下文错配 —— 已修复 🛠（部分修正归并）

**修正说明（重要）**：动态实测的三个"空候选"结论经单元级复验后范围收窄：
1. **policy 策略名**：W1 实测的空候选由播种文件的**未终止引号**毒化（空内容 →
   `detectCallStringPrefix` 返回 null）——非策略管线断链。修复改为：文本分支允许
   空 prefix（`allowBlankPrefix`），未闭合引号 mid-typing 场景也可出候选。
2. **goto 标签**：确证为真缺陷且已修复——新增 goto 上下文补全分支（标签解析器
   `visibleLabelNames` 供候选 + `Label` 候选类型 + 语句 API 抑制），三种形态
   （块内无 prefix/带 prefix/无可见标签静默）全部有测试。
3. **includes 路径**：确证为真缺陷且已修复——`getVariants()` 实现同目录文件/目录
   变体 + provider 专用 `IncludePath` 补全分支（域校验沿用引用解析器）。
- **证据**：新增/扩充测试 6 个（goto×3、policy×1、includes×2，均先红后绿或新增覆盖）。
- **严重度**：修复前 P2；现关闭。

## I-16 CLion 2026.3 平台迁移（环境升级发现，2026-11-21）—— 已修复 🛠

构建环境在会话间从 2026.2（262.8665.262）切到 **2026.3（263.7307.209）**
（gradle.properties：runIdeVersion=2026.3 / pluginSinceBuild=263）。迁移断裂两处 +
一处行为回归，均已修复：

1. **`SyntaxHighlighter.getTokenHighlights` 参数收紧为非空**——`LuaSyntaxHighlighter`
   覆写签名对齐（平台候选签名 `fun getTokenHighlights(p0: IElementType)`）。
2. **`PsiElementBase.getProject()` 在分离树上抛 PsiInvalidElementAccessException**：
   2026.3 新捆绑的 ML "Next Edit" 重命名历史监听器
   （`NextEditFileHistoryRenameRefactoringListener.refactoringDone`）对 refactoringDone
   事件数据里的**改名前元素**链式调 `getProject()`/`getNameIdentifier()`/`getParent()`；
   我们的 `LuaDeclarationOwner`（FakePsiElement 包装）委托到被 reparse 分离的旧树 →
   测试内 LOG.error 失败。修复：`LuaDeclarationOwner` 自愈化——构造时捕获 project
   引用；`setName` 原地重绑 identifier（val→var，包装跟踪改名后新树）；
   `getParent/getContainingFile/getNameIdentifier` 经 viewProvider 取活体树。
3. **候选**：`getTokenHighlights` 修复后全量 2230 例绿，rename 一项因上述 (2) 失败——
   已由 (2) 修复。bisect 验证与微投影无关。
- **证据**：bisect（撤微投影补丁后 rename 仍红）；错误栈
  （`NextEditFileHistoryRenameRefactoringListener.processRename` →
  `PsiElementBase.getProject:227`）；2026.3 jar 扫描定位
  `PsiInvalidElementAccessException` 消息模板。
- 修复后全量 **444 类 / 2232 例 / 0 失败**（2026.3 基线）。

## I-15 限定函数声明非末段名被标红 unresolved（合成文件 467 错）—— 已修复 🛠（修复见文末"修复轮"附注）

- **复现**：任意 `function net.ping() end` / `function async.jobgraph.new() end`
  —— 非末段名（net/async）被 unresolved 红色标亮。在 Ctrl+B 到达的
  `__xmake_api_declarations__.lua` 合成文件中集中爆发（**467 个错误**、整条红
  gutter），用户导航落地即见满屏红。
- **根因方向**：`LuaIdentifierRoles.isFunctionDeclarationName` 用 `lastOrNull()`（仅豁免
  末段名）；非末段组件是表字段赋值目标（`net.ping = function`），应等同
  isAssignmentTarget/isTableFieldAccess 豁免链——实际未被任一豁免命中。
- **严重度**：P2（合成文件满屏红 + 用户代码 `function t.x.y()` 同样标红 t/x）。
- **处置**：记录。修复方向：isFunctionDeclarationName 改为"末段=声明名，非末段=
  赋值目标豁免"；回归测试用 `function a.b.c() end` 断言 a/b 无 unresolved。

## I-17 大写拼写的根描述文件得不到语言支持 —— 已修复 🛠（2026-12-06）

- **复现**：Windows 上把根文件命名为 `XMAKE.LUA`，在编辑器里打开。
- **行为（修复前）**：文件是平台的 TextMate 类型，没有补全、检查与高亮；xmake 3.1.2 却把它当根描述加载（运行时级）。
- **根因方向**：`plugin.xml` 同时写了 `fileNames` 与 `fileNamesCaseInsensitive`，平台只留下一个区分大小写的关联；方言变化后的重新解析又按精确名字查文件名索引。
- **严重度**：P2（功能缺失，不产生误报）。
- **处置**：2026-12-06 修复，提交 `3679f3c5`、`bf3a821b`。注册只留 `fileNamesCaseInsensitive`；重新解析按文件类型查索引；图标提供器不分大小写。红测 `XMakeLanguageWiringTest::testTheFileNamedXmakeLuaCarriesTheLanguageWhateverItsCase`、`ProjectLuaDialectTest::testAFileNamedInAnotherCaseParsesAgainWithItsTextIntact`，8 个变异全抓住。影响与留给用户的取舍见 completion-deep-dive.md 25.5、25.9。

## I-18 被 `includes` 加载的文件保存后不再问 xmake —— 已修复 🛠（2026-12-06）

- **复现**：根文件 `includes("cfg/settings")`；保存 `cfg/settings.lua`。
- **行为（修复前）**：只有名为 `xmake.lua` 的文件变化才让插件再问一次 xmake（运行时级，真实 xmake 走插件的完整链路）。
- **根因方向**：VFS 监听只认 `xmake.lua`。
- **严重度**：P2（少报：xmake 那边变了的东西插件不知道）。
- **处置**：2026-12-06 修复，提交 `4ba54e20`。规则、平台事实、20 个变异与没有覆盖到的四处见 completion-deep-dive.md 25.2。

## I-19 未闭合的 namespace 被报错，而 xmake 不报 —— 已修复 🛠（2026-12-06）

- **复现**：`namespace("test")` 之后不写 `namespace_end()`。
- **行为（修复前）**：文件末尾报 Unclosed Description domain (namespace).。
- **根因方向**：插件自己定的规则。xmake 3.1.2 对这种写法不报任何错，只是 target 的全名累积成 `test::test::test::hello`（运行时级；疑似 xmake 自己的缺陷，待验）。
- **严重度**：P3（潜在的误报；这个 issue 只挂在文件末尾的位置上，编辑器里 4 个标识符没有一个携带它）。
- **处置**：2026-12-06 修复，提交 `5fec1d9b`，issue 删除。见 completion-deep-dive.md 25.3。

## I-20 `import` 的路径不能跳转，而 `includes` 的可以 —— 已修复 🛠（2026-12-06）

- **复现**：在 `import("core.base.json")` 的路径上转到声明。
- **行为（修复前）**：字符串上没有引用（运行时级）。
- **严重度**：P3（功能缺口，非正确性）。
- **处置**：2026-12-06 修复，提交 `d12a79d1`。解析走分析读模块的同一个查找。红测 `XMakeImportReferenceTest` 8 条，7 个变异全抓住。见 completion-deep-dive.md 25.7。

---

## 修复轮附注（2026-11-16 第三轮：按优先级实施修复）

按用户批准的优先级实施修复，全部先红后绿或带新增覆盖，最终全量
**444 类 / 2230 例 / 0 失败**：

1. **I-11 修复**：新增 `XMakeToolkitDetectActivity`（ProjectActivity，工程打开即
   `ToolkitManager.detect(project)`），plugin.xml `postStartupActivity` 注册。
   实机复验点：下一次 runIde 启动日志应出现 ToolkitDetector 检测行。
2. **I-15 修复**：`LuaIdentifierRoles` 新增 `isFunctionDeclarationPathComponent`
   （`parent is LuaFunctionName` 即豁免）加入 `unresolvedVariableExclusions`；
   引用排除数组不动（非末段名引用仍工作）。测试
   `LuaIdentifierRolesFunctionNameTest`（4 例：net.ping / a.b.c / option:add / 自由
   标识符对照）。合成文件满屏红随之消失。
3. **I-14 修复**（范围修正后）：①policy 文本分支 `allowBlankPrefix` 容忍空内容
   （未闭合引号 mid-typing 可出候选）；②新增 goto 标签补全分支
   （`LuaLabelVisibility.visibleLabelNames` + `Label` 候选 + 语句 API
   抑制——空标签集也静默，不再错配弹 API）；③includes 补全分支
   （`IncludePath` 候选 + `getVariants` 同目录变体 + 域校验）。
   **范围修正**：policy 管线本身未断（W1 空候选系未终止引号毒化实测）；策略名
   非空内容场景单元级本就正常。
4. **I-12 存疑降级**：单元级无法复现（成员分支本就有 `PlainPrefixMatcher` 空
   prefix 处理）；D-C1 的 Ctrl+Space 观测发生在 event 策略修复前，**证据无效**。
   标注为"需实机 event 策略复验"，暂不改代码。
5. **I-13 存疑降级**：单元级不可复现（`testClassifiesDefaultBoundImportModuleCall`
   通过——分类管线正确消费默认 basename 绑定）；live 红色需 IDE hover 定级。
   测试保留为回归覆盖；标注"实机复因待查"。

**构建卫生新发现**：改函数签名（默认参数）后，构建缓存恢复的**未改动调用方**
旧字节码会残留旧签名调用 → 运行期 NoSuchMethodError（本轮
`detectCallStringPrefix` 3 参调用）；`clean + --no-build-cache` 强制重编解决。
与语法轮的词表错位同属"缓存恢复陈旧产物"家族。

---

## 汇总

| 处置 | 编号 |
|---|---|
| 已修复（本分支，先红后绿）| I-01 位运算优先级、I-02 空白叶子谓词、I-04 未闭合长括号、I-07 includes 路径补全、I-08 未终止短字符串（含 S20 打字收尾）、I-09 includes 引用 range、I-11 toolkit 自动检测、I-14 goto/策略/includes 补全、I-15 限定函数名标红；2026-12-06 这一轮新记的 I-17 根描述文件名大小写、I-18 被包含文件保存后刷新、I-19 未闭合 namespace、I-20 import 路径跳转 |
| 遗留-瑕疵/设计债 | I-05 synthetic 每次查找新建单条目 PSI（契约钉死）、I-06 域解释器不感知文件角色（角色模型已删除）、I-10 非工程根目录 API catalog 不加载（随 I-11 评估）、I-12 冒号空 prefix（需实机复验）、I-13 import 绑定标红（需实机复因） |
| 已消除（结构层面，无先红后绿回归） | I-03 补全接收者双管线选择策略分歧（2026-12-13，行为无变化） |
| 崩溃类（P0）| 无 |
