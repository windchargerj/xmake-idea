# xmake-idea Git 历史重写审计报告

> **历史记录（旧线）。** 本文写于 Preview V3 及更早的线，提交号与判断属于旧线；新一轮审核从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。

| 项 | 值 |
|---|---|
| 报告日期 | 2026-10-10 |
| 仓库 | `E:\Projects\IdeaProjects\xmake-idea` |
| 当前检出 | 分支 `feature/xmake_lua_support/syntax-preview` @ `0a4be1a46`（feat(lang): add xmake.lua language support (preview)） |
| 材料来源 | 任务给定材料：①基线事实（引用指向／提交数／祖先关系）；②编译检查结论；③27 项已复核发现清单（含逐项复核记录 reviewNotes） |

**方法与边界**：本报告仅整理与转录上述给定材料，未新增任何调查；撰写过程中未独立执行任何命令，全部命令与输出均引自材料中的 evidence 与复核记录。27 项发现 `status` 均为 `verified`（复核者亲自复现成立），**不存在"未证实"级发现**；凡复核记录修正了原发现的哈希笔误或度量口径，正文一律按修正值呈现并显式标注"复核修正"（汇总见附录 A）。文中"工作量"为本报告按材料所述改动面给出的粗估（小≈单点修改或单命令；中≈需重排多个提交；大≈独立新工作），非材料原载。

**关键基线（引自给定基线事实）**：

- 分支指向：`feature/xmake_lua_support/main`=`4730bd441`、`…/rebuilt`=`f0eae1a03`、`…/rebuilt-on-dev`=`be8c366fc`、`…/syntax-preview`=`0a4be1a46`、`archive/rewrite-playbook-20261010`=`d45be19a9`；`backup/pre-rewrite-execution-20261010` 与 `archive/pre-rewrite-20261010` 均指向 `4730bd441`。
- 树一致性：rebuilt 树＝原 tip `4730bd441`（真）；syntax-preview 树＝rebuilt-on-dev 树（真）。
- 提交数：原始本地合计 463（preArchitecture 段 149＋迁移段 314）；rebuilt 256；rebuilt-on-dev 257。
- 祖先关系：dev(`77b209746`) 在 rebuilt-on-dev 中＝否；dev 在 syntax-preview 中＝是；修复提交 `be8c366fc` 在 rebuilt／main／syntax-preview 中均＝否。
- 编译检查：compileKotlin＋compileTestKotlin 通过（退出码 0，材料载明；本报告撰写过程未重跑）。

**发现清单构成**：history 12 项、progress 11 项、code 4 项，共 27 项；严重度 high 3／medium 13／low 11。

---

## 1. 结论摘要

1. **进度**：重写执行本体已完成——`feature/xmake_lua_support/rebuilt` 链 256 个提交、终树与原 tip `4730bd441` 逐字节一致（`git diff --stat` 空输出、退出码 0，两提交顶级 tree 同为 `a9ed7279`），可 PR 的 `syntax-preview`（squash 单提交 `0a4be1a46`）已产出，编译检查 compileKotlin＋compileTestKotlin 通过（退出码 0，材料载明）（验证记录见 §4.1 D1/D3/D4）。
2. **收尾缺口**：最后一步"落地 main（update-ref）"未做，`feature/xmake_lua_support/main` 仍停在 `4730bd441`；rebuilt-on-dev 上 4 个补丁级独有提交未回流 rebuilt/main；syntax-preview 落后 upstream/dev 2 个提交（§2 G9/G10，§4.2 U1/U2）。
3. **还能优化**：能，清单明确——rebuilt 链存在末行 `f0eae1a03` 405 文件兜底杂烩、计划行 241 无落点（256≠257）、antlr4 依赖在 6 个提交间横跳、四组"出生即撤销／整体重写"相邻对，自然度门禁 3/4/5 不达标且复核确认门禁 7 亦不达标（§2 G1–G7、G12）。
4. **真问题（代码／工作区）**：`.git/info/exclude` 把真实源码路径藏出版本控制（git status 完全不可见），其中含 FernFlower 反编译注释堆目录 `src/main/kotlin/io/xmake/project/workspace/` 与全注释、零调用的 `GeneralCommand.kt`；`XMakeInfo.kt` 双套 parse 行为已分叉且 `parseApis` 是零调用死代码；`XMakeInfoManager` 平台／目标刷新链路进程创建异常零捕获（§2 G11，§3 C1–C4）。
5. **资产风险**：工作区 `rewrite-playbook/` 不是可清理的遗留垃圾——它比封档分支 `archive/rewrite-playbook-20261010` 新，4 个文件存在真实内容差异（exec/merged 与最终 src 逐字节一致，归档分支里是旧变体），直接清理会丢失较新的执行证据（§4.2 U10）。

---

## 2. Git 历史还能怎么优化

逐条格式：发现／证据（引自材料 evidence 与复核记录）／建议（材料 nextStep）／复核状态。

### G1（高）rebuilt 末行 `f0eae1a03` 是兜底杂烩

- **发现**：rebuilt 链末行 `f0eae1a03`（完整 `f0eae1a0304fbeda1980a2b3196cecd09a092143`，标题 `fix(lua): lex levelled long strings`）以 fix 之名携带 405 文件／9128 行插入，而计划锚定的原始 tip `4730bd441` 同主题仅 14 文件／168 行，大量无归属内容被堆进最后一行。
- **证据**：`git show --stat f0eae1a03` → 405 files changed, 9128 insertions(+), 2535 deletions(-)；`git show --stat 4730bd441` → 14 files changed, 168 insertions(+), 57 deletions(-)。tip 内含：重加整个 vendored adaptor（`git diff --stat 2e0167f36 f0eae1a03 -- src/main/java/org/antlr` → 16 files, 1542 insertions，含 psi/Trees.java 243 行）；build.gradle.kts 依赖切换与 serialization 插件重加（`+id serialization`、`-antlr4-intellij-adaptor:0.1`、`+antlr4-runtime:4.13.2`、`+antlr.setSrcDirs`）；二进制资源 res/ 下 10 个 png/gif、gradle/wrapper/gradle-wrapper.jar（Bin 48461→48462）、description.html。门禁 `rewrite-playbook/20-naturalness.md:75`『最大提交 ≤~105 文件（原历史天花板）』被超约 3.9 倍（405/105）。
- **建议**（材料 nextStep）：拆分末行——vendor／依赖／serialization 归还 A 段对应行（用该行保留的原日期），资源刷新单列一行，『fix(lua): lex levelled long strings』只保留 lexer 修复本体。
- **复核状态**：已复核（verified）——复核记录"亲自复现全部证据，核心主张成立"；并补充：`git diff f0eae1a03 4730bd441 --stat` 为空（rebuilt 树与原 tip 逐字节一致），但系末行兜底堆 405 文件所致，与发现一致。复核修正：原始 evidence 中哈希误拼为 `f0ae1a03`（漏字母 e，不可解析），正文按正确值 `f0eae1a03` 呈现。

### G2（高）计划行 241（owner boundary guard suite）无任何落点提交

