# 语法覆盖矩阵（Preview V3 语言支持验证）

> **历史记录（旧线）。** 本文写于 Preview V3 及更早的线，提交号与判断属于旧线；新一轮审核从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。

> 判定图例：✅ 通过｜🛠 曾失败、已在本分支修复并有回归测试｜⚠️ 有瑕疵（见 issues.md）｜⬜ 未覆盖
>
> 证据标签：
> - `T:<测试类>` = 单元级证据（`gradlew test` 绿）
> - `F:<测试类>` = 先红后绿的回归测试（修复由本验证引入）
> - `P:<样例工程>/<文件>:<行>` = 样例工程坐标（沙箱复核阶段引用）
> - `I:<编号>` = 遗留问题（见 issues.md）
>
> 主测试运行：`gradlew.bat test`，全量基线 2181 个用例（见 README.md 统计）。

## 一、Lua 5.4 语法面

| 语法面 | 样例（样例工程坐标 / 测试内嵌） | 期望行为 | 实际行为 | 判定 | 证据 |
|---|---|---|---|---|---|
| chunk 注释（行/块/`--[=[`带级）| `LuaGrammarSurfaceTest::testChunkFormsAndComments` | 0 PSI 错误 | 0 错误，注释正确分词 | ✅ | T:LuaGrammarSurfaceTest |
| shebang 行 | 同上 | 作为注释词法 | COMMENT/SHEBANG 进注释 TokenSet | ✅ | T:LuaGrammarSurfaceTest + P:p1-minimal/src/main.c 旁的 xmake.lua 头注释 |
| local 声明与属性（`<const>`/`<close>`）| `LuaGrammarSurfaceTest::testLocalDeclarationsWithAttributes` | 0 错误；属性名不被当变量引用 | 0 错误；`isLocalAttributeName` 排除 | ✅ | T:同上 |
| 多重赋值/交换赋值/字段与索引赋值 | `testAssignmentForms` | 0 错误 | 0 错误 | ✅ | T:同上 |
| if/elseif/else | `testControlFlow` | 0 错误 | 0 错误 | ✅ | T:同上 |
| while/repeat-until/break | 同上 | 0 错误 | 0 错误 | ✅ | T:同上 |
| 数值 for（含负步长）/泛型 for（多变量）| 同上 | 0 错误；循环变量作用域正确 | 0 错误；`isForLoopVariable` 正确 | ✅ | T:同上 + T:LuaLexicalNameResolverTest |
| 函数定义（global/local/限定名 `t.x.y`/方法 `t:m`/vararg）| `testFunctionDefinitionsAndVararg` | 0 错误 | 0 错误 | ✅ | T:同上 |
| 函数调用糖（串参 `f"str"`、长串参 `f[[long]]`、表参 `f{..}`、链式 `a.b:c().d[1]:e()`、括号表达式调用）| `testFunctionCallsAndSugars` | 0 错误 | 修复词法后 0 错误（此前因词表错位红过一次，重生成后绿） | ✅ | T:同上 |
| 短字符串转义（`\n \t \\ \" \' \65 \x41 \z续行 \u{...}`、反斜杠+真实换行）| `testShortStringEscapes` | 0 错误 | 0 错误；`EscapeSequence` 保留 `'\\' '\r'? '\n'` | ✅ | T:同上 |
| 长括号字符串（`[[`/`[=[`/`[==[`，内容含 `]]`/`]=]`）| `testLongBracketStringLevels` + P:p4-script-heavy/xmake.lua:76-80 | 0 错误；内容抽取正确 | 0 错误 | ✅ | T:同上 |
| 长括号首换行跳过 | `testLongBracketFirstNewlineIsSkippedInContent` | 内容从首换行后开始 | `exactLongBracketContentText` 跳过首换行 | ✅ | T:同上 + F:XMakeIncludeReferenceRangeTest |
| 数字面（int/float/十六进制/十六进制浮点/指数/`.5`）| `testNumberForms` | 0 错误 | 0 错误 | ✅ | T:同上 |
| goto 与 label | `testGotoAndLabels` + P:p5-malformed/p5-lua-semantics/xmake.lua:9-15 | 0 错误；label/goto 可见性判定正确 | 0 错误（见"空白锚点"行） | ✅ | T:同上 |
| `:: label ::`（label 内侧带空格）| P:p5-malformed/p5-lua-semantics/xmake.lua:11 | `isLabel`=true，不产生 Unresolved/Label-not-visible 误报 | 修复前误报（裸 prevLeaf+trim 撞上空白叶）；修复后正确 | 🛠 | F:LuaIdentifierRolesWhitespaceLeavesTest |
| `t . field`（点号后空白）| P:p5-malformed/p5-lua-semantics/xmake.lua:19-20 | `isTableFieldAccess`=true，不误报 Unresolved | 修复前误报；修复后正确 | 🛠 | F:LuaIdentifierRolesWhitespaceLeavesTest |
| 位运算优先级 `1 \| 2 == 2` 等 | P:p5-malformed/p5-lua-semantics/xmake.lua:3-7 | `(1\|2)==2`（Lua 5.4 §3.4.8） | 修复前 `1\|(2==2)`（bitwise 候选排最后=最低优先级）；修复后按 Lua 5.4 排序 | 🛠 | F:LuaBitwisePrecedenceTest |
| 移位 vs 异或优先 `1 ~ 2 << 3` | 同上 | `1 ~ (2 << 3)` | 修复前同层左结合 `(1~2)<<3`；修复后正确 | 🛠 | F:LuaBitwisePrecedenceTest |
| 同层左结合 `\|`/`&`/`<<` 链 | `LuaBitwisePrecedenceTest::testLevelsStayLeftAssociativeWithinEachOperator` | 左结合 | 左结合 | ✅ | T:同上 |
| 幂运算右结合 `2 ^ 3 ^ 2` | 同上 | 右结合 | 右结合 | ✅ | T:同上 |
| `..` 优先于比较/移位 | `testConcatStillBindsTighterThanComparisonAndShifts` | `(1..2)==2`、`(1..2)<<3` | 两者均正确 | ✅ | T:同上 |
| 表构造符（数组/键值/`[exp]=v`/嵌套/混用分隔符）| `testTableConstructors` | 0 错误 | 0 错误 | ✅ | T:同上 |
| 多返回值与 vararg 展开 | `testMultipleReturnsAndVarargExpansion` | 0 错误 | 0 错误 | ✅ | T:同上 |
| 一元/二元运算符全集（`# ~ - not ^ // % .. << >> & \| ~ 比较 and or`）| `testUnaryAndBinaryOperatorSurface` | 0 错误 | 0 错误 | ✅ | T:同上 |
| 标识符拼写面（`_x1`/`__a_b_2`/`_ENV`）| `testIdentifierSurfaceSpellings` | 正确产出 LuaIdentifier | 正确 | ✅ | T:同上 |
| 未终止短字符串（半截输入暂态）| P:p5-malformed/p5-broken/xmake.lua:3 | 后续行保持可分析（主流 Lua IDE 行为） | 修复前：词法吞到下一个引号/EOF，整文件失活（`target_end` 不可达）；修复后：行界定 UNTERMINATED token，后续可析，token 以 BAD 色高亮 | 🛠 | F:XMakeParserBaselineTest::testParserRecoversFromUnterminatedStringAndKeepsLaterCallsReachable |
| 未闭合长括号到 EOF | P:p5-malformed/p5-longbracket/xmake.lua:3-6 | Lua 读到 EOF 并拒绝加载（xmake 3.1.2 实测：`unfinished long string`、`unfinished long comment`） | 到 EOF 的 `UNTERMINATED_LONGSTRING` / `UNTERMINATED_LONG_COMMENT` token，按 BAD 着色；PSI 无错误元素；**文件中部出现的未闭合长括号同样到 EOF**，与 Lua 的读法一致。2026-12-06 之前没有任何信号 | 🛠（2026-12-06） | T:XMakeParserBaselineTest::testParserRecoversFromUnclosedLongBracketAtEof + F:LuaSyntaxHighlighterTest::testLongBracketsTheirCloserNeverComes + I-04 |
| 半截指令（`set_kind(`/`add_files(` 到 EOF）| P:p5-malformed/p5-broken/xmake.lua:5-6 | 局部错误，后续语句可达 | 局部 PSI 错误；后续 `target`/`set_kind` 调用可达 | ✅ | T:XMakeParserBaselineTest::testParserRecoversFromHalfTypedDomainInstructions |
| 半截成员访问（`json.en` 无后续）| 内嵌（基线测试）| 单个局部错误 `"expected '=' or call arguments"`，边界不吞后续 | 正确 | ✅ | T:LuaInvalidExpressionStatementPsiTest + XMakeParserBaselineTest |
| 缺右括号 `target("broken` | P:p5-malformed/p5-broken/xmake.lua:2 | 局部错误 | 局部错误；后续可达 | ✅ | T:XMakeParserBaselineTest::testParserRecoveryKeepsFollowingXMakeCallReachable |
| 经名字后缀的调用再取下标（`t.f(x)[i]`、`t[i](x)[j]`）| C:xmake-repo/packages/d/dbus/xmake.lua:64 | 合法 Lua：下标作用于调用结果 | 曾被解析成 `t.f` 加一条语句 `(x)[i]`，报 "expected '=' or call arguments"；已修复，61 种形状的探针 0 误报 | 🛠 | F:LuaInvalidExpressionStatementPsiTest::testACallThroughTheSuffixesOfANameIsOneCall |