- **发现**：主表 `21-master-plan.tsv` 行 241（`test(lang): add owner boundary guard suite`，SYNTH 守卫套件）无任何落点提交——rebuilt 只有 256 个提交而主表 257 数据行；其后续行 242 的落点因此变成"新建＋对齐"混合提交。
- **证据**：`git show archive/rewrite-playbook-20261010:rewrite-playbook/21-master-plan.tsv` → 258 行＝1 表头＋257 数据行（row_seq 1..257 连续）；计划 subjects 与 `git log --reverse --format=%s feature/xmake_lua_support/rebuilt`（256 条）做 diff，唯一差异 `241d240`；更强证据：`git log --all --format="%H %s" | grep -iF "owner boundary guard suite"` 无任何命中（exit 1）——全仓库所有 ref 均无该落点提交。行 241：series I／mode M2／anchor c02466569，notes『SYNTH guard suite at c02466569-state; next tail row completes to Sep state; 16 delta recipes + 28d45292a delta source』。其原定新建文件由行 242 落点 `ac148fb2e`（2026-09-05）承载：`git show --name-status ac148fb2e` 为 1 个 A（src/test/kotlin/io/xmake/lang/intellij/xmake/api/IntellijXmakeApiBoundaryTest.kt，+176）＋14 个 M 的混合提交；`git log --diff-filter=A` 证实该测试文件的出生提交正是 `ac148fb2e`。
- **建议**（材料 nextStep）：补造 241 行落点（守卫套件以 c02466569 态出生、日期取该锚点保留值），并把 `ac148fb2e` 还原为纯对齐改动。
- **复核状态**：已复核（verified）——全部核心断言亲自复现成立。复核修正：证据中 `be8366fc` 为笔误，rebuilt-on-dev 第 257 个（最后）提交实际为 `be8c366fc`（`repaint editors when the runtime api catalog lands`，经 `git branch --contains` 仅存在于 rebuilt-on-dev）。复核附注：rebuilt 与 rebuilt-on-dev 无共同祖先（`git merge-base` exit 1），是两条独立合成链。

### G3（高）antlr4 依赖在 rebuilt 前 6 个提交与 tip 间反复横跳、vendored adaptor 删了又加

- **发现**：antlr4-intellij-adaptor 依赖在 seq1→seq6→tip 间反复横跳：16 个 vendored adaptor 文件 seq2 引入、seq6 删除、seq256（tip）重加，且翻转藏在主题完全无关的提交里。
- **证据**：`git log feature/xmake_lua_support/rebuilt -S antlr4-intellij-adaptor -- build.gradle.kts` 恰命中 6 提交：07b6a47c9（seq1，新建 build.gradle.kts 含 maven 依赖）→ b044524e5（seq2，换 antlr4-runtime 并 vendor：`-adaptor:0.1` `+antlr4-runtime:4.13.2` `+serialization`，同提交新增 16 个 vendored 文件＝15 个 java＋NOTICE.md）→ afbedaffb（seq3，标题『fix(test): stabilize IntelliJ 2026.1 Lang baseline』，换回 maven，stat 2 files changed 5 insertions 1 deletion：build.gradle.kts 1 行＋clion-debug 4 行）→ 64027fb91（seq4，标题『test: disable unrelated CLion sandbox plugins』，翻回 runtime 并加 2 行 disabledPlugins）→ 2f012986b（seq5，标题『feat(utils/info): add structured xmake API and policy parsers』，翻回 maven、删 serialization 行与 antlr.setSrcDirs 块）→ f0eae1a03（tip，全部重加）。seq6＝073dbce91『test(utils/info): cover structured xmake metadata parsing』删除全部 16 个 vendored 文件（`git log --diff-filter=D -- src/main/java/org/antlr` 仅此一提交；`git ls-tree 2e0167f36 -- src/main/java/org/antlr/intellij/adaptor` 为空）。seq3/4/5/6 的标题与正文（正文均为空）均未提及依赖翻转或 adaptor 删除。逐树核对依赖状态链：adaptor→runtime→adaptor→runtime→adaptor→(seq6 未动依赖行)→runtime(tip)。
- **建议**（材料 nextStep）：重排 A 段使 vendor 故事一次讲完——seq3/seq4/seq5 的依赖回摆与 seq6 的 adaptor 删除若非对应行必要内容应就地消除或并入相邻行；tip 重加部分随末行拆分归还 seq2 形态。
- **复核状态**：已复核（verified）——逐提交 diff 核验成立。复核修正两点：① tip 哈希为 `f0eae1a03`（原发现误写 `f0ae1a03`，不可解析）；② 『A 段前 6 行』措辞不严——`rewrite-playbook/04-series-plan.md` 中 series A 仅含 row1-4，row5/6 属 series B（但 rebuilt 分支前 6 个提交确为所列 6 哈希）；『六次翻转』严格说是 6 个 `-S` 命中提交（含 seq1 初始引入），依赖行实际来回摆动 5 次。

### G4（中）seq165→166 出生即撤销：单日寿命的中间形态

- **发现**：`ed1f2cb40`（2026-07-26 06:07:35 +0800，feat(lang): add lexical sandbox resolution source）新建 IntellijXmakeResolutionBoundaryTest.kt 时携带的测试段与 owner 清单，在紧邻的下一个提交 `c5b40d61f`（同日 11:49:11 +0800，feat(lang): fold environment binding point states）被整段删除——166 删除行 100% 来自 165 出生提交。
- **证据**：`git rev-list --parents -n 1 c5b40d61f` → 父提交即 `ed1f2cb40821670284b1ba2a21d2800c65d40299`；`git rev-list --count` 分别为 165/166；diff-tree 确认该文件在 `ed1f2cb40` 为新建（status A，+102 行），其版本第 38 行含 `fun testProjectBackedKnownnessStaysSeparateFromPureClassifiers`、`firstLevelOwners = setOf("identifier", "member")`；`git show c5b40d61f -- src/test/kotlin/io/xmake/lang/intellij/xmake/resolution/IntellijXmakeResolutionBoundaryTest.kt`：整段删除该测试函数并把 firstLevelOwners 缩为 `setOf("identifier")`，文件 102→38 行；HEAD 中该函数 grep 计数 0。
- **建议**（材料 nextStep）：165 行直接以 166 之后的形态出生（或合并两行），保留 166 的提交日期，消除单日寿命的中间形态。
- **复核状态**：已复核（verified）——核心断言全部亲自复现成立。复核修正：原报行级度量 47/47 未逐字复现，三种去重口径实得 49/49（含空行）、48/48（非空）、46/46（全 trim），±1~2 行属口径差；100% 成立的是反向口径（166 删除行 100% 源自 165 出生提交），"出生即撤销"实质正确。另 166 还删除了发现未提的 testResolutionTestsMirrorOwnerSubpackages 与两个 import（不与其声明矛盾）。

### G5（中）seq89→90 出生即删除：39 分钟寿命的读锁测试

- **发现**：`5cc348a40`（2026-06-11 00:06:48 +0800，fix(lang): enforce import lookup declaration read lock）向 VisibleSymbolResolverTest.kt 新增读锁测试，38 分 55 秒后的紧邻提交 `662e9ee88`（同日 00:45:43 +0800，refactor(lang): detach imported synthetic bindings）整体删除该测试并重指 synthetic 包导入。
- **证据**：`git rev-list --count 5cc348a40..662e9ee88` = 1（紧邻后继）；numstat +66/−2（`testImportedSyntheticSymbolUsesDeclarationWithinCallerReadAction`，位于 src/test/kotlin/io/xmake/lang/xmake/analysis/symbol/visible/resolution/VisibleSymbolResolverTest.kt）；`git show 662e9ee88 -- <该文件>`：该测试方法被整体删除，连同伴随的 testSyntheticSymbolProviderRequiresCallerReadAccess 一并删除；import 从 `io.xmake.lang.intellij.xmake.analysis.symbol.visible.xmake.synthetic.XMakeSyntheticSymbol` 改指 `io.xmake.lang.xmake.analysis.symbol.visible.synthetic.XMakeSyntheticSymbol`。
- **建议**（材料 nextStep）：该测试不应在 89 行出生——89 只保留与读锁修复同寿命的内容，或 89/90 合并为一行。
- **复核状态**：已复核（verified）——核心主张全部亲自复现成立（时间戳、紧邻关系、seq 编号、import 改指均逐字吻合）。复核修正：『约 60 行』若单指该方法则夸大（该方法 28 行，约 60 行对应两个被删测试方法合计 57 行）；原报行级度量 39/41 未按多口径复现（试得交集 45/38/46 等），属发现者工具的特定口径，不影响"89 新增的大量行在 90 被原样删除"的方向性结论。

### G6（中）seq222→223 相邻整体重写：引入 facts 间接层

- **发现**：`7dba6deea`（2026-08-10 06:26:31 +0800，refactor(lang): model contextual runtime catalog knowledge）新建 ContextualRuntimeApiCatalogKnowledge.kt（+138）与测试（+181），投影逻辑直接消费 `RuntimeApiCatalogCandidates`；32 分 13 秒后 `77d777457`（同日 06:58:44 +0800，refactor(lang): structure runtime catalog context evidence）引入新类型 `RuntimeApiCandidateContextFacts`（新文件 +96）并重写投影主体——`project`／`projectReady`／`projectDescription` 三签名全部改型（分别在该版本行 31-32／43-44／63-64）。
- **证据**：`git rev-parse 77d777457^` → `7dba6deea4a9fe56130a2894295dc3447e54bdb6`（直接父子）；行级度量（复核实测）：主文件 222 新增被 223 删除交集 47/47（100% 改写）、测试 65/65（100% 改写）。
- **建议**（材料 nextStep）：222 直接以 facts 间接层形态出生，或 222/223 合并为一行（保留 223 日期）。
- **复核状态**：已复核（verified）——定性结论成立。复核修正：哈希 `77d77d457` 为笔误（仓库中不存在该提交），正确为 `77d777457`；原报行级度量 58/58 与 45/45 与实测不符（尝试 -w、忽略空行、非去重、patience/histogram/minimal 等口径均无法得出 58 或 45），按复核实测修正为 47/47 与 65/65，但『223 删除的行 100% 来自 222 刚新增』成立，"相邻整体重写"的实质判断不受影响。

### G7（中）seq254→255 相邻整体重写：硬编码集合换枚举驱动

- **发现**：`84d80df17`（2026-09-08 15:38:29 +0800，fix(xmake): model runtime root fallback APIs）把 CrossDomainVisibleInterfaces.kt 改写为含六个接口名硬编码集合 `RUNTIME_VISIBLE_ROOT_FALLBACK_INTERFACES` 的实现（注释引用 docs/plans/2026-06-15-xmake-global-api-availability.md）；51 分 30 秒后 `2e0167f36`（同日 16:29:59 +0800，refactor(xmake): derive api availability from runtime registrations）删除该集合与文档引用，改为 `when(registration)` 枚举驱动（`DescriptionApiRegistration` 五分支）。
- **证据**：`git rev-list --reverse 2e0167f36 | sed -n '254p;255p'` 恰为两哈希，`%P` 显示 `2e0167f36` 的父提交即 `84d80df17`；`git show 84d80df17 -- src/main/kotlin/io/xmake/lang/xmake/analysis/context/CrossDomainVisibleInterfaces.kt`：文件整体改写（XMakeApiAvailabilityRules→CrossDomainVisibleInterfaces，包由 api.availability 移至 analysis.context），新增恰好六个接口名（includes/set_xmakever/add_moduledirs/add_platformdirs/add_plugindirs/add_toolchaindirs）；行级度量 254 新增被 255 删除交集 19/23 精确成立（正是集合声明、六个接口名行、调用行及文档引用注释）；当前 HEAD 上该文件仍是枚举驱动形态（grep RUNTIME_VISIBLE_ROOT_FALLBACK 为 0 处）。
- **建议**（材料 nextStep）：254 行只落与 255 同寿命的部分（如根回退 API 的可用性建模本身），注册驱动形态留给 255；或两行合并。
- **复核状态**：已复核（verified）——全部证据亲自复现成立。复核附注：两提交位于 rebuilt 分支可达历史，不在当前 HEAD（syntax-preview 已 squash）；255 还删除了 254 之前已存在的 BUILTIN_FUNCTION_INTERFACES 硬编码集合（原发现未提及，不构成矛盾）。

### G8（中）rebuilt-on-dev 是与 dev 无关的独立嫁接历史（基线"祖先异常"的成因）

- **发现**：`feature/xmake_lua_support/rebuilt-on-dev` 与 dev 历史完全无关（非 rebase 产物），而是"dev 内容＋重建链"的独立嫁接历史：根提交 `41ec01243`（主表 row 1 主题 `build(antlr): finalize Lua grammar layout and adapt editor/parser consumers`），其树＝dev(`77b209746`) 树＋21 个文件（16 新增 A＋5 修改 M，+1521/−224），含 Lua 语法支持核心文件（LuaParserDefinition、LuaParserATNSimulator、LuaASTFactory、LuaParserAdaptor、LuaParserErrorStrategy、LuaSyntaxHighlighter、LuaFormattingBlock 等 16 个新增＋4 个测试文件）。这解释了基线事实中"dev_77b209746 在 rebuiltOnDev 中＝否、dev 在 syntaxPreview 中＝是"的表面异常。
- **证据**：`git merge-base 77b209746 feature/xmake_lua_support/rebuilt-on-dev` → 空输出（exit 1）；`git rev-list --max-parents=0 rebuilt-on-dev` → `41ec01243cebf119173d3f7cb3266f54f72a570d`（`rev-list --parents -n 1` 确认无父、真根提交）；`git diff --stat 77b209746 41ec01243` → 21 files changed, 1521 insertions(+), 224 deletions(-)；`git diff --name-status` → 16 A＋5 M（build.gradle.kts、utils/execute/CommandEx.kt、utils/extension/ToolkitHostCapabilities.kt、utils/info/XMakeInfo.kt、utils/info/XMakeInfoManager.kt）；`git merge-base --is-ancestor` 验证 77b209746 是 syntax-preview 祖先、不是 rebuilt-on-dev 祖先；rebuilt-on-dev 共 257 提交，根 41ec01243，tip be8c366fc。
- **建议**（材料 nextStep）：不再对 rebuilt-on-dev 做 rebase；以 syntax-preview 模式（squash 到 dev tip）为唯一可合并形态，rebuilt-on-dev 降级为过程存档。
- **复核状态**：已复核（verified）——核心论断成立。复核修正：原证据漏掉 224 deletions，且"树＝dev 树＋21 纯新增文件"表述不准（实为 16 新增＋5 个既有文件修改）；另注：『主表 row 1』是对发现者先前分析产物的外部引用，本会话无法核验该表本身，但根提交主题与引用前缀逐字一致。

### G9（中）落后量澄清：rebuilt-on-dev 无需也无法 rebase 追平，真实落后是 upstream/dev 2 个提交

- **发现**：rebuilt-on-dev 无需、也无法用 rebase 追平 dev（与 dev 无共同祖先，rebase 无锚点）；追平已由 syntax-preview 以"squash 单提交"方式完成。真实落后量：dev 基点 `77b209746` 落后 upstream/dev 共 2 个提交，syntax-preview 同样落后这 2 个。
- **证据**：`git rev-list --count 77b209746..upstream/dev` → 2；`git log --oneline -3 upstream/dev` → `01a8526b1`（Merge pull request #149 from MartinDew/split/debug-driver）、`36c73c869`（feat(clion): native in-process GDB/LLDB debug driver with a DAP opt-in）、`77b209746`；`git rev-list --count 77b209746..feature/xmake_lua_support/syntax-preview` → 1；`git rev-parse feature/xmake_lua_support/syntax-preview^` → `77b209746`；`git merge-base 77b209746 upstream/dev` = `77b209746` 且 `rev-list --count upstream/dev..77b209746` = 0（严格祖先，"落后 2 个"语义成立）；`git merge-base rebuilt-on-dev upstream/dev` exit 1（无共同祖先），两链根提交不同（41ec01243… vs 95c9ae6d1…）。
- **建议**（材料 nextStep）：PR 前将 syntax-preview rebase 到 upstream/dev（`01a8526b1`），一次性吸收 debug driver 两提交（git 语义可行，两者有共同祖先 77b209746）。
- **复核状态**：已复核（verified）——全部证据亲自复现，一致成立。

### G10（中）rebuilt-on-dev 4 个补丁级独有提交未回流 rebuilt/main