## 二、xmake 域语法面

| 域面 | 样例 | 期望 | 实际 | 判定 | 证据 |
|---|---|---|---|---|---|
| `set_project`/`set_xmakever` 顶层 | P:p1-minimal/xmake.lua:2-3 | DESCRIPTION 域，无 issue | DESCRIPTION + Global | ✅ | T:XMakeDomainSurfaceTest::testDescriptionTopLevelStaysGlobalDescription |
| 六结构域 target/option/package/rule/task/toolchain + `_end` 配对 | P:p3-structural/xmake.lua:5-71（每域一段）| 域内=CONFIGURATION 且类型正确 | 六域全部正确投影，无 Unmatched | ✅ | T:XMakeDomainSurfaceTest::test*DomainProjectsConfigurationRegion |
| namespace 嵌套（`namespace("p3") > namespace("inner")`）| P:p3-structural/xmake.lua:73-85 | Namespace root 正确嵌套 | `DomainRoot.Namespace` 路径正确 | ✅ | T:XMakeDomainSurfaceTest::testNamespaceNestingProjectsNamespaceRoot + PsiDomainContextNamespaceRootTest |
| 配对错误诊断（`option_end()` 配 `target`、孤立 `namespace_end`）| PsiDomainContextQueryTest 内嵌 | "Unmatched" issue 且不掉当前域 | 正确报告且域保持 | ✅ | T:PsiDomainContextQueryTest |
| `_end` 缺失到 EOF（半截工程）| PsiDomainContextQueryTest::testEofKeepsConfigurationScopeOpenWithoutUnclosedIssue | EOF 不误报 unclosed | 正确 | ✅ | T:同上 |
| 域内 API（`set_kind`/`add_files`/`set_values`/`on_config`…）| P:p3-structural/xmake.lua 各域内 | 域内补全/可用性按域判定 | 六域内 API 可用性正确（详见 ide-behavior-matrix 补全行） | ✅ | T:ApiContextualAvailabilityTest + XMakeDomainSurfaceTest |
| 脚本块 on_load/on_config/on_build…（含 before_/after_ 变体）| P:p4-script-heavy/xmake.lua:9-77 | 块体=SCRIPT 域 | on_load/before_build/after_build/before_link/after_link/on_config 全部 SCRIPT | ✅ | T:XMakeDomainSurfaceTest::testScriptBlockBodyProjectsScriptDomain + testBeforeAndAfterScriptVariantsProjectScriptDomain |
| 描述域 vs 脚本域上下文差异 | P:p2-nested/src/app/xmake.lua:13-16（has_config 在描述域）vs P:p4-script-heavy/xmake.lua:9-12（hook 内） | 描述 API 不漏进 hook 体，脚本 API 不漏进顶层 | 双向隔离正确 | ✅ | T:XMakeCompletionEditorBehaviorTest::testUnsupportedMemberAccessStaysIsolated + XMakeApiCallValidationTest |
| `import` 相对/嵌套路径（`a.b.c`、前导点 `.`）| P:p4-script-heavy/xmake.lua:9-10,43-45（`.localhelper`）| 模块路径解析与绑定 | 路径解析正确（详见 ide-behavior-matrix import 行） | ✅ | T:PsiScriptImportCallParserTest |
| `import` 选项 alias/rootdir/anonymous/try/nocache | P:p4-script-heavy/xmake.lua:15-16,41-42,60-61,67-68 | 选项语义按 xmake 语义投影 | alias/rootdir/anonymous 绑定正确；try/nocache 不破坏解析 | ✅ | T:PsiScriptImportCallParserTest |
| `_super` 继承链 | P:p4-script-heavy/rules/myrule.lua:12-17 | 非匿名的继承导入把模块绑定为 `_super`，其函数并入作用域（`module.lua:544`、`:633`、`:664-666`） | 曾只并入函数、不绑定 `_super`，`_super.x` 无解析与补全；已修复，解析、补全、导航、类型都通 | 🛠 | F:ImportInheritedExposureTest、XMakeImportedBindingReferenceTest、XMakeUnresolvedSymbolDiagnosticAnalysisTest |
| `includes` 相对/通配 `src/*/xmake.lua`/子目录 | P:p2-nested/xmake.lua:6-8 | 引用解析到文件 | 单文件/目录引用解析正确 | ✅ | T:XMakeIncludeReferenceTest |
| `includes` 长括号字符串引用 range | P:p2-nested/xmake.lua（若改写为 `[[…]]` 形态）| range 精确覆盖路径内容 | 修复前 `[first.lua]`（越界 1 字符）；修复后按 opener/closer 界定，含首换行跳过 | 🛠 | F:XMakeIncludeReferenceRangeTest |
| `includes` 不支持形态（`@builtin`、绝对路径、通配、缺失文件）不误报引用 | XMakeIncludeReferenceTest::testMissingAndUnsupportedStaticPathsDoNotResolve | resolve=null 而非错误 | 正确 | ✅ | T:XMakeIncludeReferenceTest |
| `add_requires`/`add_requireconfs` 顶层 | P:p6-realistic/xmake.lua:8-10 | DESCRIPTION 域内置 API | 识别为描述域 API 调用 | ✅ | T:ApiContextualAvailabilityTest + P 沙箱复核 |
| `option` + `set_values`/`set_showmenu` + `has_config`/`is_config` | P:p2-nested/src/app/xmake.lua:4-9,17-19 + P:p6-realistic/xmake.lua:12-17,19-25 | 描述域 API 与条件分支正常解析 | 正常 | ✅ | T:ApiContextualAvailabilityTest + P 沙箱复核 |
| 六域内脚本钩子（package on_install/on_test、rule on_build_file、task on_run、toolchain on_check/on_load）| P:p3-structural/xmake.lua:27-40,43-49,52-58,62-70 | 域内脚本块=SCRIPT | 正确 | ✅ | T:XMakeDomainSurfaceTest + P 沙箱复核 |
| toolchain `set_toolset` 多工具 | P:p6-realistic/toolchains/armcc.lua:6-12 | DESCRIPTION 域内 API | 正常 | ✅ | P 沙箱复核 |
| 循环 includes（a↔b）| P:p5-malformed/p5-cycle/a/xmake.lua:7 + b/xmake.lua:5 | 引用解析不死循环、不崩溃 | 单元级：遍历按文件去重，用例钉的是通配够到自身文件，a↔b 互相包含没有单独的用例；沙箱复核 | ✅ | T:XMakeIncludeReferenceTest + T:DescriptionIncludesLoadsTest（够到自身） |
| 被错误域调用的 API（如 hook 内 `set_kind`）| XMakeApiCallValidationTest 系列 | 诊断误用（DOMAIN 警告），非解析错误 | 正确分级 | ✅ | T:XMakeApiCallValidationTest |