- **发现**：rebuilt-on-dev 相对 rebuilt 有 4 个补丁级独有提交（patch-id 口径）：嫁接根 `41ec01243`、`53c3fd73da`（feat(utils/info): add structured xmake API and policy parsers）、`b3987389b`（fix(lua): lex levelled long strings）、`be8c366fc`（fix(lang): repaint editors when the runtime api catalog lands）；净效果 79 文件 +2848/−1546（含 IdentifierHighlightQueryTest 追加的 74 行回归测试）。这些内容在 rebuilt（＝原树）与 main（＝`4730bd441`）中均不存在。
- **证据**：`git cherry feature/xmake_lua_support/rebuilt feature/xmake_lua_support/rebuilt-on-dev | grep '^+'` → 恰 4 条；`git diff 4730bd441 feature/xmake_lua_support/syntax-preview --stat | tail` → 79 files changed, 2848 insertions(+), 1546 deletions(-)；`git rev-parse feature/xmake_lua_support/main` → `4730bd441`；树哈希 rebuilt==main（`a9ed7279`）、rebuilt-on-dev==syntax-preview（`b0af2d8a`），且 diff(rebuilt, rebuilt-on-dev) 的 stat 与 diff(4730bd441, syntax-preview) 完全相同；`be8c366fc` 的 patch-id 也不在 main 链全部 980 个提交中；三个非根提交对 main/rebuilt 的 `merge-base --is-ancestor` 均退出码 1（非祖先）。
- **建议**（材料 nextStep）：将 `53c3fd73da`、`b3987389b`、`be8c366fc` cherry-pick 到 rebuilt 链或并入 syntax-preview 的定稿提交，再决定 main 落地。
- **复核状态**：已复核（verified）——全部证据亲自复现成立。复核细化（不推翻发现）：4 个差异提交中仅 `be8c366fc` 为全新主题，其余 3 个在 rebuilt 链有同主题对应提交（`f0eae1a03`、`2f012986b`、`07b6a47c9`），patch-id 漂移源于 rebuilt-on-dev 以 dev 内容为基底重放（两链终树差 79 文件属基底差异）；`IdentifierHighlightQueryTest.kt` 文件本身已在 main/rebuilt 存在（120 行），未回流的是 `be8c366fc` 追加的 74 行；`b3987389b` 虽名为 lexer 修复，其自身 diff 达 406 文件 +9283/−2551（含 gradle-wrapper.jar 等二进制单字节变更）。

### G11（中）`.git/info/exclude` 把 src/main 真实路径藏出版本控制，git status 完全不可见

- **发现**：`.git/info/exclude` 在本地把 src/main 下真实源码路径排除在版本控制之外，工作区实际内容与所有分支不一致，而 git status（含任务基线给出的"未跟踪仅 .zcodeignore/rewrite-playbook"）完全看不到这些文件。
- **证据**：`.git/info/exclude:12`=`/src/main/kotlin/io/xmake/actions/TestAction.kt`、`:13`=`/src/main/kotlin/io/xmake/utils/execute/GeneralCommand.kt`、`:15`=`/src/main/kotlin/io/xmake/project/workspace`（复核补充：`:14` 还有 `/src/main/gen/`，同属 src/main）；`git status --porcelain --ignored=matching src/` → `!! src/main/gen/`、`!! src/main/kotlin/io/xmake/project/workspace/`、`!! src/main/kotlin/io/xmake/utils/execute/GeneralCommand.kt`；不带 `--ignored` 的 `git status --porcelain src/` 为空；遍历全部 345 个 refs（本地＋远程）执行 `git ls-tree -r --name-only <ref> -- <三路径>` 命中 0（含原 tip `4730bd441` 与 master）；更严格的全历史检查：`git log --all --oneline -- <路径>` 对三路径输出全空——全仓提交历史从未包含过这些文件。
- **建议**（材料 nextStep）：决定这三个本地路径是删除（死产物）还是转正提交，并把 src/main 相关条目从 `.git/info/exclude` 移除，使 git status 恢复真实。
- **复核状态**：已复核（verified）——核心证据全部复现成立，且复核用了比原发现更严格的全历史检验。复核修正：①『真实源码路径』措辞偏强——TestAction.kt 在工作区根本不存在（ls 报 No such file），仅为一条死排除规则；② GeneralCommand.kt 与 workspace/ 虽存在，但 git grep 在全部已跟踪代码中对其符号零引用（更接近孤立/死产物，恰好支撑"删除还是转正"的判断题）。

### G12（低）自然度门禁 3/4/5 未达标；复核修正后门禁 7 亦不达标

- **发现**：执行结果未达方案自身自然度门禁 3/4/5——feat 前缀占比 62.9%（门禁 ≤~55%）、test 8.6%（≥~9%）、最长同前缀连跑 feat 13（seq117-129）与 refactor 9（seq202-210）（门禁 ≤8）、seq1 171 文件与 seq256 405 文件（门禁 ≤~105）；G6（refactor/cleanup 必含 M/D）通过。复核修正后：门禁 7 亦不达标（实测最长零 test 走廊 85 行 > ~20）。
- **证据**：对 rebuilt 256 个 subject 实跑 `rewrite-playbook/20-naturalness.md` §5 清单：前缀统计 feat=161/256=62.9%、test=22/256=8.6%、refactor=58/256=22.7%（达标，与发现未列其违规一致）；Python groupby 连跑实测 feat seq59-70(12)／seq104-113(10)／seq117-129(13)／seq144-154(11)／seq165-173(9)、refactor seq202-210(9)；逐提交解析 name-status，全分支仅两个 >105 文件：seq1=`07b6a47c9` 171 files、seq256=`f0eae1a03` 405 files（第三大仅 95）；G6：59 个 refactor/cleanup 提交逐一检查 M/D hunk，0 违例；门禁 7（`20-naturalness.md:77` 字面为『零 test 段 ≤~20 行』）实测最长零 test 走廊 85 行（seq104-188），另 44（seq59-102）、39（seq199-237）。seq1 超标为方案 row 1『final grammar dir+pkg from day one』（`rewrite-playbook/04-series-plan.md:9`）的设计产物，与门禁自相矛盾。
- **建议**（材料 nextStep）：按现状修订门禁阈值并备案（seq1 属设计取舍），或在拆分末行、合并部分相邻 feat 行时顺带缓解；不建议为达标而改写主题。
- **复核状态**：已复核（verified）——逐项复现，核心声明全部成立（首轮脚本报 G6 全违例系复核脚本自身 `@P` 哨兵解析 bug，修正后确认 0 违例）。复核修正：原发现称 G7（最长 test 连跑 4≤20）通过，但规格字面为『零 test 段 ≤~20 行』而非 test 连跑长度，按正确口径 G7 实际不通过——执行结果比原发现陈述的更不达标（『最长 test 连跑=4』数字本身正确但规格无此标准）。复核另注明：`05-verification-gates.md` 为另一套 Tier 体系、无 G6/G7 编号，本发现的编号即 §5 复检清单第 6/7 条（清单共 11 条，`20-naturalness.md:69-81`）。

### G13（低）两个 fold 主题触发方案自身黑话门禁，与"黑话 0"不变式冲突

- **发现**：两个主题使用动词 fold 触发方案自身黑话门禁（grep 命中 4 行），与不变式『自然度复检 11 条全绿（迁移词 0、黑话 0…）』（`rewrite-playbook/00-OVERVIEW.md:47`）冲突。
- **证据**：`git log --format=%s feature/xmake_lua_support/rebuilt | grep -cE 'W3|pre-Sep|wave|SYNTH|REWRITE|KEEP|fold'` = 4（门禁定义 `rewrite-playbook/20-naturalness.md:72`）；命中：seq125=`373b832b0`『feat(lang): fold environment mutation effects』、seq166=`c5b40d61f`『feat(lang): fold environment binding point states』（fold 系 playbook 账目行话，见 `00-OVERVIEW.md:25`『57 折叠类』、`19-purity-surgery.md:43`『母行折叠』、`21-master-plan.tsv` prov 列 `unfold(v2 after N)`）；seq193=`7c1a415ff`／seq194=`0e3b194a3` 的 folding 为 IDE 代码折叠功能（XMakeLuaFoldingBuilder.kt/Test），属合法域词。另 G1（迁移词）在 rebuilt 上唯一命中 seq21『cleanup(parser): remove legacy xmake.lua file-type parser』，系 remove 的子串误匹配，属门禁允许的基线删除行（`20-naturalness.md:71`『remove 仅限 row 19 类基线删除』），非迁移词残留。
- **建议**（材料 nextStep）：将 seq125/166 主题改为域内动词（如 combine/merge ... states）；folding 两行属门禁正则过宽，可在清单中加词边界豁免而非改题。
- **复核状态**：已复核（verified）——亲自复现全部成立。复核附注：rebuilt-on-dev 分支同样命中 4，问题不限于单分支；原证据中裸引用 `rebuilt` 不可解析，须用全名 `feature/xmake_lua_support/rebuilt`；发现的 seq 编号体系为重建后历史从旧到新序号，与 `17-seq-index.tsv`（原始历史）不同体系，换算验证吻合。

### G14（低）"257 行历史"账目：rebuilt 实际 256 提交，行级一比一未严格满足（缺行 241）

- **发现**：『257 行历史』部分完成——rebuilt 链实际 256 提交，比主表 257 数据行少 1 行（缺行 241）；其测试文件内容未丢失（链上 3 个提交触达 `*LuaGrammarOwnerBoundaryTest.kt`），但行级一比一未严格满足。
- **证据**：主表 258 物理行＝1 表头＋257 数据行（row_seq 1..257 连续无缺重）；计划 subjects 与 rebuilt 256 条 subject 的 diff 唯一差异 `241d240`；rebuilt 为线性链无 merge（first-parent 计数同为 256）；`git log --oneline feature/xmake_lua_support/rebuilt -- '*LuaGrammarOwnerBoundaryTest.kt'` → `07b6a47c9`／`073dbce91`／`f0eae1a03` 共 3 个提交；主表 row 241 mode=I、notes 标注 SYNTH guard suite，row 242 mode=SEP『first tail row』承接其后，支持该行为合成行的定性。
- **建议**（材料 nextStep）：如需严格行级账目，在 rebuilt 链补一行该测试的独立提交；否则在 provenance 记录中注明 256=257−1 的合并事实。
- **复核状态**：已复核（verified）——三条证据全部亲自复现成立；severity=low 定性合理。（注：分支短名 `rebuilt` 不可解析，须用全名 `feature/xmake_lua_support/rebuilt`。）

### G15（低）provenance 归档部分完成：侧分支路径已满足，附注 tag 与重写链同义 tag 未做

- **发现**：provenance 归档（OVERVIEW 执行路径 10-E 步骤）部分完成——已用"侧分支单提交"路径满足（`archive/rewrite-playbook-20261010` 含 playbook 全部内容与执行日志）；未做的部分：无附注（annotated）provenance tag，且 10 号登记的 3 个范围内 tag 封档保留但未在重写链上重打同义 tag（无 `lang/rewritten-*`）。
- **证据**：`git rev-list --count archive/rewrite-playbook-20261010` → 1（`d45be19a9`『docs: archive rewrite playbook (provenance for the rebuilt history)』）；`git ls-tree -r` 列出 exec/logs/ 下 run1.out–run6.out、rows.log、conflicts.log、deadskip.log、desync.log、empty-rows.log、idxerr.log、pendingdrift.log，另有 exec/pending/ 源码快照；`git for-each-ref refs/tags/` 全部 13 个 tag objecttype 均为 commit、peels 为空（无任何 annotated tag）；`git cat-file -t lang/final-architecture-parent` → commit（轻量 tag）；`git tag -l 'lang/rewritten-*'` 为空。登记出处：`rewrite-playbook/10-blindspot-register.md:9`（范围内 tag 3 个轻量级：lang/final-architecture-start→5803dfe5 前一提交、lang/final-architecture-parent→5803dfe5、lang/preview-4730bd44→HEAD）与 `:36`（归档路径『附注 tag（annotated tag message）或侧分支单提交归档』）。
- **建议**（材料 nextStep）：如需 tag 级 provenance，补打一个指向 `d45be19a9` 的附注 tag；重写链同义 tag 视语义续存需求决定。
- **复核状态**：已复核（verified）——全部证据亲自复现成立。复核修正：原证据写 run1-3.out 少报了 3 个（实为 run1-6；原发现带"等"字，核心断言不变）。"部分完成（以侧分支路径满足归档要求，未走附注 tag 路径）"的定性经复核确认准确。

---

## 3. 悬而未决的代码问题

逐条格式：发现／证据／严重度／复核状态。（各项的处理建议统一收入 §5 P2。）

### C1（中）`src/main/kotlin/io/xmake/project/workspace/` 整体为注释态死文件，且被版本控制隐藏

- **发现**：该目录下两个文件整体处于注释状态（死文件）：`XMakeWorkspace.kt` 是 FernFlower 反编译注释堆，`XMakeWorkspaceProvider.kt` 除 package 外整文件皆注释；目录被 `.git/info/exclude:15` 隐藏，git status 不可见。
- **证据**：`XMakeWorkspace.kt` 第 1 行 package 声明是唯一有效代码，第 3 行 `/*` 起至第 299 行 `}*/` 全部为块注释拼接；第 199 行起自署 "Source code recreated from a .class file by IntelliJ IDEA (powered by FernFlower decompiler)"；TODO("Not yet implemented") 位于 44/48/54/59/63/68 行且全部在注释内；含 `$$$reportNull$$$0`、`var10000`、`var7` 等反编译痕迹。`XMakeWorkspaceProvider.kt` 第 3 行 `/*` 至第 18 行 `*/` 全注释（第 19 行为文件末尾空行）。`git check-ignore -v` 退出码 0（命中 `.git/info/exclude:15`）；`git ls-files src/main/kotlin/io/xmake/project/workspace/` 输出为空；`git status --short` 对该目录无输出（`--ignored` 显示 `!!`）；grep 全 src/（排除目录自身）无任何代码引用 XMakeWorkspaceProvider 或 workspace.XMakeWorkspace。两文件在磁盘上实际存在（9984／439 字节）。
- **严重度**：medium
- **复核状态**：已复核（verified）——独立复现全部成立。复核修正：原发现写 Provider 注释"第 3-19 行"有一行之差（实为 3-18 行），不影响实质。

### C2（中）`XMakeInfo.kt` 双套 parse 行为已分叉，实例版 `parseApis` 是零调用死代码

- **发现**：parse 函数整套双份（实例方法＋companion 静态方法），两套都在被调用且行为已分叉，实例版 `parseApis` 是零调用死代码。
- **证据**：`src/main/kotlin/io/xmake/utils/info/XMakeInfo.kt:47-171` 实例版（parseArchitectures:47、parseBuildModes:71、parsePlatforms:87、parseTargets:103、parseToolchains:119、parseApis:155、parsePolicies:164）；companion object 声明于 172 行，静态版 176-285（5 个共有函数双份；companion 版无 parseApis/parsePolicies）。双 Json 实例：45 行（类成员）与 174 行（companion 成员）各自 `private val json = Json { ignoreUnknownKeys = true }`。行为分叉：parseArchitectures 失败实例版走 Log.error（66 行）vs companion 版走 Log.warn（196 行）；parseBuildModes error(82) vs warn(213)、parsePlatforms error(98) vs warn(230)。调用方分裂：实例版仅 `XMakeInfoManager.kt:90`（parseTargets）与 `179-182`（parseArchitectures/parseBuildModes/parsePlatforms/parseToolchains）；静态版由 `src/main/kotlin/io/xmake/project/profile/XMakeBuildProfileOptions.kt:43-46` 与 `src/main/kotlin/io/xmake/project/target/XMakeBuildTargetDiscovery.kt:33` 经 `XMakeInfo.` 类名前缀调用。`parseApis` 死代码：`grep -rn 'parseApis' src --include=*.kt` 全 src 唯一出现即声明行 `XMakeInfo.kt:155`（过滤 `fun parse` 后零命中，grep 退出码 1）；XMakeInfoManager 的 apis 解析实际走 `decodeXMakeApisCatalogPayload`（437 行起），不经 parseApis。
- **严重度**：medium
- **复核状态**：已复核（verified）——逐项亲验通过（在 HEAD `0a4be1a46` 干净工作区复现，四个涉及文件 `git status --porcelain` 零输出）。复核补充：实例版 parseApis(157 行) 用的是全局默认 Json 而非第 45 行的实例 json 字段；实例版 parsePolicies 仍有 14 处测试调用（PolicyValueSchemaTest.kt 12 处、XMakeInfoTest.kt 2 处）——统一实现时须保留该入口并同步 Log 级别差异（error vs warn 是现存行为分叉点）的取舍。