## 三、已知的结构性遗留（矩阵外的设计面）

| 面 | 现状 | 判定 | 证据 |
|---|---|---|---|
| 文件角色感知 | 角色模型已删除（`XMakeFileRole`、`XMakeExecutionContextDerivation` 不在），域解释器一律 DESCRIPTION 起步。fileType 只注册 `xmake.lua` 文件名，import 的 `.lua` 模块根本不进入分析——实际误报面比简报预期窄 | ⚠️ I-06 | `XMakePsiDomainInterpreter.kt:51-52`；`plugin.xml:92-94` 按不分大小写的文件名注册 |
| synthetic API 声明每次解析新建 PSI | 每次查找把被请求的那一条投成单条目的合成文件再解析（微投影）；同代两次查找"等价但不同 Psi"是契约测试钉死的故意设计 | ⚠️ I-05 | T:XMakeApiDeclarationServiceReloadTest::testSyntheticDeclarationsFromSameGenerationAreEquivalentButNotSamePsi |

## 覆盖统计

- Lua 语法面：**30 格** —— ✅ 25｜🛠 6（位运算优先级、空白 label、空白字段访问、未终止字符串、经后缀调用的下标、未闭合长括号）｜⚠️ 0｜⬜ 0（2026-12-06：未闭合长括号由 ⚠️ 改为 🛠）
- xmake 域面：**17 格** —— ✅ 14｜🛠 1（includes 长括号 range）｜⚠️ 2（结构性遗留 I-05/I-06 见上表第三区）｜⬜ 0
- 判定 "⬜ 未覆盖" 为 0；所有格子都有单元级或样例坐标级证据。