### C3（中）`XMakeInfoManager` 平台/目标刷新链路错误处理不对称（复核已修正"连带取消"机制描述）

- **发现**：apis/policies 链路有类型化失败捕获与世代守卫，platforms/targets 链路的进程创建异常零捕获，失败时不通知、不留失败状态。原发现另称"四个刷新共享一个 coroutineScope，任一抛异常会连带取消其余三个并跳过通知"——复核证明该机制描述**不成立**：真正的刷新工作运行在服务级 scope 的四个独立顶层协程中（该 scope 为 supervisor scope，忽略子协程失败），一个刷新失败不会取消其余三个；真正存在连带取消的是 `refreshPlatforms` 内层 coroutineScope 的四个 platformKeys 之间。
- **证据**：`src/main/kotlin/io/xmake/utils/info/XMakeInfoManager.kt:317-348`（runXMakeCatalogCommand 对 createProcess `:328-334`／runProcess `:335-342` 双层 try/catch，返回 Failure(PROCESS_CREATION)／Failure(PROCESS_OUTPUT)）对比 `:285-293`（runXMakeShow 在 `:292` 裸调 `cmd.createProcess(toolkit)` 无任何捕获；createProcess 确可抛异常——`CommandEx.kt:45/:68` 的 `toProcessBuilder().start()` 抛 IOException、`:84` requireWslDistribution、`:89` SSH 扩展）；`:62-72` refreshXMakeData 在共享 coroutineScope 内并发四个刷新，`:74-84`／`:86-93` refreshPlatforms/refreshTargets 无兜底，异常穿透后 `:82`/`:91` 的 notifyUpdated 不执行；世代守卫 `:193-199` 与 XMakeCatalogRefreshState 失败记录 `:225-239` 仅存在于 apis/policies；`refreshPlatforms` 内层 coroutineScope `:77-81` 四个 platformKeys 的 launch 之间一个 key 失败会取消其余三个 key 并跳过 `:82` notifyUpdated。共享 scope 内四个子协程只执行 refreshPlatforms(toolkit) 等非挂起调用并立即向服务级 scope（`:45` 构造注入）再 launch 即返回；IntelliJ 平台服务注入 scope 为 supervisor scope（官方 coroutine-scopes 文档：'All scopes presented on the diagram are supervisor scopes — they ignore the failures of their children'）。
- **严重度**：medium
- **复核状态**：已复核（verified）——双层捕获对比、不对称、notifyUpdated 跳过等核心结论属实，evidence 引用的全部行号准确；但"连带取消其余三个刷新"的机制描述错误，已被复核否定。据此，材料 nextStep 中"让 runXMakeShow 复用 runXMakeCatalogCommand 的失败封装"仍有效，"把平台/目标刷新移出共享 coroutineScope"针对的是不存在的耦合，不再采纳；"内层四 key 连带取消"为复核新确认的真实模式（与发现描述的失败模式相同，范围是四个 key 而非四个刷新）。

### C4（低）`GeneralCommand.kt` 全仓库零调用、整体处于注释态，且被版本控制隐藏

- **发现**：`GeneralCommand.kt`（297 行 WSL/SSH 命令原型：runCommandLocally/runCommandInWsl/runCommandOverSsh/runProbeXmakeLocCommand/runBuild）全仓库零调用且被 `.git/info/exclude` 从版本控制隐藏，属不可见死代码。复核进一步发现：全部函数定义包裹在块注释内（`:3` 起 `/*`、`:297` 为 `*/`），Kotlin 编译器根本不编译它们——是注释掉的实验性代码（含 `when(1)` 硬编码分支选择与 println 调试输出，明显为执行方式原型实验）。
- **证据**：`src/main/kotlin/io/xmake/utils/execute/GeneralCommand.kt:19` runCommandLocally、`:60` runCommandInWsl、`:121` runCommandOverSsh、`:173` runProbeXmakeLocCommand、`:283` runBuild（`wc -l` 确认 297 行）；`grep -rnE '\b(runCommandLocally|runCommandInWsl|runCommandOverSsh|runProbeXmakeLocCommand|runBuild)\b' src/main src/test --include=*.kt | grep -v GeneralCommand.kt` 零命中（grep 退出码 1）；`.git/info/exclude:13` 使其不出现在 git status（`git status --porcelain src/main/kotlin/io/xmake/utils/execute/` 无输出）；`git ls-files` 该目录仅 CommandEx.kt、Instruction.kt、Sync.kt；`git log --all --oneline -- <path>` 无任何输出（全历史零提交）。
- **严重度**：low
- **复核状态**：已复核（verified）——全部证据亲自复现成立；"全注释、编译器不编译"这一更彻底的细节由复核补充，使原定性"零调用的死代码"进一步坐实。

---

## 4. 进度地图

### 4.1 已完成（含验证方式）

| # | 事项 | 验证方式（引自材料；本报告撰写过程未重跑） | 材料出处 |
|---|---|---|---|
| D1 | 重写执行本体＋交付不变式 1"终树与 4730bd441 逐字节一致" | `git diff --stat 4730bd441 feature/xmake_lua_support/rebuilt` 空输出、退出码 0；`git diff --quiet` 退出码 0；两提交顶级 tree 同为 `a9ed72799ffc49d433eaeab1da1ecb8e7915723f` | 基线事实"rebuilt树等于原TIP_4730bd441: true"；发现「整体进度」「不变式 1」及复核 |
| D2 | 不变式 6 日期项：author 日期单调 0 违例 | `git log --reverse --format=%at feature/xmake_lua_support/rebuilt` 经 awk 校验 → monotonic violations: 0 of 255（255 为相邻比较对数，256 提交→255 对） | 发现「不变式 1＋日期」及复核 |
| D3 | syntax-preview 可 PR 形态：squash 单提交 `0a4be1a46`，父为 `77b209746`；树与 rebuilt-on-dev 相同（`b0af2d8a`） | `git rev-list --count 77b209746..feature/xmake_lua_support/syntax-preview` → 1；`git rev-parse feature/xmake_lua_support/syntax-preview^` → `77b209746`；树哈希比对 | 发现「整体进度」「rebuilt-on-dev 追平」「未回流」及复核 |
| D4 | 编译检查：compileKotlin＋compileTestKotlin 通过 | 材料载明"退出码 0"；本报告撰写过程未重跑 | 给定材料"编译检查" |
| D5 | 备份三件套齐全 | `ls -la ../xmake-idea-pre-rewrite-20261010.bundle` → 13665092 字节 Oct 8 20:07；`git bundle verify` → "The bundle records a complete history."（sha1，534 refs）；`backup/pre-rewrite-execution-20261010` 与 `archive/pre-rewrite-20261010` 均指向 `4730bd441`；`../xmake-idea-pre-rewrite-20260110.bundle` 不存在（任务描述 20260110 系日期笔误，正确文件名为 20261010） | 发现「备份三件套」及复核 |
| D6 | 上游零改写：upstream/dev 正常演进至 `01a8526b1` | `git reflog show upstream/dev` 最近 20 次引用更新全部为 fetch fast-forward，无 forced update；`git merge-base --is-ancestor 77b209746 01a8526b1` 通过 | 发现「上游零改写与主表数据」及复核 |
| D7 | 主表数据：`21-master-plan.tsv` 258 物理行＝1 表头＋257 数据行，row_seq 1..257 连续无缺重；与 OVERVIEW"257 行"一致 | 逐行统计与首列唯一值校验（10 列表头 row_seq/series/subject/mode/anchor/anchor_oseq/source_hashes/delta_paths/provenance/notes）。复核修正：物理行序即 row_seq 严格递增（逆序对检测 0，`sort -c -n` 直接通过），原发现"读前需 sort"的前提与事实相反（该操作无害）；归档内 `exec/master.sorted.tsv` 为另一执行辅助产物，非本表 | 发现「上游零改写与主表数据」及复核 |
| D8 | provenance 归档（部分完成，缺口见 U8）：侧分支单提交路径已满足 | `git rev-list --count archive/rewrite-playbook-20261010` → 1（`d45be19a9`），含 playbook 全部内容与 exec/logs/run1.out–run6.out 等执行日志及 exec/pending/ 快照 | 发现「provenance 归档」及复核 |
| D9 | 自然度门禁 G6 通过：59 个 refactor/cleanup 提交全含 M/D，0 违例 | 逐提交检查 M/D hunk（复核首轮误报系脚本自身 bug，修正后确认 0 违例） | 发现「门禁 3/4/5」及复核 |
| D10 | 计划行 241 的测试内容未丢失 | `git log --oneline feature/xmake_lua_support/rebuilt -- '*LuaGrammarOwnerBoundaryTest.kt'` → 3 个触达提交（`07b6a47c9`/`073dbce91`/`f0eae1a03`）；IntellijXmakeApiBoundaryTest.kt 已随行 242 落点 `ac148fb2e` 出生（+176） | 发现「257 行历史」「行 241 无落点」及复核 |
| D11 | IdentifierHighlightQueryTest 回归基线已备 | 该文件在 `4730bd441` 已存在（120 行，blob `68bbdf8cf`），syntax-preview 上追加 74 行 → 194 行（复核修正："新增 74 行"应表述为"既有文件上纯追加 74 行"，非新增文件） | 发现「lexer 级 API 着色增强」及复核 |

### 4.2 未做或推迟（含原因）

| # | 事项 | 原因 | 材料出处 |
|---|---|---|---|
| U1 | 落地 main（update-ref）：`feature/xmake_lua_support/main` 仍停在 `4730bd441`，未指向重建链 | 落地顺序未定（cherry-pick 回 rebuilt 链 vs rebuilt-on-dev 内容定稿后 squash 到 main） | 发现「整体进度」及复核 |
| U2 | rebuilt-on-dev 4 个补丁级独有提交回流 rebuilt/main | 同上（落地顺序未定）；仅 `be8c366fc` 为全新主题，其余 3 个在 rebuilt 有同主题对应提交（patch-id 漂移源于基底差异） | 发现「整体进度」「修复与回归测试未回流」及复核 |
| U3 | 计划行 241 独立落点未造（256≠257） | 执行时其文件被并入行 242 落点 `ac148fb2e`，形成"新建＋对齐"混合提交；全仓库所有 ref 无该落点提交（`git log --all` 零命中） | 发现「行 241 无落点」及复核 |
| U4 | 自然度门禁 3/4/5（及复核修正后的 7）达标 | feat 密度未按门禁调节；seq1 171 文件为方案 row 1 设计产物（与门禁自相矛盾）；seq256 405 文件系末行杂烩（G1）；最长零 test 走廊 85 行 | 发现「门禁 3/4/5」及复核 |
| U5 | rebuilt-on-dev 的 rebase 追平——**明确不做** | 与 dev/upstream 无共同祖先（merge-base exit 1），rebase 无锚点；追平已由 syntax-preview squash 完成，rebuilt-on-dev 应降级为过程存档 | 发现「基线异常查证」「rebuilt-on-dev 追平」及复核 |
| U6 | 架构文档：推迟 | 业主决策『架构文档另开炉灶 ✅ 重写历史零文档提交』（`rewrite-playbook/00-OVERVIEW.md:36`）；实证 rebuilt 链零 docs 提交（`git log --format=%s \| grep -c -i '^docs'` → 0；触碰 .md 的仅 4 个伴随代码提交）、syntax-preview 相对原树零 docs/.md 差异（79 个变更文件全为代码）、工作区无架构文档草稿 | 发现「推迟项·架构文档」及复核 |
| U7 | lexer 级 API 着色增强：未实施 | rewrite-playbook 中无该提议登记（单独搜"着色"零命中）；现状着色走 syntax highlighter（`LuaSyntaxHighlighter.kt:14`，token 级 ANTLRRLexerAdaptor）＋语义查询级（IdentifierHighlightQuery.kt、XMakeSemanticHighlightAnnotationStage.kt，均原树已存在）；旧 lexer 着色类 `XMakeLuaLexer.kt` 已登记 DEAD-NOSUCCESSOR（dead@2d2906005，`rewrite-playbook/03-path-mapping.tsv:89`）；唯一 highlighting 差异是 IdentifierHighlightQueryTest.kt 追加 74 行 | 发现「推迟项·lexer 级 API 着色增强」及复核 |
| U8 | 附注 provenance tag 与重写链同义 tag（lang/rewritten-*）：未做 | 归档已用侧分支单提交路径满足登记要求；仓库 13 个 tag 全为轻量级 | 发现「provenance 归档」及复核 |
| U9 | 256=257−1 账目注明（或补行 241 独立提交）：未做 | 需决策"补提交"还是"provenance 注明" | 发现「257 行历史」 |
| U10 | 工作区 `rewrite-playbook/` 归档刷新：未做 | 复核确认不可当遗留垃圾清理：`diff -rq` 57 个文件不同（复核修正原报 55），`--strip-trailing-cr` 后仅 4 个真实内容差异（exec/fix-merge-files.sh、exec/merged/XMakeInfo.kt、exec/merged/XMakeInfoManager.kt、exec/resolve-rebase.sh），其余 53 个为纯 CRLF/LF 差异；`cmp` 确认 exec/merged 两文件与最终 src 逐字节一致，而归档分支里是旧变体（如归档版 XMakeInfo.kt import 已不存在的 `io.xmake.utils.Logger`，工作区版为 `com.intellij.openapi.diagnostic.logger`；归档版 XMakeInfoManager.kt 缺 `DaemonCodeAnalyzer...restart` 行，src:140 存在；归档版 fix-merge-files.sh 缺 FORCE_DELETE 列表）；工作区 merged 两文件 mtime（2026-10-09 20:19／2026-10-10 01:03）晚于归档提交（`d45be19a9` 2026-10-09 00:57:35 +0800） | 发现「rewrite-playbook/ 比归档新」及复核 |
| U11 | `.zcodeignore` 忽略处理：未做 | 该文件未被 `.gitignore` 覆盖（`grep -n zcodeignore .gitignore` 退出码 1；`git check-ignore -v` 退出码 1），以未跟踪状态挂在 git status（`?? .zcodeignore`）。复核修正：同步段实为第 1-14 行（1-12 规则＋13 空行＋14 注释），非原报 1-11 行。复核记录注：实际 `git status` 另见未跟踪 `nul` 文件，任务基线未列出 | 发现「.zcodeignore」及复核 |
| U12 | `.git/info/exclude` 中 src/main 条目清理与三路径处置：未做 | 需先决策"删除（死产物）还是转正提交"（见 G11）；TestAction.kt 为工作区不存在的死排除规则，GeneralCommand.kt 与 workspace/ 为零引用死产物 | 发现「.git/info/exclude」及复核 |

> 注：§3 C1–C4 的代码问题修复亦未进行，其建议统一列入 §5 P2，不在本表重复。

---

## 5. 建议的下一步（按优先级排序）

前置说明：P0-1 是路径决策，决定 P1 是否执行；P2（工作区与代码卫生）独立于历史重写，可并行；P3 为可选/独立工作。工作量标注为本报告粗估（小＝单点修改或单命令；中＝需重排多个提交；大＝独立新工作）。

### P0｜先决策、先收尾（阻塞落地）

| # | 事项 | 依据 | 工作量 |
|---|---|---|---|
| P0-1 | 确定落地路径与顺序——路线 A：先完成 P1 的 rebuilt 链优化，再 cherry-pick `53c3fd73da`／`b3987389b`／`be8c366fc` 回 rebuilt（`41ec01243` 为嫁接根不需回流），最后 update-ref 落地 main；路线 B：以 syntax-preview（squash）内容定稿直接落地 main，P1 优化项转为备案不做 | G8/G10 建议、U1/U2 | 决策小；执行中～大（取决于路线） |
| P0-2 | PR 前将 syntax-preview rebase 到 upstream/dev（`01a8526b1`），一次性吸收 `36c73c869`＋`01a8526b1` 两个 debug driver 提交 | G9 建议（git 语义可行，共同祖先 `77b209746`） | 小 |

### P1｜若选路线 A：rebuilt 链优化（建议在落地 main 前完成）

| # | 事项 | 依据 | 工作量 |
|---|---|---|---|
| P1-1 | 拆分末行 `f0eae1a03`：vendor/依赖/serialization 归还 A 段对应行（保留原日期），资源刷新单列一行，lexer 修复本体独立成行 | G1 | 中 |
| P1-2 | 补造行 241 落点（守卫套件以 c02466569 态出生、日期取锚点保留值），并把 `ac148fb2e` 还原为纯对齐改动 | G2 | 小～中 |
| P1-3 | 重排依赖横跳链，vendor 故事一次讲完：消除 seq3/4/5 依赖回摆与 seq6 adaptor 删除，tip 重加部分归还 seq2 形态 | G3（与 P1-1 联动） | 中 |
| P1-4 | 消除四组"出生即撤销／整体重写"对：165/166、89/90、222/223、254/255（各自以后一提交形态出生或合并，保留后一提交日期） | G4–G7 | 中 |
| P1-5 | seq125/166 主题改域内动词（如 combine/merge ... states）；folding 两行在门禁清单加词边界豁免而非改题 | G13 | 小 |
| P1-6 | 按现状修订门禁阈值并备案（3/4/5/7 四项超标现状＋seq1 设计取舍）；不建议为达标改写主题 | G12 | 小 |
| P1-7 | 256=257−1 账目：在 rebuilt 链补行 241 独立提交，或在 provenance 记录注明合并事实 | G14 | 小 |

### P2｜工作区与代码卫生（独立于历史重写，可并行）

| # | 事项 | 依据 | 工作量 |
|---|---|---|---|
| P2-1 | 处置 `.git/info/exclude` 三个 src/main 路径（另有 `/src/main/gen/`）：删除（死产物）或转正提交，并移除 exclude 条目，使 git status 恢复真实 | G11、U12 | 小 |
| P2-2 | 删除 `src/main/kotlin/io/xmake/project/workspace/` 反编译注释堆目录（或明确归档） | C1 | 小 |
| P2-3 | 处置 `GeneralCommand.kt`：确认无保留价值后删除（材料二选一：删除，或恢复跟踪并接入调用链；复核已证其整体处于注释态，删除更顺） | C4 | 小 |
| P2-4 | 合并 `XMakeInfo` 双套 parse 为单一实现（如统一走 companion 静态版）并删除死掉的 `parseApis`；须保留 parsePolicies 测试入口（14 处测试调用）并统一 Log error/warn 取舍 | C2 | 中 |
| P2-5 | 让 `runXMakeShow` 复用 `runXMakeCatalogCommand` 的失败封装；如需一并治理 `refreshPlatforms` 内层四 key 的连带取消。注意：材料原建议"移出共享 coroutineScope"已被复核否定，不采纳 | C3 | 小 |
| P2-6 | 用工作区副本刷新 `archive/rewrite-playbook-20261010`（4 个文件存在真实内容差异），再决定是否清理本地目录，防止较新的执行证据丢失 | U10 | 小 |
| P2-7 | `.zcodeignore` 加入 `.gitignore`（或团队约定随仓库提交），消除 git status 噪音 | U11 | 小 |

### P3｜可选／独立工作

| # | 事项 | 依据 | 工作量 |
|---|---|---|---|
| P3-1 | 架构文档作为独立新工作启动，与重写历史解耦 | U6（业主决策"另开炉灶"） | 大 |
| P3-2 | lexer 级 API 着色增强：如要做，以独立特性分支基于 syntax-preview 实施，先落 IdentifierHighlightQueryTest 已备的回归基线 | U7 | 中 |
| P3-3 | 如需 tag 级 provenance：补打一个指向 `d45be19a9` 的附注 tag；重写链同义 tag（lang/rewritten-*）视语义续存需求决定 | G15、U8 | 小 |

---

## 附录 A：复核修正一览（原发现 → 修正值）

| 原发现表述 | 复核修正 | 涉及项 |
|---|---|---|
| 哈希 `f0ae1a03` | 正确为 `f0eae1a03`（原拼漏字母 e，不可解析） | G1、G3 |
| 哈希 `be8366fc` | 正确为 `be8c366fc`（笔误） | G2 |
| 哈希 `77d77d457` | 正确为 `77d777457`（仓库中不存在原拼） | G6 |
| "55 个文件内容不同（非仅换行符）" | `diff -rq` 57 个 differ；`--strip-trailing-cr` 后仅 4 个真实内容差异，其余 53 个纯换行差异 | U10 |
| XMakeWorkspaceProvider.kt 注释"第 3-19 行" | 实为 3-18 行（第 19 行为末尾空行） | C1 |
| `.zcodeignore` 同步段"第 1-11 行" | 实为第 1-14 行（规则 1-12＋空行 13＋注释 14） | U11 |
| 执行日志 run1-3.out | 实为 run1.out–run6.out（原发现带"等"字） | G15 |
| "树＝dev 树＋21 纯新增文件"、漏 224 deletions | 21 文件＝16 A＋5 M，+1521/−224 | G8 |
| 行级度量 58/58 与 45/45（222→223） | 实测 47/47 与 65/65（100% 改写成立） | G6 |
| 行级度量 47/47（165→166） | 三种口径实得 49/49、48/48、46/46（±1~2 口径差）；100% 反向口径成立 | G4 |
| 行级度量 39/41（89→90） | 多口径均无法复现（方向性结论成立） | G5 |
| G7 判定"通过"（最长 test 连跑 4≤20） | 规格字面为『零 test 段 ≤~20 行』，实测最长走廊 85 行，G7 实际**不达标** | G12、U4 |
| "四个刷新共享 coroutineScope 任一异常连带取消其余三个" | 机制描述不成立：服务 scope 为 supervisor scope；真实连带取消在 refreshPlatforms 内层四 key 之间 | C3 |
| 主表"物理行序与 row_seq 不一致，读前需 sort" | 与事实相反：物理序即 row_seq 递增（0 逆序对） | D7 |
| "A 段前 6 行" | 04-series-plan.md 中 series A 仅 row1-4，row5/6 属 series B（rebuilt 前 6 提交确为所列 6 哈希）；依赖行实际摆动 5 次（6 个 -S 命中含初始引入） | G3 |
| "约 60 行"读锁测试 | 该方法 28 行；约 60 行对应两个被删测试方法合计 | G5 |
| "150+ 分支" | 实际遍历 345 个 refs | G11 |
| bundle 文件名 20260110 | 系日期笔误，实际为 20261010（20260110 路径不存在） | D5 |

## 附录 B："未证实"项声明

给定材料 27 项发现 `status` 均为 `verified`（复核者逐项亲自复现，记录见各项"复核状态"及附录 A），**本报告不存在原样标注为"未证实"的发现**。两处需如实说明的保留：① G8 中『主表 row 1』是对发现者先前分析产物的外部引用，复核记录声明本会话无法核验该表本身（但根提交主题与引用前缀逐字一致）；② 若干行级度量数字（47/47、39/41、58/58 等）未能逐字复现，均已在正文按复核实测或口径差如实标注，且不影响各项定性结论。
