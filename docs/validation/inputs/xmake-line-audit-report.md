# xmake.lua 语言支持分支逐行审计报告

> **历史记录（旧线）。** 本文写于 Preview V3 及更早的线，提交号与判断属于旧线；新一轮审核从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。

- **分支 / diff 基准**：`feature/xmake_lua_support/syntax-preview`（HEAD 0a4be1a46），基准 `77b209746..feature/xmake_lua_support/syntax-preview`
- **报告性质**：本报告仅整理给定审计材料，未新增任何调查。材料为对该 diff 的逐行审计产物：**102 条发现，其中复核成立 100 条、存疑 2 条**（第 3 节原样标注"未证实"）。全部证据位置转引自材料（含复核修正后的行号）；各条"复核修正"来自材料中的 reviewNotes。
- **复核补充的 diff 口径**：实际为 952 files changed / +90183 / −904（8 个纯删除文件、10 个修改文件，其余为新增）。

## 审计范围：15 个领域组

| 领域组 | 文件数 | 新增行数 | | 领域组 | 文件数 | 新增行数 |
|---|---|---|---|---|---|---|
| lua | 91 | ~5788 | | t-sem-a | 77 | ~8165 |
| sem-a | 69 | ~4318 | | t-sem-b | 72 | ~8953 |
| sem-b | 63 | ~3386 | | t-sem-c | 70 | ~9334 |
| sem-c | 80 | ~5767 | | t-ide | 57 | ~10793 |
| ide | 63 | ~3931 | | t-dsl | 72 | ~8136 |
| dsl | 89 | ~4895 | | t-lua | 60 | ~5972 |
| infra | 21 | ~1622 | | t-infra | 44 | ~7581 |
| adaptor | 24 | ~1542 | | | | |

---

## 1. 总评（七个视角）

### 1.1 可优化

以"同一概念多处实现、死参数/死代码、热路径重复计算"三类为主，共 26 条（高 1 / 中 14 / 低 11）。重复实现类：identifier 角色排除链在 3 处近似重复且存在两套并行声明分类器（OPT-02）；ConfigurationDomainType→keyword 映射原报 3 份、复核发现实为 4~5 份（OPT-18）；区间包含谓词 5 处、复核发现第 6 处（OPT-17）；调用观察守卫 9 份近似拷贝（OPT-19）；XMakeInfo 同一套 parse 逻辑两份且日志级别已漂移（OPT-08）。死资产类：`includeDeclarationElement` 六层透传死参数（FIT-05）、vendored Trees 15 个死成员（OPT-22）、DSL 7 个零使用 API（CMP-19）。热路径类：ImportExpressionTypeInference 每次新建 ProjectApiIndex 全量重建索引且影响面比原报更广（OPT-05）、LocalModulePsiExportScanner O(n²)（OPT-04）、synthetic API 声明每次引用解析都重解析投影（OPT-06）。单项修复路径清晰、风险低，但数量多，宜批量收敛。

### 1.2 认知模型符合度

19 条（高 2 / 中 12 / 低 5）。最重的问题是**权威语法与真实 Lua 语义相反**：bitwise 候选排在左递归规则末位（优先级低于 and/or），实测 `1 | 2 == 2` 解析为 `1 | (2 == 2)`，与真实 Lua（位运算优先于比较）相反（FIT-03）；当前消费方按子树查找暂无用户可见破坏，但语法层是宣称忠实建模 Lua 的权威源。其次是基建契约退化与静默失效：XMakeInfoManager 从"整体快照原子替换"退化为跨线程原地可变共享（FIT-08）；刷新管线绕过既有执行体系导致 WSL 下工作目录丢失、targets 静默得到空结果（FIT-01，high）。第三类是"同一概念两种语义"：区间端点闭/半开分叉（FIT-15）、同为 Partial 的已知域语义不一致（FIT-16）、全局赋值被压扁为 LOCAL_VARIABLE 与 lexical 层矛盾（FIT-10）、Semantics 一词三义（FIT-14）。Lua PSI 层空白叶子判定缺陷会稳定产出假 ERROR 诊断（FIT-04）。测试视角下最大问题是约 30%（25/77 文件、约 2455 行）源码文本断言型 BoundaryTest 锁死实现细节（FIT-02，high）。

### 1.3 功能完善度

21 条（高 3 / 中 10 / 低 8）。最大系统性问题是**"注册了但未接线"**：resolution 证据管线 5 源/3 投影/3 outcome（CMP-01，high）、XMakeExecutionContext 执行上下文链（CMP-02，high）、catalog runtime 导出管道（CMP-16）、DSL 状态机链约 15 文件/1300 行（CMP-06），总体约 1245 行生产代码是零消费者契约岛（CMP-03，high），且多条边界测试把"保持零消费者"锁定为契约（OPT-01、CMP-11）；复核证实部分接线系注释自述的阶段性设计（LuaLexicalPrefixResolutionOutcomeProjection.kt:11-14），但描述域/runtime catalog/instance/导出面等通道当前确实无任何生产调用点。真实功能缺口：Find Usages/Rename 扩展点 0 注册（CMP-13）、inspection 描述文件名不符平台查找约定致设置页描述加载不到（CMP-08）、NOTICE.md 留在源码树不进 jar（CMP-09，BSD-3-Clause 第 2 条合规风险）、includes 长括号字符串引用范围越界（CMP-05）。正向面：遗留删除干净、8 个旧文件均有替代（CMP-18）。

### 1.4 xmake 需求符合度

10 条确认（中 3 / 低 7）。正面结论扎实：核心 xmake 语义——14 个结构调用、import 选项 7/8（nocache 有意省略且已注明）、`_super` 绑定、匿名导入、inherit 合并、namespace 回调、生命周期槽——经官方源码/官方文档快照/本机 xmake v3.0.9 运行时**三源验证贴合**（XMK-05）；结构化补全 38 个注册条目无缺口（XMK-04）。缺口集中在环境发现与值域：插件读取的 `XMAKE_DIR` 在官方不存在（应为 `XMAKE_PROGRAM_DIR`，三份官方快照 grep 零命中，XMK-01）；rule 域钩子首参 receiver 放弃类型推断（复核修正：task 域与官方源码一致、不适用，XMK-09）；单引号 `add_rules('module.binary')` 被有意排除（XMK-06）；add_requires 包名值域零建模（XMK-03）；根级 add_imports 无官方语义却未注明宽容建模（XMK-07）。另缺真实 xmake.lua 片段的端到端表征测试（XMK-02）。

### 1.5 架构优雅

10 条（高 2 / 中 4 / 低 4）。核心结构性问题是 **xmake.analysis ↔ intellij 层间双向依赖**：语义层 29 处反向 import intellij 粘合层（复核精化：23 文件，25 处在 analysis、4 处在 xmake/ide/completion），门面 XMakeProjectSemantics.kt 下行 import 18 个 analysis/catalog 符号（复核修正：非 12 个），而守卫测试把唯一存反向依赖的 xmake/analysis 排除出"语义层"扫描、并显式豁免 ProjectApiIndex.kt（ARC-01，high；ARC-03）。其次：语义层反向依赖 ide 层的孤例（IdentifierHighlightQuery → ide.highlighting），且边界测试有意把类型钉在 ide 层，实施下沉需同步改边界测试（ARC-04）。测试元层膨胀为架构执法方式付出可见代价：142 个 guard/boundary 文件共 19607 行，占新增测试代码 33%、相当于新增生产 Kotlin 代码的 69%（ARC-02，high）。vendored ANTLR adaptor 的取舍经三项实证成立（ARC-07）。

### 1.6 用词优雅

5 条（中 1 / 低 4）。命名层面的系统性问题：resolution 包 6 个生产文件名 `*ResolutionSource.kt` 内部类型却叫 `*ResolutionEvidence`，加泛型载体 ResolutionSourceEvidence 共三个词形并存（WRD-01）；ide 包 XMake* 与 XMakeLua* 前缀摇摆（WRD-04；复核补充：BraceMatcher/QuoteHandler 带 Lua 有语义依据，FoldingBuilder/LiveTemplateContext 无统一规则）；UI 层 lua/editor、xmake/ide、intellij 三种命名并存，第四种 io.xmake.lang.ide. 被守卫封禁——复核证实该名字在 backup 分支真实存在后被废弃（WRD-05）；JUnit3/JUnit4 风格混用 430:6（WRD-03；复核修正：断言与注解混用的文件是 PolicyValueSchemaTest 与 XMakeInfoTest，XMakeRuntimeFixtureTest 不混用）；NOTICE.md 记录失准（WRD-02）。

### 1.7 认知模型优雅

9 条（高 2 / 中 1 / 低 6）。本 diff 最大的学习曲线门槛是**概念词汇爆炸**：457 个生产文件、646+ 顶层声明，Facts/Knowledge/Projection/Lookup/Resolver/Binding/Resolution/PointStates/Composition/Universe/Evidence 等约 15 个自造家族词并存；Known/Partial/Unknown 三态以 43 个独立 sealed `*Knowledge` 接口逐一重复实现（复核实测 43 个，多于原报 39），全 diff 手写 equals/hashCode 各 66 处（ELG-02，high）。ResolutionSourceEvidence 四层嵌套 + 5 份逐字复制的恒真身份校验 + 结构性不可达 NotApplicable 分支 + 从未多源的 universe 机制，是过度工程的典型样本（ELG-01，high）。守卫测试单类 3080 行（复核修正：25 个方法而非 20 个，最长单方法 1007 行）、生产文件清单硬编码（ELG-03）。正面对照：自建 IDE 测试 DSL（742 行支撑约 47 个文件/300 个测试块）分层克制、必要性成立（ELG-08）。

---

## 2. 已确认发现清单（100 条，按视角分组）

统计：**高 10 / 中 44 / 低 46**；其中 **6 条为正向确认（非缺陷）**：XMK-04、XMK-05、XMK-10、CMP-18、ARC-07、ELG-08。

### 2.1 可优化（optimization，26 条）

#### OPT-01 测试①两条零生产消费者死代码链，边界测试把"保持零消费者"锁死为契约
- **严重度**：高（factual）｜**涉及模块**：测试①（analysis: modules/resolution）
- **证据**：`grep -rln DirectMemberRuntimeInstanceSourceQuery src/main/kotlin` 仅命中自身文件；DirectMemberReceiverTypeQuery、RuntimeInstanceMemberCatalogApplicability 仅被该死链互引（XMakeMemberCallResolver.kt:3-15 的 import 不含它们）；ModuleImportSearchCandidateExecutionProjection（internal object）与 FactsProjection 生产引用为零；DirectMemberRuntimeInstanceSourceBoundaryTest.kt:201-205 断言 "must remain zero production consumer"、ModuleImportSearchCandidateExecutionProjectionBoundaryTest.kt:46 断言空消费者列表。生产 3 文件 237 行 + 约 1040 行测试。
- **建议**：删除两条死链及其测试，或接通真实调用方；若为预留，写明接入点而非用测试强制"永久无人调用"。
- **复核修正**："ModuleImportSearchCandidateFactsProjection" 是文件名而非类名（文件内是扩展函数 toModuleImportSearchCandidateFacts）；"约 1040 行"未计入 2 个 BoundaryTest（+105，全计 1144）。

#### OPT-02 identifier 角色排除链三处近似重复 + 两套并行声明分类器
- **严重度**：中（factual）｜**涉及模块**：Lua语法层
- **证据**：psi/shape/PsiPredicates.kt:31-43（11 项排除）；analysis/callsyntax/LuaIdentifierCallSyntax.kt:15-37（同 10 项，仅少 isLocalAttributeName，由结构检查兜底故行为等价）；editor/reference/LuaReferenceProvider.kt:26-32（6 项）；分类器双轨 analysis/query/IdentifierDeclarationQuery.kt:11-17 vs analysis/declaration/LuaLexicalDeclarationKind.kt:17-23；两套枚举消费方各取一套（XMakeLookupElementFactory.kt:63-71、xmake/analysis/resolution）。
- **建议**：把 identifier 角色收敛为单一谓词/枚举入口，isEditorRecoveryCallHead 直接复用再加结构检查。
- **复核修正**：IdentifierDeclarationQuery 第 15 行用 isFunctionDeclarationName 而另一轨用 isBindableFunctionDeclarationName（仅点分函数名场景有别）——恰佐证双轨漂移风险。

#### OPT-03 invalidExpressionStatement 错误消息双份分叉，parser 侧文案实际永远上不了屏
- **严重度**：中（factual）｜**涉及模块**：Lua语法层
- **证据**：LuaParserBase.java:21-28 notifyErrorListeners 与 LuaParseTreeToPSIConverter.kt:19-20 marker.error 同文案 "expected '=' or call arguments"；vendored ANTLRParserAdaptor.java:45-46 以 SyntaxErrorListener "trap errors"，错误仅经 ANTLRParseTreeToPSIConverter.visitErrorNode（:118-139）上屏，而 offending token 是正常消费的 var 末 token（LuaParser.g4:187-189、生成代码 LuaParser.java:2611-2612），不会成为 ErrorNode，消息落入 tokenToErrorMap 后取不出；UI 文案实际只来自 converter（LuaParserAdaptor.kt:42-47）。
- **建议**：删掉 parser action 里的 notifyErrorListeners，或让 converter 引用单一消息常量。
- **复核说明**：adaptor 运行时来源是项目内 vendored 副本（与缓存 0.1 sources jar 逐字节一致），机制结论不受影响。

#### OPT-04 LocalModulePsiExportScanner 把 O(n) 提取放进逐元素 filter 谓词（O(n²)）
- **严重度**：中（factual）｜**涉及模块**：语义解析α（resolution/modules）
- **证据**：LocalModulePsiExportScanner.kt:36-40 extractPublicFunctionNames 在 assignmentMembers.filter 谓词内逐元素重跑（且 `it !in List<String>` 为线性查找）；41-51 extractPublicFunctionDeclarations 同样逐元素重算；59-67 与 69-79 内联重复 isTopLevelScope 判定。唯一调用点 LocalModulePsiExportCache.kt:21 包在 CachedValuesManager 中、按文件修改失效，非逐字符热路径。
- **建议**：scan 开头各算一次存局部变量再做差集；isTopLevelScope 提为共享函数。
- **复核修正**：同模式在 LuaFunctionDeclarationScanner.kt:49-50/64-65 还出现两次，重复面更大。

#### OPT-05 ImportExpressionTypeInference 在推断热路径上每次新建 ProjectApiIndex 并全量重建
- **严重度**：中（factual）｜**涉及模块**：语义解析γ（catalog/query/其余）
- **证据**：ImportExpressionTypeInference.kt:18-25 safeResolver 每次 `ImportCallReturnTypeResolver(project)`→便捷构造 `ProjectApiIndex.create(project)`（ImportCallReturnTypeResolver.kt:19），新实例 cachedState=null 首调执行 compose+build（ProjectApiIndex.kt:28-73、ProjectApiModelIndex.kt:167-179 全量 groupBy）；经 IdentifierTypeInference.kt:134 触发；XMakeProjectSemantics.kt:58-60 已有单例、:244-245 lazy index 未被复用。
- **建议**：复用 XMakeProjectSemantics 持有的单例，删除便捷构造函数。
- **复核修正**：影响面更广——:14-15 先判函数调用形状即建 resolver，**所有函数调用形状表达式**都会新建索引；ProjectApiIndex.create 另有 4 个合法调用点（ImportLookupCache.kt:34、LocalModulePsiExportCache.kt:18、XMakeApiDeclarationService.kt:15、XMakeProjectSemantics.kt:245），删除便捷构造时注意。

#### OPT-06 synthetic API 声明每次解析全量重建并重解析投影，位于引用解析热路径
- **严重度**：中（factual）｜**涉及模块**：xmake IDE 层
- **证据**：SyntheticApiDeclarationIndex.kt:18-24 每次在 ReadAction.computeBlocking 内执行 createFile 全量解析（SyntheticApiDeclarationProjection.kt:38-48）；投影文本按 generation 缓存（XMakeApiDeclarationService.kt:30-55）但解析结果未缓存；经 ReferenceDeclarationResolver.kt:53-55 挂进 XMakePsiReference.resolve()（XMakePsiReference.kt:53-56）。
- **建议**：在 index 内按 generation 缓存已解析的 XMakeFile。
- **复核修正**：仅 Api 分支且 virtualElement==null 时走该 fallback（普通顶层/内置 API 引用确实每次触发）；"数百条声明"量级合理但无法在仓库内精确核实（数据来自运行时 JSON）。

#### OPT-07 结构域关键词两套平行"真源"且都是生产热点
- **严重度**：中（factual）｜**涉及模块**：描述与脚本 DSL
- **证据**：DescriptionScopeCallClassifier.kt:5-15（KnownDescriptionScopeIds 硬编码 6+2 名称）vs XMakeDescriptionDomainRules.kt:11-22（从 ConfigurationDomainType 枚举派生同集），平行集合/谓词 Classifier.kt:19-39 ↔ DomainRules.kt:30-49；消费方 9/6 个生产文件（completion/formatting/structure view/PSI interpreter）。
- **建议**：Classifier 从 ConfigurationDomainType/KnownDescriptionScopeIds 单一来源派生（ConfigurationDomainTypeKeywords.kt:9-12 已示范写法），二选一保留谓词门面。
- **复核修正**：isStructural vs isStructuralKeyword 命名一字之差、语义相同。

#### OPT-08 XMakeInfo 同一套 parse 逻辑两份且已行为漂移，测试覆盖分裂
- **严重度**：中（factual）｜**涉及模块**：平台粘合与基础设施
- **证据**：实例方法 XMakeInfo.kt:47-153 vs companion 静态版 :176-285（主体逐行一致，日志级别漂移 error/warn：:66 vs :196 等）；调用方分裂：XMakeInfoManager.kt:89-90,177-183 用实例版，XMakeBuildProfileOptions.kt:43-46、XMakeBuildTargetDiscovery.kt:33 用静态版；实例 parseApis（:155-162）全仓零调用，parsePolicies（:164-171）仅测试调用，生产解码走 XMakeInfoManager 手写 decode（:437-553）——同一 wire format 两份映射（另有结构性差异：runtime registrations 单独解码后 copy 合并 vs @Serializable 同对象字段）。
- **建议**：合并单一 parse 入口；apis/policies 解码二选一并让测试对准生产路径。
- **复核修正**："测试覆盖的不是生产路径"过于绝对——生产手写解码器在 XMakeRuntimeCatalogServiceTest.kt:200-260 有直接覆盖，准确说是两套测试各测各的映射；"约 140 行"实为约 107+110。

#### OPT-09 CommandEx 两种"收集进程输出" API 形状并存，新函数失实命名且无超时
- **严重度**：中（factual）｜**涉及模块**：平台粘合与基础设施
- **证据**：CommandEx.kt:103-109 awaitBounded(timeout) 返回 ExecutionResult（限时+finally destroyForcibly）；:111-115 新增 runProcess 返回 Pair<Result<String>, Int>（无限时无清理），runProcess 为本分支新增（git show HEAD~1 对照），仅 XMakeInfoManager.kt:292/336 使用；XMakeInfoManager.kt:286 与 :302 两种方式构造同一形态命令、下游设置完全相同。
- **建议**：runProcess 改返回 ExecutionResult（或直接用 getBareExecutionResult），命名改 awaitOutput 类语义。
- **复核补充**：runXMakeCatalogCommand 在取消分支手动 destroyForcibly（:338），runXMakeShow 完全无清理——清理责任散落，awaitBounded 的 finally 模式是唯一全覆盖路径。

#### OPT-10 ErrorStrategyAdaptor 装入即被覆盖，EOF 错误节点/缺失 token 定位机制运行时从不生效
- **严重度**：中（factual）｜**涉及模块**：vendored ANTLR adaptor 与遗留删除
- **证据**：ANTLRParserAdaptor.java:44 setErrorHandler(new ErrorStrategyAdaptor())、:50 才调子类 parse；唯一子类 LuaParserAdaptor.kt:22 即 `luaParser.errorHandler = LuaParserErrorStrategy()`，后者继承 DefaultErrorStrategy 不继承 ErrorStrategyAdaptor（丢失 :16-41 的 consumeUntil EOF 错误节点与 getMissingSymbol 定位修正）；git grep ErrorStrategyAdaptor 于 *.kt 零匹配；ANTLRParseTreeToPSIConverter.java:109-110 注释明言 EOF 错误节点依赖该策略。
- **建议**：LuaParserErrorStrategy 改继承 ErrorStrategyAdaptor，或补 EOF 截断输入的语法错误高亮测试确认行为。
- **复核说明**：EOF 处高亮缺失为推断、未做行为测试（材料如实标注）；赋值在 parse override 第 22 行（非字面"首行"），仍先于实际解析。

#### OPT-11 对本分支提交树中不可见的 legacy 路径的三类守卫是同义反复
- **严重度**：中（factual）｜**涉及模块**：测试①（analysis: modules/resolution）
- **证据**：ImportModuleExportsStrategyBoundaryTest.kt:47-52 Class.forName 期望 ClassNotFoundException；ImportModuleExportsResolverBoundaryTest.kt:26-27 断言 legacy 目录为空；`ls src/main/kotlin/io/xmake/lang/intellij` 仅 project，旧包从未进入本分支树；断言恒真，唯一功能是防回归哨兵。
- **建议**：合并/删除 Files.exists-false、forbidden-import、Class.forName-fail 三类守卫；重构史留在 git 历史/计划文档。
- **复核修正**：diff 非纯新增（952/+90183/−904）；legacy 重构史存在于 backup 分支（约 100 提交）但对本分支与 master 不可见；守卫文件量级为百级（不同 grep 口径 101~143），"21 个文件"无法以仓库口径复现。

#### OPT-12 context 组成对 mirror 重复断言（同 fixture 同断言写两遍）
- **严重度**：中（factual）｜**涉及模块**：测试②（analysis: imports/context/query）
- **证据**：PsiDomainContextProjectionTest.kt:263-287 与 PsiDomainContextQueryTest.kt:293-314（script search root，断言四条逐一相同，仅文本截取方式不同，textInFixture 仅 QueryTest 有）；PsiDomainContextNamespaceRootTest.kt:124-141 与 PsiDomainContextProjectionTest.kt:223-240（namespace 匿名 root；:61-79 vs :203-221 父链、:242-261 regions 第三变体）。
- **建议**：每个行为视角保留一处权威断言（建议留 QueryTest 版并共享 textInFixture()），parent-chain 断言保留一处。

#### OPT-13 文本级契约测试成为体系性模式，含客观脆弱的子串禁令与消费方数量钉死
- **严重度**：中（taste）｜**涉及模块**：测试③（analysis: 其余）
- **证据**：本组 25/70 文件为 BoundaryTest；全 diff 138 个 *BoundaryTest.kt、88 个测试文件用 Class.forName+预期失败；脆弱点：DescriptionAddImportsCallObserverBoundaryTest.kt:77 禁生产文件出现 "catch ("、IdentifierFactsRawPsiBoundaryTest.kt:45-46 禁 "validator"（过宽）、DescriptionIncludesCallObservationBoundaryTest.kt:85-87 ignoreCase 禁 "lambda"/"cache"/"Pointer"（注释提及即挂）、PsiPlainXMakeCallEligibilityBoundaryTest.kt:104-107 钉死消费者 import 恰 3 个、RuntimeApiCatalogCandidatesBoundaryTest.kt:184-196/:237-246。
- **建议**：子串级禁令改符号级/编译级检查（如 konsist 或依赖方向测试），删除已迁移完成的 retired-FQCN 反射断言。
- **复核修正**：184-196 实为 Set 相等（逐行 List 相等在 PsiPlainXMakeCallEligibilityBoundaryTest.kt:79-85）；复核实测 87 个 BoundaryTest 共 610 处 contains 断言，佐证体系性。

#### OPT-14 测试夹具与助手多处逐字重复且已出现漂移
- **严重度**：中（factual）｜**涉及模块**：测试④（ide/DSL 框架）
- **证据**：policy 假源构造三份（XMakeTestCase.kt:92-115、PolicyDiagnosticContractTest.kt:104-128、XMakeCompletionContributorTest.kt:801-825；registerOrReplaceServiceInstance 包装在 PolicyDiagnosticContractTest.kt:122-128 与 XMakeCompletionContributorTest.kt:819-825 逐字相同）；runInDumbModeOnEdt 三份逐字相同；caret 距离函数三份逐字相同（IdeScenarioDsl.kt:317-326 等）；findReferenceAt 回退五处；IdeTestOwnerMirrorBoundaryTest.kt:898-908 私有 kotlinFilesUnder 复制 BoundaryTestSupport.kt:38-48（同文件已在用该支持）。
- **建议**：上收到 XMakeTestCase 或 test.dsl，删各测试内副本。
- **复核修正**：漂移实例——同一构造器一处 description="" 一处 "definition-$i"。

#### OPT-15 27+6+1 文件清单两个测试类重复维护（仅顺序不同）；三件套守卫大面积重复
- **严重度**：中（factual）｜**涉及模块**：测试⑦（intellij/catalog/language/资源）
- **证据**：PureSemanticModelDependencyGuardTest.kt:2904-2932 与 ImportImplementationBoundaryTest.kt:86-114 同一份 27 文件清单（python 比对：同集合不同顺序）；cache 6 项、path 1 项同样双份；"retired owner 为空 + FQCN 不解析 + import 黑名单"三件套散布于 IntellijXmakeDomainBoundaryTest.kt:18-54、ProjectSemanticsBoundaryTest.kt:233-339、ProjectServiceBoundaryTest.kt:11-64 等。
- **建议**：retired-owner 清单收敛为数据表驱动单个测试；imports/lookup 清单只保留一处并共享常量。
- **复核修正**：三件套实测 47 个测试类、三模式累计 85/120/141 处——"≥8 个类、20 余次"是保守低估。

#### OPT-16 LuaLexerBase 两个 read_long_string 整段复制 + 两处死分支
- **严重度**：低（factual）｜**涉及模块**：Lua语法层
- **证据**：LuaLexerBase.java:37-64 vs :103-128；case -1 已在 :44/:108 处理，default 内 :56-59/:119-123 `cs.LA(1) == -1` 不可达（antlr4-runtime-4.13.2 LA 不改变流位置，进入 default 时字符必然非 -1）。
- **建议**：合并为带 message 参数的私有方法并删除死分支。
- **复核修正**："仅差一条错误文案"不完全准确——还有 :40 一行 consume 差异（注释路径需跳过分隔符收尾字符），可参数化，不影响合并结论。

#### OPT-17 区间包含实现五处重复，私有版缺文件末尾特判且与 DomainRegionSelection.containsAt 语义不一致
- **严重度**：低（factual）｜**涉及模块**：语义解析β（context/imports）
- **证据**：ImportDeclarationReachability.kt:46-54（无特判）vs DomainRegionSelection.kt:10-19（有）；同类 FileScope.kt:80-85、PsiScriptContextRegion.kt:12-17、ImportScanRoot.kt:16-24；两处谓词操作同一 DomainRegion 类型，end==fileEndOffset 且 offset==end 时域选择判"包含"、import 可达性判"不包含"（可严格证明）；:22-24 前置排除用 `endOffset > lookupOffset`，文件内端点语义同样不统一。
- **建议**：收敛单一区间谓词（先解决 FIT-15 的端点语义分歧）。
- **复核修正**：FileScope.kt:69-78 还有第六处同模式（DescriptionScopeIssue.contains，无特判）。

#### OPT-18 ConfigurationDomainType→keyword 映射三份实现，且私有版与公共版不同名
- **严重度**：低（factual）｜**涉及模块**：语义解析γ（catalog/query/其余）
- **证据**：ConfigurationDomainTypeKeywords.kt:30-33 toDescriptionKeyword（UNKNOWN→error）；PsiDescriptionAddImportsOwnerScopeGate.kt:41-50 手写 toKeyword（行为完全等价）；VerifiedHookReceiverTypeResolver.kt:89-98 再手写（UNKNOWN→null，映射表相同）。
- **建议**：Gate 直接改用公共 toDescriptionKeyword；Resolver 保留 null 语义但复用公共映射并统一命名。
- **复核修正**：不止三份——XMakeLuaFoldingBuilder.kt:102-111 还有第四份同构 toKeyword；XMakeCompletionInsertHandlers.kt:180-189 toEndKeyword 重复公共版 toDescriptionEndKeyword。

#### OPT-19 调用观察守卫与小型解析 helper 九份近似拷贝
- **严重度**：低（factual）｜**涉及模块**：语义解析γ（catalog/query/其余）
- **证据**：三个 description observer 的 observe() 前置守卫逐行同构（DescriptionAddImportsCallObserver.kt:42-58、DescriptionPolicyCallObserver.kt:53-69、DescriptionIncludesCallObservation.kt:84-100）；元素有效性守卫六份（IdentifierHighlightQuery.kt:22-28 等）；lookupPlace 逐字相同两份（VisibleSymbolResolver.kt:60-66 与 XMakeSyntheticSymbolResolver.kt:66-72）；try-catch 获取 semantics 四份。
- **建议**：提取共享的 stable-element/observable-call 守卫与 semantics 获取 helper，各保留单一实现。
- **复核修正**：第四份（ImportExpressionTypeInference.kt:18-25）包裹的是 resolver 构造而非获取 XMakeProjectSemantics，仅前三份匹配"获取"表述；同类守卫实际超过九份，"九份"是保守下限。

#### OPT-20 CompletionReceiverResolver 两条几乎相同的类型推断流水线可合并
- **严重度**：低（taste）｜**涉及模块**：xmake IDE 层
- **证据**：resolveReceiverBindingType（CompletionReceiverResolver.kt:103-123）与 resolveReceiverExpressionType（:153-179）主体管线逐行一致；实际差异仅两点：后者多 SIMPLE_IDENTIFIER 全文门槛（:160-163）、标识符选择策略不同（firstOrNull 取最末标识符 vs firstNotNullOfOrNull 逐个重试）；:50/:58 串联调用、五实参一致。
- **建议**：抽成带"标识符选择策略"参数的私有函数，两处调用点只差策略。

#### OPT-21 import 调用概念三重平行载体 + 归一化逻辑双份
- **严重度**：低（factual）｜**涉及模块**：描述与脚本 DSL
- **证据**：ModuleImportSpec.kt:9-18 ↔ ImportCallOptions.kt:6-14（7 选项字段一一对应）↔ ScriptImportBindingFacts.kt:25-32；toImportSpec（ImportCallOptions.kt:15-25，唯一调用方 PsiScriptImportCallParser.kt:75）；String?→BindingField 归一化在 ModuleImportBindingFactsProjection.kt:19-24 与 ScriptImportRequestBindingProjection.kt:71-76 逐字等价（全仓仅这两份）。
- **建议**：归一化共用一个可见函数；逐字段镜像若为层间隔离刻意为之可保留但注明对应关系。
- **复核修正**：toImportSpec 非纯拷贝（:20 `inherit || forceInherit` 合并）；7 字段中 5 同名 2 异名；两侧 KDoc 均明示分层设计意图，与"保留但注明"结论吻合。

#### OPT-22 vendored Trees 约 200 行死代码（含刚为 2026.2 修过的方法）+ 死 import
- **严重度**：低（factual）｜**涉及模块**：vendored ANTLR adaptor 与遗留删除
- **证据**：git grep 全库仅命中 vendored 自身与 NOTICE.md；唯一活调用 ANTLRPsiNode.java:41 → Trees.getChildren；Trees.java:34 `import com.intellij.openapi.application.Result` 在 replacePsiFileFromText 改用 runWriteCommandAction 后无使用处。
- **建议**：至少删掉死 import；是否裁剪死方法属 taste（vendor 最小 diff vs 删死代码）。
- **复核修正**：实际死公共成员 15 个（原报漏列 findAllNodes）；死代码约 165-180 行而非 200。

#### OPT-23 ResolvedImportModuleView 字段透传断言两处近乎逐字段重复
- **严重度**：低（factual）｜**涉及模块**：测试②（analysis: imports/context/query）
- **证据**：ResolvedImportModuleViewTest.kt:11-45 与 ImportLookupResolvedModuleViewTest.kt:84-127 用几乎相同的构造参数做 14~15 项逐字段断言；后者直接 new 不经链路、与类注释宣称的集成定位不符（类内另两个用例确走 lookup 链路）；jsonIdentifier helper 双份（minBy vs sortedBy().first()，语义等价，全项目恰两份）。
- **建议**：删去直接构造透传用例（保留走链路用例）；jsonIdentifier 收敛到共享 fixture。

#### OPT-24 "防御性快照"测试模板 ≥4 处重复，且容忍标准不一致
- **严重度**：低（factual）｜**涉及模块**：测试③（analysis: 其余）
- **证据**：RuntimeApiCatalogCandidatesTest.kt:106-124、RuntimeApiCandidateContextFactsTest.kt:126-144、RuntimeInstanceMemberAvailabilityKnowledgeTest.kt:146-169、StaticDescriptionIncludeSelectionProducerTest.kt:276-298 均以 mutable 注入+外溢修改+可选 try/catch 验证隔离；而 DescriptionAddImportsCallObserverTest.kt:131-141 直接 `(firstRead as MutableList<*>).clear()` 钉死 MutableList 强转——同一契约两种验证标准。
- **建议**：统一为带 try/UnsupportedOperationException 容忍的公共断言助手。

#### OPT-25 两组等价覆盖：import 返回类型推断双入口被两个几乎相同的测试文件覆盖
- **严重度**：低（taste）｜**涉及模块**：测试③（analysis: 其余）
- **证据**：ImportExpressionTypeInference.kt:15 与 XMakeProjectSemantics.kt:210-211 汇聚同一 resolver（门面为薄转发）；ImportExpressionTypeInferenceTest.kt（46 行）与 ImportCallReturnTypeResolverFacadeTest.kt（48 行）行级同构（各重复两条断言）；aliased instance-method 对 AnalyzerTest:226-238 vs IntegrationTest:38-52 fixture/入口/断言完全相同。
- **建议**：合并为单文件分别点名两个入口，或门面测试聚焦门面特有行为。
- **复核修正**：module-call 对（AnalyzerTest:198-210 / IntegrationTest:144-154）重复较弱（fixture/入口不同、后者多断言 DIRECT_CALL），作为例证略夸大但不影响主体。

#### OPT-26 5 个 boundary 测试继承 XMakeTestCase（完整平台 fixture）但零使用
- **严重度**：低（factual）｜**涉及模块**：测试⑥（lua）
- **证据**：LuaPsiShapeOwnerBoundaryTest.kt:8、LuaPsiHostOwnerBoundaryTest.kt:9、LuaCallSyntaxOwnerBoundaryTest.kt:10、LuaDeclarationQueryOwnerBoundaryTest.kt:7、LuaValidationVisibilityOwnerBoundaryTest.kt:8 均 fixture-usages=0（grep myFixture/code{ 等零命中，纯静态断言）；对照 LuaCommenterBoundaryTest.kt:12 等用 plain TestCase；基类 setUp 含服务注册与 API catalog 加载（XMakeTestCase.kt:47-53）。
- **建议**：改为 plain TestCase，统一同风格测试的基类选择。

### 2.2 认知模型符合度（model-fit，19 条）

#### FIT-01 刷新管线绕过既有执行体系，WSL 主机丢失项目工作目录，targets 静默得到空结果
- **严重度**：高（factual）｜**涉及模块**：平台粘合与基础设施
- **证据**：XMakeInfoManager.kt:285-293 runXMakeShow 用 GeneralCommandLine + `cmd.createProcess(toolkit)` 未传 workingDirectory 参数；CommandEx.kt:53-56 WSL 分支刻意 `setWorkDirectory(null)`（"Windows 侧 wsl.exe 不得继承 Linux 工作目录"），远端目录只来自 workingDirectory 参数（:83-85）而调用方从不传——WSL 下 xmake 在 ~ 运行；实测（xmake v3.0.9）：无 xmake.lua 目录执行 `XMAKE_SKIP_HISTORY=1 XMAKE_ROOT=y xmake show -l targets --json` → "file not found!"、rc=127；:292 `.first.getOrDefault("")` 吞错（parseTargets 对空串静默返回空列表、无日志，对照同文件 :343-346 catalog 路径有错误处理）；既有正确路径：基线走 XMakeCommandFactory.createInfoQuery（:144-149）+ XMakeExecutionService → XMakeCommand.kt:38-39 传 resolveProjectDirectory 映射后的远端路径（WSL 经 XMakeProjectDirectoryResolver.kt:42-43）。
- **建议**：让刷新走 XMakeCommandFactory/XMakeExecutionService 既有体系，或在 createProcess 调用点按主机类型解析远端工作目录（ToolkitHostCapabilities 的 resolveDefaultWorkingDirectory 钩子正是为此而设但无人实现）。
- **复核确认**：git diff 证实删除的 import 正是 configureBestEffort/executeInfoQuery/withProfileCommands；LOCAL 分支不受影响；SSH 分支未验证（材料如实声明）。

#### FIT-02 约 30% 测试（25/77 文件、约 2455 行）是源码文本断言型 BoundaryTest，锁死实现细节而非可观察行为
- **严重度**：高（factual）｜**涉及模块**：测试①（analysis: modules/resolution）
- **证据**：modules+resolution 两子目录 77 文件中 25 个命中 Files.readString/scanKotlinSourceLines/assertOwnerPackageShape，合计 2455 行（三个数字全部精确复现）；典型：PsiModuleExportBoundaryTest.kt:54-72 逐字断言实现片段（`declarationPointer.takeUnless { sourceChanged }`、@RequiresReadLock 恰 3 次）+ :13-31 精确 import 集合 + :128-135 消费者计数恰 2/4；DirectMemberRuntimeInstanceSourceBoundaryTest.kt:131-155 禁子串 "val project"；ImportModuleExportSourcesBoundaryTest.kt:13-19/:29；ImportModuleExportsResolverBoundaryTest.kt:79-80 断言三个策略构造调用的书写顺序；ResolvedModuleFileTest.kt:25-44 固定三个枚举声明顺序（生产定义无顺序语义说明）。
- **建议**：分层/包归属类断言收敛到少量结构测试；删除逐字源码文本、精确 import 集合、语句顺序、消费者计数级断言，改用行为测试记录认知模型。
- **复核修正**：统计精确对应 modules+resolution 子目录（analysis 全域为 67/219≈31%，量级不变）；catch 顺序例有行为含义（PCE 须在前）但锁定形式仍是文本级。

#### FIT-03 权威语法的位运算优先级与真实 Lua 相反
- **严重度**：中（factual）｜**涉及模块**：Lua语法层
- **证据**：LuaParser.g4:96-105 bitwise 候选（:104）位于 and(:102)/or(:103) 之后=全规则最低优先级；生成解析器佐证 bitwise precpred 1（build/generated LuaParser.java:1418-1436）低于比较 4（:1375）/and 3（:1395）/or 2（:1409）；实测解析树（项目编译产物 + antlr4-runtime-4.13.2）：`1 | 2 == 2` → `1|(2==2)`、`4 | 2 & 1` → `(4|2)&1`、`a | b and c` → `a|(b and c)`，全部与真实 Lua 反向；真实 Lua（xmake v3.0.9 `xmake lua --stdin`）：`print(1 | 2 == 2)` → false（=(1|2)==2）、`print(4 | 2 & 1, (4|2)&1, 4|(2&1))` → `4 0 4`；与 Lua 5.4 §3.4.8 一致。测试仅 highlighter token 断言（LuaSyntaxHighlighterTest.kt:61/62/68），无任何优先级/树形用例。当前消费方按子树找 identifier 对同级树形重排不敏感（LuaDirectExpressionShapes.kt:14/21/26-36、callsyntax），故未评 high。
- **建议**：按 Lua 5.4 §3.4.8 把 bitwise 候选移到比较与 `..` 之间并拆分内部次序，补一条 `1 | 2 == 2` 树形断言测试。

#### FIT-04 PsiPredicates.isLabel/isTableFieldAccess 用 prevLeaf+trim 判定相邻 token，空白场景失效可导出假 ERROR 诊断
- **严重度**：中（factual）｜**涉及模块**：Lua语法层
- **证据**：PsiPredicates.kt:142-146（isLabel 用 prevLeaf+trim）、:162-163（isTableFieldAccess）；对照 :79-95 isLocalVariable 全程用本库 LuaPsiVisibleLeaves、:148-151 isGotoLabelReference 用 prevVisibleLeaf。PSI 树确含空白叶子：LuaLexer.g4:114/116 WS/COMMENT 走 HIDDEN 通道、LuaElementTypes.kt:27-28 注册为 whitespace/comments（落成 PsiWhiteSpace/PsiComment；LuaEnterBetweenBlockDelimitersHandler.kt:139 佐证）。链路 1：`:: done ::` → isLabel=false → LuaNameVisibilityResolver.kt:109-116 判不到 → LuaLabelValidation.kt:20-28 报 "Label 'x' is not visible" ERROR（且 label 声明 identifier 还会经 isUnresolvedVariableCandidate 在 IdentifierClassificationAnalyzer.kt:92 报假 Unresolved）；链路 2：`t . field` → isTableFieldAccess=false → IdentifierClassificationAnalyzer.kt:92-93 → XMakeUnresolvedSymbolInspection（plugin.xml:99，level=ERROR）。语法合法性经本仓 grammar 独立确认（LuaParser.g4:66-68 label、:104-107 var，token 间空白任意）。测试只用 `::done::` 无空格形态（LuaLexicalDeclarationQueryTest.kt:13,45、PsiPredicatesTest.kt:72）。
- **建议**：两个谓词改用 prevVisibleLeaf/nextVisibleLeaf（或 LuaPsiVisibleLeaves），并补 `:: label ::` 与 `t . field` 的测试夹具。

#### FIT-05 includeDeclarationElement 是贯穿 6 层调用的死参数
- **严重度**：中（factual）｜**涉及模块**：语义解析α（resolution/modules）
- **证据**：终端 ImportedModuleMemberLookup.kt:32-38 @Suppress("UNUSED_PARAMETER")、函数体（40-56）从未读取；链路 XMakeIdentifierResolver.kt:28 → XMakeImportedModuleMemberResolver.kt:22,93 → ImportMemberResolver.kt:104,119 → ProjectImportComposition.kt:112,126 → XMakeProjectSemantics.kt:161,181 全程透传；调用方 IdentifierSemanticProjection.kt:95 传 false、IdentifierReferenceDeclarationResolver.kt:35 传 true——两种取值行为完全相同（全链无一处读取分支）；ImportMemberResolver.kt:110-121 还有 @Suppress("UNUSED_PARAMETER") declarationScope（注释自述 "kept for the facade call shape"）。
- **建议**：整链删除两个占位参数；将来确需再以有实现的参数重新引入。
- **复核修正**：实际 grep 为 26 行命中/8 文件（非 22 处）；src/test 另有 7 处引用需同步修改。

#### FIT-06 已接线的域解释器不感知文件角色，与未接线的角色推导两套建模相互矛盾
- **严重度**：中（factual）｜**涉及模块**：语义解析β（context/imports）
- **证据**：XMakePsiDomainInterpreter.kt:45-53 初始 region 一律 DomainKind.DESCRIPTION/Global、:67 walkBlock(rootBlock, Phase.DESCRIPTION)、interpret(file: PsiFile) 无文件角色输入；XMakeExecutionContextDerivation.kt:44-45 将 STANDALONE_SCRIPT_OR_MODULE 映射为 SCRIPT 但未接线（仅测试调用）；而已接线链路 PsiDomainModelCache.kt:23 消费 interpret、并被 PsiDomainContextQuery 等生产代码消费；官方语义中模块脚本沙盒 rootdir 为模块文件目录（官方 sandbox.lua:151、import/core/sandbox/module.lua:84-85），其顶层是普通 lua 作用域而非描述域。
- **建议**：给 interpret 接入文件角色输入，或文档显式声明该解释器仅面向描述域文件。
- **复核修正**："全部 lua 模块文件被 xmake 语言接管"不成立——plugin.xml:68-70 仅按 fileNames="xmake.lua" 注册、无 extensions 关联，风险在模块文件未来进入解释链路时才兑现。

#### FIT-07 根命名空间贡献的 include 谱系前缀规则与官方 includes 全局 root 合并语义不一致
- **严重度**：中（factual）｜**涉及模块**：描述与脚本 DSL
- **证据**：DescriptionRootContributionApplicability.kt:153-160（:159 关键 return：根命名空间贡献要求 lineage 严格前缀）+ :162-163 isExactPrefixOf + IncludeLineage.kt:18-25——子文件（lineage=[root,inc]）对父文件实体（lineage=[root]）判不适用；官方 interpreter.lua:1878-1917 includes 执行后 _fetch_root_scope + `_merge_root_scope(scopes._ROOT, root_prev, true)`（:110-134，:122-123 override=true 子目录值优先覆盖，:116 合并根命名空间 key），合并后同一 root 经 _make（:618-652，:625/:639-646）对父/子文件所有实体统一生效——子→父方向根贡献在真实 xmake 生效。插件注释自称"候选通道、无 winner 语义"（:61-68、:129），保守收窄是否有意取决于语义层调用方。
- **建议**：与语义层调用方确认祖先链收窄是否为有意保守近似；若非，改为全局合并语义或把规则移交语义层。
- **复核修正**：原报引 interpreter.lua:150-192 为 _fetch_root_scope 内部下沉循环，实体汇合点最精确位置是 _make 的 :618-652——功能链条一致，属行号不精确。

#### FIT-08 基线"整体快照原子替换、读者不见撕裂"契约被改为跨线程原地可变共享
- **严重度**：中（factual）｜**涉及模块**：平台粘合与基础设施
- **证据**：基线（77b209746）注释 "Latest probe result; replaced atomically so readers never see a torn snapshot" + `@Volatile var xmakeInfo private set` 被删（旧版 :152/:162 整体替换），改为 `val xmakeInfo: XMakeInfo = XMakeInfo()`；XMakeInfo.kt:36-43 七字段仅 apis @Volatile；XMakeInfoManager.kt:62-93 多协程并发原地写（apis/policies 写在 synchronized 内但读者端无对应锁链，未建立 happens-before）；:281-283 notifyUpdated 将同一可变实例经 messageBus 推给（可能运行于其他线程的）监听者。当前因字段无读者（CMP-07）尚未造成可见错误，但契约已从"快照"退化为"裸共享可变状态"。
- **建议**：恢复不可变快照替换语义，或至少把字段收敛为单一线程可见并文档化线程契约。

#### FIT-09 boundary 测试大面积用 source.contains() 锁定实现文本而非行为，等价重构会误报
- **严重度**：中（factual）｜**涉及模块**：测试②（analysis: imports/context/query）
- **证据**：ResolvedImportBindingsBoundaryTest.kt:76-96（锁 "declarations.flatMap {"、catch 顺序 :88-90、"e.message ?: e.javaClass.simpleName" :92）；ImportBindingDestinationIndexBoundaryTest.kt:29-30（锁 "val primary = candidates.last()" 与 ".asReversed()"）；ImportLookupAssemblyMappingsBoundaryTest.kt:42-47；PsiImportIssueBoundaryTest.kt:26；DescriptionScopeIssueDiagnosticProjectionBoundaryTest.kt:47；PsiDomainContextBoundaryTest.kt:47-49。被锁字符串核实为现役生产代码（ResolvedImportBindings.kt:29/38/40/43、ImportBindingDestinationIndex.kt:42/44）。对照组 ApiLookupContextBoundaryTest.kt:33-60 是有价值的迁移守卫。
- **建议**：实现文本锁定收窄为行为断言，只保留所有权/依赖方向/retired-FQCN 类守卫。
- **复核修正**：catch 顺序例中重排本身是行为变更（PCE 是 RuntimeException 子类，被移后会被吞），但锁定形式仍是文本级（把 e 改名 ex 也误报），不影响整体结论。

#### FIT-10 全局赋值目标被钉住为 LOCAL_VARIABLE，与 lexical 层"隐式全局不是 lexical 声明"分层语义自相矛盾
- **严重度**：中（factual）｜**涉及模块**：测试⑥（lua）
- **证据**：VisibleDeclarationQueryTest.kt:27-36 断言 `global_value = 1`（隐式全局）kind 为 LOCAL_VARIABLE；生产实现 VisibleDeclarationQuery.kt:21-25（else 分支 :24）非函数非参数一律 LOCAL_VARIABLE；IdentifierDeclarationSemantics.kt:10-16 枚举无 GLOBAL；同组 LuaLexicalDeclarationQueryTest.kt:67-79 明确将隐式全局排除在 lexical 声明外（生产侧 LuaLexicalDeclarationKind.kt:17-23 对非 lexical 返回 null）；LuaNameVisibilityResolver.kt:18-24 KDoc 自述"editor recovery 叠加在 lexical declarations 之上"——实现层明确区分两层但 VisibleDeclarationQuery 压扁分类，且两文件均无"有意近似"文档声明。
- **建议**：补 GLOBAL kind，或在 VisibleDeclarationSemantics 文档/测试显式承认"全局赋值在补全场景按 LOCAL_VARIABLE 呈现"是有意近似。
- **复核修正**：原引生产实现 :29-36 不存在（文件仅 27 行），when 实际在 :21-25。

#### FIT-11 守卫测试大量使用源码文本黑名单/签名快照，与"依赖方向守卫"宣称职责不符
- **严重度**：中（factual）｜**涉及模块**：测试⑦（intellij/catalog/language/资源）
- **证据**：PureSemanticModelDependencyGuardTest.kt:809-836 在 ResolutionSourceEvidence.kt 整文件禁 "Any"/"String"/"?:"/"== null"/"!= null" 等 25 项；:1120-1142 在 RuntimeApiCatalogResolutionSource.kt 禁 ".name"/".family"/"map("/"filter(" 等 19 项；CatalogSnapshotBoundaryTest.kt:43 禁整文件出现 "T?"；XMakeCatalogValueBoundaryTest.kt:53-72 禁 .split(/.filter(/.associateBy( 等；ProjectSemanticsBoundaryTest.kt:353-375 反射断言 15 个方法精确参数个数、ProjectFacadeBoundaryTest.kt:17-22。量化：3080 行守卫文件中真依赖方向检查（findForbiddenImportPrefixes）仅 16 处，整文件文本断言约 128 处——按断言数量"大半是写法审查"成立。
- **建议**："依赖方向"断言与"实现写法"断言分离成不同测试类并重命名，或删减与边界无关的文本禁令。
- **复核修正**：ProjectSemanticsBoundaryTest.kt:28-66 硬编码片段 37 项非 38（约 8 项为属性/委托/初始化器片段）。

#### FIT-12 IntellijXmakeApiBoundaryTest 内部守卫规则互相矛盾，且因目标目录整体不存在沦为永真死守卫；死代码段
- **严重度**：中（factual）｜**涉及模块**：测试⑦（intellij/catalog/language/资源）
- **证据**：IntellijXmakeApiBoundaryTest.kt:13-20 断言 Files.exists(apiRoot) 必须为 false（"must stay retired"），:22-47（allowedDirectories={"context","lookup"}）/:116-140/:142-174 却允许并扫描该目录——两个终态互斥，同时通过的唯一状态是目录不存在；实跑 `find src/main/kotlin/io/xmake/lang/intellij/xmake -type d` 报 No such file or directory（整个 intellij/xmake 树不存在），后三个测试空转通过；AnalysisServiceBoundaryTest.kt:108-112 提前 return 后 :113-160 约 48 行手写实现 BoundaryTestSupport.assertOwnerPackageShape 逻辑，今日为死代码。
- **建议**：确定终态（目录已删 vs 保留 glue 包）后删除矛盾一侧；死代码段改用 assertOwnerPackageShape 或直接删除。

#### FIT-13 门面同义反复：importScope 与 importVisibility 是同一实现的两个名字，且门外均无生产消费方
- **严重度**：中（factual）｜**涉及模块**：总体架构与认知模型
- **证据**：ProjectImportComposition.kt:45-46 纯转发；XMakeProjectSemantics.kt:104-108 两个门面方法并列暴露；grep 生产消费方均只有门面自身转发（测试仅 ProjectSemanticsBoundaryTest.kt 与 ImportVisibilityProjectionTest.kt，后者 :57 直接断言两方法相等）；XMakeProjectSemantics.kt:43-44 `ProjectModuleSemantics by modules` 委托与 :65-224 手写 open 转发并存（29 个纯转发成员），:77-78 改名转发 findApisByName→lookup().findByName。
- **建议**：删除 importScope 或让两者语义真正分化；门面收敛单一入口并统一"改名校准"类转发。

#### FIT-14 'Semantics' 一词三义：门面 / 单次解析结果 / 单字段枚举包装
- **严重度**：中（factual）｜**涉及模块**：总体架构与认知模型
- **证据**：IdentifierDeclarationSemantics.kt:3-4（data class 仅一个 val kind）；CallSemantics.kt:7-20 为 enum CallKind、22-56 为 sealed CallTarget、本体在 :69；XMakeProjectSemantics.kt:37 为抽象项目级门面（io.xmake.lang.intellij.project.semantics.facade）；另 grep 到 ProjectModuleSemantics、VisibleDeclarationSemantics、IdentifierReferenceSemantics、ScriptImportOptionSemantics、IdentifierHighlightSemantics 等同一后缀横跨门面/解析结果/枚举包装至少三种角色。
- **建议**：单字段枚举包装去掉 Semantics 后缀（如 IdentifierDeclaration）；解析结果类统一命名区分门面。
- **复核修正**：CallSemantics.kt 内确有本体（:69），"文件名与内容不符"表述稍强，但所引事实无误。

#### FIT-15 同一"扫描根包含"概念两种区间端点语义（闭区间 vs 右开），右边界上判定分叉
- **严重度**：低（factual）｜**涉及模块**：语义解析β（context/imports）
- **证据**：ImportScanRootKey.kt:10-11 `offset in startOffset..endOffset`（闭）vs ImportScanRoot.kt:16-24 `start until end`（右开，ImportScanRootTest 明确锁定半开契约）；分叉生效点 ImportLookupCacheViewAssembler.kt:74 filterKeys 闭区间选根，rootAt 链路（PsiImportScanRootQuery.kt:9-17 → ImportScanRootProjection.kt:17 → PsiDomainFileModel.kt:44-45 → FileScope.kt:34-38 → :80-85 containsAt）右开+文件末尾特判；内部脚本根右边界 offset 上两套判定给出不同答案（文件末尾处特判折叠回闭）。
- **建议**：统一区间端点约定（含文件末尾 offset 是否并入末区间的取舍）。
- **复核补充**：ImportScanRoot.contains 生产仅测试引用，实际分叉双方是 ImportScanRootKey.contains 与 TextSpan.containsAt，即发现所述两种语义。

#### FIT-16 同为 Partial，已知域语义在相邻类型间不一致（严格前缀 vs 全量观察快照）
- **严重度**：低（factual）｜**涉及模块**：语义解析γ（catalog/query/其余）
- **证据**：StaticDescriptionIncludeSelectionProducer.kt:44-49 Partial.knownPrefix，:126-150 遇非静态参数/缺文件/成环立即返回已积累前缀（5 处 `?: return Applicable(Partial(selected))`，KDoc :70-72 明示）；DescriptionIncludesCallObservation.kt:49-60 Partial.knownArguments，:127-136 hasStableArgumentList==false 时传入对全部参数的观察而非前缀；消费方策略不同（XMakeIncludeReferenceResolver.kt:127 把 selection 侧 Partial 当确定已知集合消费 vs StaticDescriptionIncludeSelectionProducer.kt:163-165 遇 argument-list 侧直接折叠 Unknown 不读 knownArguments），observation 侧 Partial 无 KDoc。
- **建议**：统一 Partial 语义约定，或用字段名（knownPrefix vs observedArguments）显式区分。

#### FIT-17 importScope 是无生产消费者的纯兼容别名，却有专门测试锁定，与全组"禁止兼容面"口径矛盾
- **严重度**：低（factual）｜**涉及模块**：测试②（analysis: imports/context/query）
- **证据**：ProjectImportComposition.kt:45-46 定义；全库 grep 生产仅定义与门面转发两处，唯一调用者是测试（ImportVisibilityProjectionTest.kt:44-58 锁定别名委托）；ProjectSemanticsBoundaryTest.kt:51/:355 锁签名；而 ImportIssueBoundaryTest.kt:79-88 禁 "typealias"、PsiDomainContextBoundaryTest.kt:25-28 禁兼容别名。git log -S 显示别名由本次提交引入，定义处无 KDoc/@Deprecated/保留原因。
- **建议**：标注保留原因与退役计划（"过渡别名，X 后删除"），或删除别名与对应断言。

#### FIT-18 assertOwnerPackageShape 把测试目录文件清单逐个硬编码，新增任何测试文件都要同步修改 boundary 测试
- **严重度**：低（taste）｜**涉及模块**：测试②（analysis: imports/context/query）
- **证据**：CallSemanticQueryBoundaryTest.kt:24-28、IdentifierDiagnosticQueryBoundaryTest.kt:28-32、ImportIssueBoundaryTest.kt:23-29（集合相等 rootFiles 全量比对）；实现层核实：BoundaryTestSupport.kt:86-89 missingRootFiles + :90-97 unexpectedRootFiles 双向卡（等价集合相等），:98-105 firstLevelOwners 默认 emptySet 连新增子目录也拦；三目录实际文件与清单一一对应。
- **建议**：若目的是守卫所有权与包名而非冻结文件数，降为"必须包含"而非"恰好等于"。
- **复核补充**：硬编码清单在各调用点 rootFiles 实参，support 本身只是执行比对。

#### FIT-19 嵌入 "::" 的命名段与分段命名折叠为同一实体身份，官方同样不转义（忠实复刻），但 UI/导航层歧义无人认领
- **严重度**：低（taste）｜**涉及模块**：测试⑤（description/script）
- **证据**：DescriptionEntityIdentityTest.kt:49-59 断言 ["alpha","beta"] 与 ["alpha::beta"] identity 相等（DescriptionEntityIdentity.kt:46-51 "::" join 折叠、:62-66 equals 仅依赖 root+kind+qualifiedName）；DescriptionRootContributionApplicabilityTest.kt:123-149 断言嵌入分隔符匹配、分段不匹配；官方 interpreter.lua:1027（复核修正行号，本机 v3.0.9）`scope_name = namespace .. "::" .. scope_name` 同样不转义；嵌入 :: 用例仅存在于模型层测试，analysis/ide 接线层无任何此类用例、ide 层无 DescriptionEntityIdentity 消费方。模型内部（同文件 :312-320）identity 折叠与前缀匹配保持分层的语义分叉已固化，UI 呈现取舍无测试或注释认领。
- **建议**：在 analysis 接线层补一个 namespace("a::b") 用例明确 UI 取舍，或注明"与 xmake 上游歧义一致，由 UI 层裁决"。

### 2.3 功能完善度（completeness，21 条）

#### CMP-01 resolution 证据管线大面积未接线：5 个解析源、3 个投影、3 个 outcome 变体生产零调用
- **严重度**：高（factual）｜**涉及模块**：语义解析α（resolution/modules）
- **证据**：grep -rln 5 个解析源（DescriptionEntityGraph/DescriptionScopeApiRegistry/RuntimeApiCatalog/RuntimeInstanceMember/ModuleExportSurface ResolutionSource）src/main 零命中（仅各自 *Test.kt 与 PureSemanticModelDependencyGuardTest）；符号级核对这些文件的 10 个 Request/Evidence 在 src/main 除定义外仅被 DirectMemberRuntimeInstanceSourceQuery.kt、RuntimeInstanceCallableMemberProjection.kt、ModuleFunctionMemberCandidateProjection.kt 引用，而三者自身也无生产接线；XMakeResolutionOutcome 的 InstanceMember/DescriptionEntity/RuntimeCatalogReference 三变体生产零构造（构造仅 LuaLexical 与 SandboxBinding，及测试）；生产装配唯一入口 CallSemanticQuery.kt:51 与 IdentifierSemanticProjection.kt:39 调 LuaLexicalPrefixResolutionOutcomeProjection.project 且传单元素列表；XMakeResolutionSourceUniverse.Complete 生产从未构造（仅测试构造，生产仅模式匹配 XMakeResolutionComposer.kt:35）。
- **建议**：把描述域/runtime catalog/instance/导出面通道接到合成入口（兑现多源设计），或删掉预备文件与 outcome 变体，不留"注册了没接通"的静态脚手架。
- **复核 nuance**：LuaLexicalPrefixResolutionOutcomeProjection.kt:11-14 注释自述 deliberately partial、其余源"仍需自己的 proven producers"——部分接线是有意的阶段性设计，但不改变上述通道零生产调用点的事实。

#### CMP-02 XMakeExecutionContextDerivation.derive() 及整条执行上下文消费链生产零调用
- **严重度**：高（factual）｜**涉及模块**：语义解析β（context/imports）
- **证据**：grep "derive(" src/main 仅定义 XMakeExecutionContextDerivation.kt:25；XMakeExecutionContext 唯一生产构造在 derive 内（:32）；消费方 ContextualRuntimeApiCatalogProjection.project（ContextualRuntimeApiCatalogKnowledge.kt:31-34）src/main 零调用（唯一调用测试 :228）；XMakeFileRole 在 analysis 包内仅被该链引用；XML/配置零命中排除反射接线；下游 RuntimeApiCatalogResolutionSource.kt 亦未接线。
- **建议**：由 owner 决策——接线上层调用，或删除/明确标注为预留。
- **复核修正**：RuntimeApiCatalogResolutionSource.kt 中并无同名类，实际符号为 RuntimeApiCatalogResolutionRequest(:7)/Evidence(:12)，同样仅测试调用——"下游亦未接线"方向正确、类名与实际不符。

#### CMP-03 约 1245 行生产代码是零生产消费"契约岛"，守卫把死代码固化为设计目标，真实解释器另写平行手写栈
- **严重度**：高（factual）｜**涉及模块**：总体架构与认知模型
- **证据**：grep 'PointStateProducer' src/main 仅 4 处 internal object 声明（复核修正：非 3 处），src/main 无任何引用、调用全在测试；DescriptionScopeReducer.kt:71 生产内调用方为 DescriptionScopePointStateProducer.kt:16（复核补充：DescriptionScopeCallbackReturn.kt:15 也直接调用，但链入口顶端仍唯一）；ResolutionSource 家族多源/投影被守卫断言"不得有生产消费方"（PureSemanticModelDependencyGuardTest.kt:793/:1102/:1162/:1313/:1392/:1543/:2400，复核修正行号）；真实入口 XMakePsiDomainInterpreter.kt:57 `private val openFrames = ArrayDeque<OpenDescriptionFrame>()` 手写嵌套栈（:190/:217、:227 起手写 closeMatchingDescriptionFrame），与 reducer 语义（DescriptionScopeReducer.kt:124-196）平行实现且已接线；相关 14 文件实测 1251 行。
- **建议**：二选一——把 XMakePsiDomainInterpreter 切到 reducer 流水线并接通 ResolutionSource 家族，或删除未接线机制与守卫断言，避免同一领域逻辑两套实现。

#### CMP-04 PsiDomainContextQuery.file()/DomainFileProjection 无独立生产消费者（9 行纯 DTO，数据 FileScope 已完整提供）
- **严重度**：中（factual）｜**涉及模块**：语义解析β（context/imports）
- **证据**：grep -rn "PsiDomainContextQuery.file(" src 唯一命中测试 PsiDomainContextProjectionTest.kt:122；DomainFileProjection.kt 9 行纯 DTO；FileScope.kt:14-19 同时公开 fileIdentity 与 regions，PsiDomainContextQuery.kt:26-27 即从其取数；regions() 有生产调用（XMakeLuaFoldingBuilder.kt:32、XMakeDomainStructureViewElement.kt:56、PsiApiLookupContext.kt:41），file() 在生产仅被同文件 regions()（:32）内部转发调用。
- **建议**：删除 file()/DomainFileProjection 或补真实消费者（regions() 直接读 modelInternal(file).regions；需同步 PureSemanticModelDependencyGuardTest rootFiles 白名单与 FileScopeTest.kt:96-116）。
- **复核修正**："生产代码零调用"字面不准确——fileIdentity 字段生产零消费、转发只取 .regions；准确说法是"无独立消费者"。

#### CMP-05 includes 引用的 getRangeInElement 对长括号字符串（[[...]]）越界一个括号字符
- **严重度**：中（factual）｜**涉及模块**：xmake IDE 层
- **证据**：XMakeIncludePsiReference.kt:18-19 `TextRange.create(1, string.textLength - 1)` 硬编码 1 字符引号边界；解析端 LuaStaticStringLiterals.kt:25-28/61-86 明确支持长括号；数值核算：includes([[first.lua]]) 当前 range 覆盖 `[first.lua]` 而非 first.lua（正确应为 TextRange(2,11)），[==[...]==] 错位更宽；XMakeIncludeReferenceTest.kt:34-44 只断言 resolve/canonicalText 未覆盖 range（全仓 rangeInElement 断言仅 2 处且测的是 LuaIdentifier 引用）。
- **建议**：按实际 opener/closer 长度计算 range（可让 LuaStaticStringLiterals 暴露内容边界），并补 rangeInElement 断言测试。

#### CMP-06 DSL 组约 15 文件/约 1300 行"契约载体"与机制零生产消费者（仅测试引用）
- **严重度**：中（factual）｜**涉及模块**：描述与脚本 DSL
- **证据**：逐符号 grep 核验：scope 状态机链（DescriptionScopeFlow/PointStateProducer/CallPointStates/CallbackReturn——仅 Effect/Extent 被 PsiDescriptionScopeCallResolver 实际使用）、root-call/scope-API 两种注册流（main 无构造点）、DescriptionPolicyFacts 大部分类型、project 的 DescriptionRootContributionApplicability.kt 与 DescriptionIncludeRootNamespaceFacts.kt 整文件、script 侧四文件、ScriptEnvironmentBindingPointStateProducer、ModuleImportBindingFactsProjection 扩展函数、LifecycleContract 9 类型中 6 个，均仅自身文件+测试命中；PureSemanticModelDependencyGuardTest 佐证"契约先行"纪律存在。
- **建议**：若属"契约先行、分阶段接线"，在分支计划文档登记未接线载体与目标接线点；否则接通或删除。
- **复核修正**："DescriptionPolicyFacts 整文件 8 类型全无消费者"过度概括——DescriptionPolicyName(:7)/NameKnowledge(:9) 被 DescriptionPolicyCallObserver.kt:18-19 导入并使用，实为 8 中 6 零消费。

#### CMP-07 XMakeInfo 七个 var 字段无任何读者：刷新管线（每轮 8 个 xmake 子进程）结果写入 write-only holder
- **严重度**：中（factual）｜**涉及模块**：平台粘合与基础设施
- **证据**：XMakeInfo.kt:36-43 恰 7 个 var 字段；写入点 XMakeInfoManager.kt:89-90（targets）、:179-182（architectures/buildModes/platforms/toolchains）、:221/:237（apis）、:261/:277（policies）；production grep 七字段 9 处引用全为赋值（:90 是调用实例方法非读字段）；每轮刷新 4+1+2+1=8 个 xmake 子进程；XMAKE_INFO_TOPIC 唯一订阅者 XMakeRuntimeCatalogService.kt:49 忽略 payload、改经 :72-74 拉 internal state 访问器。
- **建议**：让消费方读 xmakeInfo 或删除字段级镜像（state 记录已含全部所需数据）。
- **复核修正**："全仓零命中"应限定 production（src/test 另有 4 处：XMakeTestCase.kt:57/69/84、XMakeRuntimeCatalogServiceTest.kt:147）；基线 holder 尚有内部 fallback 读者（基线 XMakeInfoManager.kt:152-160），纯 write-only 是本分支引入的状态。

#### CMP-08 inspection 描述文件名不符平台查找约定，设置页描述加载不到
- **严重度**：中（factual）｜**涉及模块**：平台粘合与基础设施
- **证据**：plugin.xml:99 shortName="XMakeUnresolvedSymbol"、实现类未覆写 getShortName；用 CLion 2026.2 发行包 javap 取证：InspectionEP.getShortName()=shortName 属性（InspectionEP.java:62-67）、InspectionProfileEntry.getShortName()=类名 trimEnd("Inspection")（:349-365）——两路均得 "XMakeUnresolvedSymbol"；InspectionToolWrapper.getDescriptionStream() 读 `inspectionDescriptions/<shortName>.html`（字节码 recipe 取证），实际文件 XMakeUnresolvedSymbolInspection.html 永不会被命中；未声明 staticDescription、fallback getDescriptionFileName 默认 null（InspectionProfileEntry.java:533-535/552-569）。
- **建议**：把描述文件重命名为 XMakeUnresolvedSymbol.html（保留 body 内容不变）。
- **复核说明**：设置页实际走 InspectionToolWrapper.loadDescription()（EP shortName 拼 .html），原报归到 tool 层方法仅为 fallback——不影响结论。

#### CMP-09 vendored BSD-3-Clause 代码编入插件二进制分发，唯一许可声明 NOTICE.md 留在源码树不进 jar
- **严重度**：中（factual）｜**涉及模块**：vendored ANTLR adaptor 与遗留删除
- **证据**：src/main/java/org/antlr/intellij/adaptor/NOTICE.md 在 java 源树（非 resources）；build.gradle.kts 全文无打包配置；超证据实证：build/libs jar 含全部 15 个 adaptor class（含 Trees.class）而 unzip -l | grep -icE 'notice|license' = 0，distribution zip 与 processResources 输出亦无；全 src 树 grep 'BSD' 仅 NOTICE.md:4 与 Trees.java:3；Trees.java:14-16 正是"二进制分发须附带版权声明"条款。
- **建议**：将 NOTICE.md（或其内容）复制进 src/main/resources 随 jar 分发，或并入插件文档。
- **复核修正**：根 LICENSE.md 204-260 有 SUBCOMPONENTS 第三方段（LuaJIT/Lua MIT），"无第三方声明段"字面不准确——但确无 ANTLR adaptor/BSD-3-Clause 条目，实质成立。

#### CMP-10 两个生产 observer（add_imports / policy）零生产消费者，boundary 把"无消费者"锁死为契约
- **严重度**：中（factual）｜**涉及模块**：测试③（analysis: 其余）
- **证据**：grep 两 observer 名 src/main 仅命中各自定义文件；组合点 ImportDeclarationCollector.kt:39-56 直接内联组合 PsiPlainXMakeCallEligibility+OwnerScopeGate+ModulePathExtractor 不经 observer；DescriptionAddImportsCallObserverBoundaryTest.kt:84-105 与 PsiDescriptionPolicyNameExtractorBoundaryTest.kt:108-120 断言 "must remain without production consumers"；对照组 DescriptionIncludesCallObserver 有真实生产消费链（StaticDescriptionIncludeSelectionProducer.kt:107、XMakeIncludeReferenceResolver.kt:37）。
- **建议**：接通消费方（如同 ImportDeclarationCollector 的组合点）或移除这两个 observer，避免交付带锁定断言的死代码。
- **复核修正**：对照组白名单实为 4 文件（含 Producer 自身），直接消费 Observer 的是 2 个文件；消费的是 Observer/Knowledge 类型而非 Observation data class——对照实质不变。

#### CMP-11 description/script 组成批零消费模型类，测试把未接线状态固化为长期契约
- **严重度**：中（factual）｜**涉及模块**：测试⑤（description/script）
- **证据**：六处测试含 "must remain zero-consumer / zero-consumer prerequisite" 断言（DescriptionPolicyFactsBoundaryTest.kt:139、DescriptionIncludeRootNamespaceFactsBoundaryTest.kt:58、DescriptionScopeCallPointStatesBoundaryTest.kt:151、ModuleImportLoadStatusBoundaryTest.kt:21、ModuleImportLoadSourceFactsBoundaryTest.kt:26、ScriptEnvironmentMutationPointStatesBoundaryTest.kt:88/:105）；逐符号 grep 核对 ModuleImportLoadStatus、DescriptionPolicyCallExecutionSequence、ModuleExportFunctionMergeProjection 等均仅出现在定义自身文件。
- **建议**：若为分阶段接线预埋，在模型 KDoc/测试描述统一声明目标接线点与里程碑；否则合并前砍掉未接线部分。
- **复核修正**：DescriptionScopeFlow 被同 owner 的 DescriptionScopePointStateProducer 消费（非"仅自身文件"），但 Producer 自身零外部消费者、整链断头，"零外部消费者"定性不倒。

#### CMP-12 转义覆盖缺口：含转义短字符串的 contentText 行为无测试钉住，\ddd/\xXX/\u{...}/\z 全组零覆盖
- **严重度**：中（factual）｜**涉及模块**：测试⑥（lua）
- **证据**：LuaStaticStringLiteralsTest.kt（76 行）唯一转义相关断言在 44-52（拒绝转义输入），contentText 仅 happy path（16-28）与动态/嵌套拒绝（30-35）；生产 contentText 对短字符串仅去引号不解码（LuaStaticStringLiterals.kt:12-20、unquoteShortString :39-44）；contentText 是 import 路径解析入口（ImportModulePathParser.kt:19）；全测试树 grep 四种转义形态零命中。若未来把 contentText "修复"为解码转义，现有测试不会变红。
- **建议**：补含转义短字符串（"a\nb"、"\65"、"\u{41}"、"\z"）的行为钉住断言，明确"只去引号不解码"契约；顺带覆盖 exactLongBracketContentText 的 \r\n 首换行分支。
- **复核修正**：该分支实际位于 LuaStaticStringLiterals.kt:73-84（文件共 89 行，原引 106-112 不存在）。

#### CMP-13 Find Usages 与 Rename 惯常扩展点 0 注册（引用已可跳转，回退纯文本行为）
- **严重度**：中（factual）｜**涉及模块**：总体架构与认知模型
- **证据**：plugin.xml:68-99 为新语言恰好 22 项注册；grep findUsagesProvider|refactoringSupport|elementManipulator|gotoSymbolContributor|renameInputValidator|usageTypeProvider 于 plugin.xml = 0（全库 src/ 含代码层亦 0）；引用已接线（plugin.xml:96 psi.referenceContributor + XMakeReferenceContributor.kt:11-22、plugin.xml:97 declarationProvider + XMakeDeclarationProvider.kt:8、XMakePsiReference.kt:53）。
- **建议**：后续迭代补 lang.findUsagesProvider 与 rename 支持（引用模型已就绪，接线成本低）。

#### CMP-14 LuaDialectProfile 及 4 个 value-class ID、Knowledge、FeatureSupport 共约 88 行零生产消费者
- **严重度**：低（factual）｜**涉及模块**：Lua语法层
- **证据**：src/main 仅命中定义文件自身，其余全在测试；grammar 仅单一词法无任何 dialect 分支（src/main 排除定义文件后 grep "dialect" 零命中）；边界测试固化其孤立契约状态（LuaDialectProfileBoundaryTest 钉的是平台中立与"根包只允许暴露该文件"）。
- **建议**：preview 阶段保留可辩护，但接线（如 parser/highlighter 按 dialect 切换）落地前不扩面；短期不接建议移出主源码集。

#### CMP-15 官方 import 选项 nocache 未纳入任何导入观察/语义模型
- **严重度**：低（factual）｜**涉及模块**：语义解析γ（catalog/query/其余）
- **证据**：官方 module.lua:455 注释列 8 项选项（:384/:393 有实现，仅控制模块缓存）；ImportCallOptionsParser.kt:31-39 与 :109-118、ImportCallOptions.kt:6-14、ScriptImportRequestOptionFacts.kt:24-32 均只覆盖 7 项（else 静默丢弃未知键）；src/** 仅 ModuleImportSpec.kt:5 KDoc 提及 nocache not represented。
- **建议**：如无明确排除理由，纳入选项观察面，或在注释中说明不建模理由（ModuleImportSpec.kt:4-5 已有部分说明，采纳时以此为准）。

#### CMP-16 catalog 四投影构成的 runtime 导出管道终点零消费者，整条链未接入任何 IDE 功能
- **严重度**：低（factual）｜**涉及模块**：语义解析γ（catalog/query/其余）
- **证据**：grep 核对 RuntimeApiCatalogCandidates/RuntimeApiCandidateContextFacts 包外零引用，ContextualRuntimeApiCatalogKnowledge/RuntimeInstanceMemberAvailabilityKnowledge 包外仅 resolution 三个未接线文件；两个入口投影 project() 在 src/main 零调用；PureSemanticModelDependencyGuardTest.kt:1151-1165（及 :1543 同款）显式断言 "zero production consumers"——有意锁定为预留状态。
- **建议**：在 catalog 投影注释中标注"消费端待接入"，避免读者误认为已服务用户功能。

#### CMP-17 tab 缩进模式下 depth>1 全部坍缩为 continuation indent，depth≥3 无法表达真实层级
- **严重度**：低（factual）｜**涉及模块**：xmake IDE 层
- **证据**：XMakeLuaBlockIndentation.kt:100-107 tab 分支 `if (depth == 1) Normal else Continuation` 丢弃 depth，空格分支按 depth*indentSize() 精确——两分支不对称；平台 Indent.getContinuationIndent() 无深度概念（sources jar 核实），有精确工厂 getIndent(Type, spaces, ...) 可替代；depth≥3 可达（DomainRoot.Namespace 递归 + CONFIGURATION 再 +1）；渲染层 depth2 与 depth≥3 返回相同实例、引擎无从区分。
- **建议**：tab 分支改深度感知工厂，或注释记录该近似。

#### CMP-18 【正向确认，无需行动】8 个被删遗留文件全部有新架构替代、plugin.xml 与全库无残留引用
- **严重度**：低（factual）｜**涉及模块**：vendored ANTLR adaptor 与遗留删除
- **证据**：8 项旧→新映射逐一核实（completion→XMakeCompletionContributor plugin.xml:80、lexer→ANTLR 生成 LuaLexer+ANTLRLexerAdaptor LuaParserDefinition.kt:47、highlighter/factory、tokenTypes、file、parser/parserDefinition，注册位置 plugin.xml:68-74/80 均吻合）；git grep io.xmake.file 零命中；实际删除 10 文件/781 行（比清单多 XMakeLuaFileType/Language，同样有替代）。

#### CMP-19 DSL 存在七个零使用的死 API
- **严重度**：低（factual）｜**涉及模块**：测试④（ide/DSL 框架）
- **证据**：grep 七符号（nearestIdentifier、allShownStartWith、showsWhere、hidesWhere、errorContaining、warningContaining、targetTextContains）于 src/test/kotlin（除定义文件）均为 0（并经更严格全量 grep 确认仅出现定义行）；定义 IdeScenarioDsl.kt:317-326/476-489/597-600/639-645。
- **建议**：删除七个零使用成员；nearestIdentifier 距离算法若保留应与两处测试内复制版合并为唯一实现。
- **复核修正**：对照项数字有出入（documentStartsWith 1 个消费文件非 2、atCaret 3 个非 5），不影响七个为零的结论。

#### CMP-20 长字符串/长注释 level 扫描的负例缺失
- **严重度**：低（factual）｜**涉及模块**：测试⑥（lua）
- **证据**：LuaLexicalTextSupportTest.kt:146-157 仅 [==[content]==] happy path（isInsideLongBracketString 全测试仅此一处引用）；对照注释侧 LuaLexicalTextTest.kt:130-144 覆盖 level 匹配；生产 matchesLongBracketCloser（LuaLongBracketTextScanner.kt:136-148）严格按 equalsCount 匹配。
- **建议**：给 isInsideLongBracketString 补 '[==[ has ]=] inside ]==]' 负例，与注释侧对齐。
- **复核补充**：注释侧测试钉力也弱（实现错误地接受任意 ]…=…] 时两断言点结果相同）——文本扫描层 level 语义两侧都没有强负例，缺口略大于描述。

#### CMP-21 无括号长字符串调用形态 f[[x]] 未覆盖（grammar 支持 args:string）
- **严重度**：低（factual）｜**涉及模块**：测试⑥（lua）
- **证据**：LuaParser.g4:125-129 `args : '(' explist? ')' | tableconstructor | string`（配合 LONGSTRING 词法 LuaLexer.g4:76）；LuaCallArgumentShapesTest.kt:76-96 仅测 target "app"、target { ... }、target([[long name]])，全测试目录无 target[[...]] 用例（IDE 正则搜索 0 匹配）。
- **建议**：在 stability 用例中补 target[[long name]]。
- **复核修正**：args 规则实际 125-129（原引 123-127 偏 2 行）。

### 2.4 xmake 需求符合度（xmake-fit，10 条）

#### XMK-01 插件读取的 XMAKE_DIR 环境变量在官方 xmake 中不存在（官方为 XMAKE_PROGRAM_DIR）
- **严重度**：中（factual）｜**涉及模块**：语义解析α（resolution/modules）
- **证据**：XMakeModuleSearchEnvironment.kt:16 `System.getenv("XMAKE_DIR")`，:15-18 失败回退 findXMakeInPath() 扫 PATH（:38-48）；在官方源码快照（manifest 2026-07-26）上 grep "XMAKE_DIR" 零命中（另两份更新快照复测同样零命中）；官方环境变量清单 envs.lua:32 为 XMAKE_PROGRAM_DIR；插件 XMakeModuleSearchStrategy（ModuleSearchStrategy.kt，类 :83 起）:98-112 依赖该目录拼 `modules` 与 `core/sandbox/modules/import` 两个搜索根。其余核对良好：XMAKE_MODULES_DIR 置顶顺序、global.directory() 回退链、_find 判定、inherit 接口回退均与官方一致。KDoc 已自声明非官方等价模型，故 medium。
- **建议**：把 XMAKE_DIR 改为官方的 XMAKE_PROGRAM_DIR（或两者都读），已验证对齐的搜索语义在 KDoc 注明来源文件与快照版本。

#### XMK-02 核心 xmake 语义点三源验证全部贴合，但本组没有任何真实 xmake.lua 片段的端到端用例
- **严重度**：中（factual）｜**涉及模块**：测试⑤（description/script）
- **证据**：已验证贴合：DescriptionScopeCallClassifierTest.kt:8-23 的 14 个结构调用 ↔ 官方 interpreter.lua:216-222（自动注册 _end）/:760（namespace_end）+ project.lua:328-600 + 本机 xmake show 导出前缀；import 选项/绑定/合并 ↔ module.lua:455/:259/:302/:577/:608 + table.lua:220（本机 v3.0.9）；生命周期槽 ↔ 官方文档快照 llms_full.txt:41392-41395；add_imports 示例 core.base.task 为官方真实模块（llms_full.txt:83651）。缺口：DescriptionScopeIdTest.kt:16-28（"mýscope"/" target "）、ModulePathTest.kt:8（"Core.Base.JSON"）等大量自造非法形状夹具；本组 grep 'target("' 与 'namespace(' 零命中，无真实片段表征测试。
- **建议**：补少量"真实词汇"表征测试：用官方示例（target/option/namespace/add_imports 片段）走一遍模型构造，锁定真实输入能无损表示；自造精确性夹具可保留。

#### XMK-03 add_requires 的包名字符串参数完全没有值域建模（补全/校验均无）
- **严重度**：中（factual）｜**涉及模块**：xmake 需求符合度
- **证据**：正面：description_builtin_apis 含 add_requires/add_requireconfs/has_package（夹具 JSON 与本机 `xmake show -l apis` 七 family 集合全等）；ConfigurationDomainType 含 PACKAGE（DomainState.kt:33）；script_instance_apis 388 条（package: 前缀 170）。缺口：ide 层 grep add_requires|xrepo|packagename 零命中；补全候选源恰 4 个文件（XMakeApiCompletionSource/XMakeDomainStructuralCompletionSource/XMakeModuleCompletionSource/XMakePolicyCompletionSource），无包名字符串补全或校验路径。
- **建议**：后续为 add_requires/add_requireconfs 首参字符串接入包名数据源（本地 xrepo 仓库索引或 `xmake require` 查询）做补全，并标注补偿来源（ApiModelOrigin 已有枚举位，ApiModel.kt:45-51）。

#### XMK-04 【正向确认，无需行动】结构化补全建模整体贴合 xmake 心智，已验证无注册缺口
- **严重度**：低（factual，正向）｜**涉及模块**：xmake IDE 层
- **证据**：XMakeCompletionProvider.kt:52-77 按上下文分发四条候选来源（策略名/实例方法/import 路径段/core.base.* 模块函数）全部落实；结构入口/收尾与真实 scope API 一致（DescriptionScopeCallClassifier.kt:8-23 + XMakeCodeStyleSettingsProvider.kt:51-59）；块插入处理器（XMakeCompletionInsertHandlers.kt:85-131）属实；全部实现类在仓库有定义。
- **复核修正**：<extensions> 区块实际为 38 个注册条目、35 种扩展点名（非原报 16 个）——数字口径瑕疵，不影响"无注册缺口"结论。

#### XMK-05 【正向确认，无需行动】script 模块/环境与 description 结构域核心建模经官方源码逐条比对一致
- **严重度**：低（factual，正向）｜**涉及模块**：描述与脚本 DSL
- **证据**：7 项声明逐条复核属实（选项集、_super 绑定、anonymous 不绑定、moduleSubpath、inherit 合并与 table.inherit2 精确对应、namespace 回调自动 _end、6 结构域前缀与官方 api 定义一致、set_xmakever/add_moduledirs/add_imports 相符）；基线为 .codex/tmp/xmake-official-sources-current（五快照 module.lua md5 一致）。
- **复核修正**：三处证据位置——anonymous 实际 module.lua:608-610、alias 优先 :508、KnownDescriptionScopeIds 实际文件名 DescriptionScopeId.kt:12-19。

#### XMK-06 单引号原生模块规则（add_rules('module.binary')）被有意排除识别，该类合法模块在补全/导航中完全不可见
- **严重度**：低（factual）｜**涉及模块**：测试①（analysis: modules/resolution）
- **证据**：ModuleFileFinderTest.kt:52-65 断言 findModule 返回 null、ImportModuleFileLookupTest.kt:109-130 断言 isNotVisible；生产 ModuleFileFinder.kt:104 正则硬编码双引号（单引号文件连 LUA_DIRECTORY 回退都没有）；本机 xmake v3.0.9 实测单双引号等价且 module.binary/shared 是真实规则；两测试实跑通过（4+7 用例 0 失败）；缺口未在仓库内文档化。
- **建议**：解析 add_rules 参数时兼收单引号形式（或至少在文档/计划中记录该已知缺口）。

#### XMK-07 root 级 add_imports 的宽容建模在官方无对应语义，且测试未注明
- **严重度**：低（factual）｜**涉及模块**：测试②（analysis: imports/context/query）
- **证据**：本机官方源码 add_imports 仅定义于 target/option/package/rule 四对象（target.lua:3107、option.lua:607；全 core 目录仅 4 处，全局描述域无）；ImportAddImportsLookupTest.kt:72-86 为 target 外裸写 add_imports 建模"应用到 target hook"，类注释无免责（同组 ImportLookupResolvedModuleViewTest.kt:22-23、ImportVisibleNamesTest.kt:8-10 均有明确免责）；其余抽查（inherit 简写、task 域无 add_imports）均有官方证据支撑。
- **建议**：在该测试（或类注释）注明这是插件对非官方写法的宽容行为。

#### XMK-08 verified hook 参数类型推断覆盖面小于官方已声明的 receiver-hook 集合
- **严重度**：低（factual）｜**涉及模块**：测试③（analysis: 其余）
- **证据**：VerifiedHookReceiverTypeResolver.kt:107 注释 "target.before_config and target.after_config are intentionally absent"、:108-199 仅 OPTION/PACKAGE/TARGET/TOOLCHAIN 四域有表；官方 target.lua:3197/:3222 注册 before_config/after_config、modules/private/utils/target.lua:199 以 (target, opt) 调用（:190-193 docstring @param target the target instance）、llms 快照 :84410/:40529/:40841 原型 <function (target)>；测试 VerifiedHookParameterTypeInferenceTest.kt:113-147 固化缺口（rule 域 hook 内 target 参数完全无类型/成员能力，VerifiedHookParameterTypeInference.kt:33-37 对 RULE 返回 null 为唯一入口）。
- **建议**：把官方原型为 <function (target)> 的 hook（含 rule 域全表）纳入 verified 表，文档函数原型即可作证据。
- **复核修正**：llms :84410 属 target 章节（非"rule/target"含混标签）；补充佐证 rule.lua:357、utils/target.lua:197-200。

#### XMK-09 rule 域钩子首参 receiver 不做类型推断（task 域经复核与官方一致、不适用）
- **严重度**：低（factual）｜**涉及模块**：xmake 需求符合度
- **证据**：插件侧 VerifiedHookReceiverTypeResolver.kt:25-26 对 RULE/TASK 直接 return null；官方证据支持 rule 域：modules/private/utils/target.lua:203-208 rule:script("config") 回调以 (target, opt) 调用、rule.lua:326-332 on_config 属 rule script 声明、target.lua:85-87 rule "load" script 以 sandbox.load(on_load, self) 调用。**复核修正**：task 域不适用——task.lua:501-516 的 task:run 以 sandbox.load(on_run, ...) 透传变参、actions/run/main.lua:281 显示首个变参是 opt 选项表，task 域本无 receiver，TASK return null 是与源码一致的保守行为而非缺陷。
- **建议**：在有源码级证据的前提下把 rule 域 on_config/on_load 等加入 VERIFIED_PRIMARY_RECEIVER_HOOK_NAMES_BY_DOMAIN（先与当前 API 表 intersect）；不应纳入 TASK 域。

#### XMK-10 【正向确认】两处已自我声明的保守边界，属已知覆盖取舍而非错误
- **严重度**：低（factual，正向）｜**涉及模块**：xmake 需求符合度
- **证据**：① includes 仅支持相对 .lua 文件与含 xmake.lua 的目录两种形式（StaticDescriptionIncludeSelectionProducer.kt:168-183 对 @/通配/绝对路径/{rootdir} 返回 null、:133-136 降级 Partial，注释 :70-72 明示；官方 interpreter.lua:1769-1830 支持通配与 @builtin）——保守降级不误报；② import 选项建模官方 8 项中的 7 项、仅缺 nocache（ModuleImportSpec.kt:9-18，注释 :4-6 如实声明；官方 grep 实测 8 项，nocache 仅 :384/:393 缓存判定，不影响 :508 绑定与 :515-518 查找路径）。
- **建议**：includes 通配展开可用项目内 glob 扫描补齐（保持只读）；nocache 保持现状，仅需在文档中与其它边界并列。

### 2.5 架构优雅（architecture，10 条）

#### ARC-01 xmake 语义层 29 处反向 import intellij 粘合层，与门面下行 import 构成层间双向依赖；守卫用豁免清单把违规合法化
- **严重度**：高（factual）｜**涉及模块**：总体架构与认知模型
- **证据**：grep 'import io.xmake.lang.intellij' src/main/kotlin/io/xmake/lang/xmake/ 共 29 行/23 文件（复核精化：25 处在 analysis、4 处在 xmake/ide/completion），例 XMakeMemberCallResolver.kt:9-10、ProjectBackedXMakeTypeLookup.kt:9-11；反方向 XMakeProjectSemantics.kt:8-29 import 18 个 xmake.analysis/catalog 符号（复核修正：非 12）；XMakeApi 为平台层 @Service(PROJECT) light service（XMakeApi.kt）且继承 XMakeProjectSemantics——语义层依赖向上 service-locator；守卫 platformNeutralSemanticRoots()（PureSemanticModelDependencyGuardTest.kt:3028-3046）不含 xmake/analysis 整目录，:3048-3054 显式剔除 ProjectApiIndex.kt（该文件 :3-5 直接 import 平台 service，不剔除即违规）——豁免而非修复；干净方向核实：lua→xmake 0 处、lang→io.xmake.utils 0 处、io.xmake.project→lang 为接口实现方向正确。
- **建议**：把 XMakeProjectSemantics 的抽象契约（或提炼接口）下沉到 xmake 层，intellij 层只保留 light service 与组装，让 analysis 文件依赖抽象而非向上 service-locator。

#### ARC-02 守卫测试元层膨胀：142 文件/19607 行（占新增测试 33%、相当于生产 Kotlin 的 69%），风格禁词焊死在测试里
- **严重度**：高（factual）｜**涉及模块**：总体架构与认知模型
- **证据**：git diff 文件名 grep 统计 guard|boundary 的 src/test 文件 142 个、HEAD 总行数 19607（占新增 src/test 58934 行的 33.3%、新增生产 Kotlin 28278 行的 69.3%）；PureSemanticModelDependencyGuardTest.kt:672-681 逐字断言 XMakeResolutionOutcome.kt import 集合、:766-780（复核修正行号）禁 nullable/sort/distinct/'enum class'/'Map<'/'when (result.value)'、:831-836 禁 '?:'/'== null'/'!= null'、:1012 禁 "catch ("、data class 禁令另见 :428/:704；文件同时确有真依赖方向守卫（:709-728 消费者扫描、:730-746 反向依赖、:683-700 禁平台 import）。
- **建议**：保留依赖方向类守卫，删除 import 集合逐字断言与风格禁词断言，改粗粒度规则，降低演进摩擦。

#### ARC-03 语义层与平台粘合层包级互指（sem-α 组内证据）
- **严重度**：中（factual）｜**涉及模块**：语义解析α（resolution/modules）
- **证据**：5 个语义层文件 import io.xmake.lang.intellij.project.facade（XMakeIdentifierResolver.kt:6、XMakeImportedModuleMemberResolver.kt:8、XMakeMemberCallResolver.kt:9-10、XMakeCallKnownnessRules.kt:3、QualifiedApiSelectorResolution.kt:10-11）；反方向 XMakeProjectSemantics.kt:9-29（复核修正行号）import 16 个 xmake.analysis 符号；全量 xmake.analysis→intellij 实际 25 条 import/16 文件；语义层无自有端口接口，直接以 api: XMakeApi 参数消费平台层 concrete 类；单 Gradle 模块（settings.gradle.kts:3 仅 clion-debug），属包约定边界而非构建层。
- **建议**：把 resolver 所需的门面端口（或瘦接口）定义移入 io.xmake.lang.xmake.analysis，intellij 层实现；至少先把 xmakeApi 扩展改为调用方注入。
- **复核 nuance**：docs/architecture/lang-boundaries.md:113/:114 把部分 analysis 子 owner 定位为 IntelliJ-facing、:58/:174 记录该收敛为既定现状——双向耦合是文档可见的设计现状而非隐蔽违规，实施需同步更新边界文档。

#### ARC-04 语义层反向依赖 ide 层：analysis/query/highlighting 直接 import 并返回 ide.highlighting 的枚举与数据类
- **严重度**：中（factual）｜**涉及模块**：xmake IDE 层
- **证据**：IdentifierHighlightQuery.kt:14-15 import io.xmake.lang.xmake.ide.highlighting 的 Kind/Semantics、:20 签名与 :36-40 返回 ide 层数据类（同文件 :16 还把 analysis 自己的 IdentifierClassificationKind 别名区分）；定义于 ide/highlighting/IdentifierHighlightSemantics.kt:5-34；grep 证实为 ide 包唯一非 ide main 消费者（analysis 对 ide 的全部 import 仅此两行）。
- **建议**：把两个类型下沉 analysis（语义分类 vocabulary），ide 层只保留 kind→TextAttributesKey 映射。
- **复核 nuance**：IdeTestOwnerMirrorBoundaryTest.kt:584-676 有意把类型钉在 ide 层并把旧 semantics 包名列为 retired；git 历史显示该文件自本分支首提交即在 ide.highlighting、仓库内并无实际迁移提交——批评与该边界测试意图相悖，实施需同步改写测试。

#### ARC-05 多个"守卫"测试以 grep 生产源码文本代替行为断言：正向钉死具体实现串（重命名即碎）、负向只匹配一种写法（换等价 API 即失效）
- **严重度**：中（factual）｜**涉及模块**：测试④（ide/DSL 框架）
- **证据**：CompletionReceiverHotPathGuardTest.kt:30-33 必须含 "instanceMethodAccessResult(inferredType.instanceType.value)"（生产源码 CompletionReceiverResolver.kt:145 逐字命中）、:26-29/:34-37 禁单一写法；XMakeFormattingPackageBoundaryTest.kt:115-133（含 "private val delegate = LuaFormattingModelBuilder("）；SyntheticNavigationBoundaryTest.kt:49-77（:68-72 连续 4 条实现细节串）与 :101-129（ignoreCase 禁 "fullName"/"generation" 等通用词）；XMakeStructureViewFactoryBoundaryTest.kt:17-73（startsWith("class Lua") 只匹配一种声明写法）；DiagnosticPresentationBoundaryTest.kt:13-42；XMakeReferenceContributorBoundaryTest.kt:99-118（全树正则断言唯一消费者）/:209-216（assertEquals 钉死类方法集+空字段集）。
- **建议**：可行为化的改行为测试（如真实补全触发验证热路径）；确需静态约束的（EP 形状）保留反射断言；删除逐字符串 contains 断言。

#### ARC-06 description/script 组 17% 代码（11 个 BoundaryTest/1389 行）执法源码形态，同类禁词扫描做法不一致
- **严重度**：中（factual）｜**涉及模块**：测试⑤（description/script）
- **证据**：11 文件 1389 行 / 8136 行 = 17%（实测）；禁词扫描不一致：剥注释一套（DescriptionAddImportsFactsBoundaryTest.kt:90-93 词边界正则、DescriptionPolicyFactsBoundaryTest.kt:60-62 裸 contains）vs 原文一套（ModuleImportLoadSourceFactsBoundaryTest.kt:33-36、ModuleImportLoadStatusBoundaryTest.kt:27-35、ScriptEnvironmentMutationPointStatesBoundaryTest.kt:191-201 禁 "alias"/"modulePath"、DescriptionScopeCallPointStatesBoundaryTest.kt:328-330 禁 "Any"——注释出现即失败）；DescriptionPolicyFactsBoundaryTest.kt:63-87 把 toSet/sortedBy/distinct/typealias/Facade 列为生产文件禁词（合法加一次 .distinct() 即打破）。
- **建议**：统一禁词扫描为剥注释后扫描（或全部声明"含注释也禁"），禁词从普通单词收窄到符号级模式。
- **复核修正**：不一致实为三档（剥注释+词边界、剥注释+裸 contains、原文+裸 contains），程度比原发现更深。

#### ARC-07 【正向确认，无需行动】vendor 整份 adaptor 源码而非引 maven 包的取舍经三项实证成立
- **严重度**：低（factual，正向）｜**涉及模块**：vendored ANTLR adaptor 与遗留删除
- **证据**：① Maven Central 仅 0.1 一个版本（2019-01-18）；② CLion 2026.2 的 WriteCommandAction 为 public final class（反编译核实）——上游 0.1 匿名子类写法必然编译失败，NOTICE.md 理由属实；③ 运行时仍 maven 引 antlr4/antlr4-runtime 4.13.2（build.gradle.kts:54-55），只 vend 平台粘合层边界正确；附带 jcip 依赖由平台 jar 传递提供；代码保真度：15 文件中 12 个与上游逐字节一致、3 个改动与 NOTICE.md 声明完全吻合、无未声明修改。

#### ARC-08 纯 xmake 语义测试的边界执法辅助位于平台粘合层 intellij.boundary 包，测试依赖方向与生产层宣称分层相反
- **严重度**：低（taste）｜**涉及模块**：测试⑤（description/script）
- **证据**：11 个纯语义测试（description 4 + script 7，grep 精确计数）import io.xmake.lang.intellij.boundary.*；BoundaryTestSupport.kt:8 位于 src/test/.../intellij/boundary/；生产红线存在（lang-boundaries.md "pure xmake.* must not depend on com.intellij.*, intellij.*, or ide.*"，生产目录 grep 零匹配）；全部依赖在 src/test，不污染生产。
- **建议**：把 BoundaryTestSupport 迁到语言无关的测试支撑包（如 io.xmake.lang.test.boundary，与既有 test.dsl 同构）。
- **复核 nuance**：该位置是文档明文批准的约定（lang-boundaries.md 测试镜像准则原文"Shared boundary-test filesystem/source scanning helpers live under io.xmake.lang.intellij.boundary"）——发现实为挑战该约定，"红线被反向打破"表述力度偏强。

#### ARC-09 ConfigurationDomainTypeKeywords.kt 让纯 description scope 层生产代码反向依赖 xmake.analysis 枚举，边界测试未设禁令；测试命名/放置错位
- **严重度**：低（factual）｜**涉及模块**：测试⑤（description/script）
- **证据**：ConfigurationDomainTypeKeywords.kt:3 import analysis.context.ConfigurationDomainType（DomainState.kt:30）；DescriptionScopeCallPointStatesBoundaryTest.kt:80-96 禁导入清单仅 com.intellij/lang.intellij/lang.lua/lang.ide/utils.info 五前缀，默许 analysis（对照 :277-288 同包他文件禁了该前缀；PureSemanticModelDependencyGuardTest 同未禁）；docs/audits 无已声明豁免；XMakeConfigurationDomainTypeTest.kt 位于 description/scope 测试包却测 analysis 枚举扩展、以被测枚举命名而非被测扩展。
- **建议**：在架构文档或边界测试中显式声明"description→analysis 仅允许该关键字映射"豁免，或把映射移回 analysis 层（其全部生产消费方均在 analysis 层：ProjectApiModelComposition.kt:11 等）。
- **复核补充**：同包 XMakeConfigurationEntryCall.kt:3 与 XMakeDescriptionDomainRules.kt:3 也反向依赖同一枚举，豁免面更大。

#### ARC-10 源码文本镜像断言谱系脆弱（系刻意架构守卫风格，taste）
- **严重度**：低（taste）｜**涉及模块**：测试⑥（lua）
- **证据**：LuaNameVisibilityResolverHotPathGuardTest.kt:41-45 断言含 16 空格精确缩进的跨行文本；LuaCallSyntaxOwnerBoundaryTest.kt:100-117 精确 import 集合 + @RequiresReadLock==1 + checkCanceled>=4（"禁 catch(" 在同方法 :133）；LuaLiveTemplateBoundaryTest.kt:90 钉死模板数 9；LuaGrammarContractTest.kt:39-58 五个 SHA-256 钉死序列化 ATN/词表（:27-32 还钉规则索引）；LuaFormattingPackageBoundaryTest.kt:70-81 windowed(n).count 滑窗计数（写法绕、等价简单计数）。全库 22 个 *OwnerBoundaryTest、103 个 readString 测试文件佐证"已成体系"。
- **建议**：保留守卫意图的前提下统一收敛为少数共享断言 helper，降低逐文件重复。

### 2.6 用词优雅（wording，5 条）

#### WRD-01 resolution 包核心概念 Source 与 Evidence 两套名字，文件名与内部类型名系统性错位
- **严重度**：中（factual）｜**涉及模块**：测试①（analysis: modules/resolution）
- **证据**：6 个生产文件均为 `*ResolutionSource.kt` 但内部类型叫 `*ResolutionEvidence`（SandboxBindingResolutionSource.kt:31、RuntimeApiCatalogResolutionSource.kt:12、RuntimeInstanceMemberResolutionSource.kt:12、ModuleExportSurfaceResolutionSource.kt:11、DescriptionScopeApiRegistryResolutionSource.kt:11、DescriptionEntityGraphResolutionSource.kt:22）；泛型载体 ResolutionSourceEvidence.kt:3 为第三词形；测试文件名沿用 Source 而调用 Evidence（RuntimeApiCatalogResolutionSourceTest.kt:15/:22）；贯穿 3954 行 resolution 测试。
- **建议**：统一术语——文件改名 `*ResolutionEvidence.kt` 或类型改名 `*ResolutionSource`，全包一致。
- **复核补充**：包内另有两个 LuaLexical*ResolutionSource 文件名与类型一致（发现声称"6 个错位"无误，未提这两个一致的文件）。

#### WRD-02 NOTICE.md 对 vendor 裁剪范围的记录不完整、且一处技术描述不准确
- **严重度**：低（factual）｜**涉及模块**：vendored ANTLR adaptor 与遗留删除
- **证据**：上游 0.1 sources jar 共 27 个 java 文件、vendor 只带 15 个；IdentifierDefSubtree 与整个 xpath 包未带入且 NOTICE.md 未提及（复核修正：xpath 包为 9 个文件而非 8 个）；NOTICE.md:15-16 称被删的 getContext() 覆写 "always returned null" 失准——上游实现走 SymtabUtils.getContextFor（SymtabUtils.java:43-52），非根路径会抛 ClassCastException，null 仅根节点或父链遇 PsiErrorElement（:48-50）时返回。
- **建议**：NOTICE.md 补一句"未 vendor：IdentifierDefSubtree、xpath 包"，把 "always returned null" 改为"在本插件的 PSI 中不可达/无意义"。

#### WRD-03 测试风格混用：JUnit3 风格 430 类 vs JUnit4 @Test 6 文件，两文件混用两套导入
- **严重度**：低（factual）｜**涉及模块**：测试⑦（intellij/catalog/language/资源）
- **证据**：git ls-files 450 个测试文件；grep TestCase()/XMakeTestCase() 风格 430、import org.junit.Test 6 个（数量吻合）；PolicyValueSchemaTest.kt:4-7 与 XMakeInfoTest.kt:3-5 同文件并存 junit.framework 断言与 org.junit 导入。
- **建议**：统一为一种风格（向多数派 TestCase 靠拢成本最低），断言导入统一到单一来源。
- **复核修正**：org.junit 侧仅 @Test 注解导入而非断言导入（JUnit3 断言 + JUnit4 注解的同文件混用）；XMakeRuntimeFixtureTest.kt:8-10 不混用（原报归属有误）。

#### WRD-04 同一 ide 包内实现类命名在 XMake* 与 XMakeLua* 之间摇摆
- **严重度**：低（taste）｜**涉及模块**：测试⑦（intellij/catalog/language/资源）
- **证据**：PluginXmlLangExtensionPointBoundaryTest.kt:57-78 期望清单并存 XMakeAnnotator(:58)/XMakeCompletionContributor(:60)/XMakeFileType(:62)/XMakeASTFactory(:63) 与 XMakeLuaBraceMatcher(:64)/XMakeLuaFoldingBuilder(:66)/XMakeLuaQuoteHandler(:70)/XMakeLuaEnterBetweenBlockDelimitersHandler(:61)/XMakeLuaSyntaxHighlighterFactory(:71)/XMakeLuaLiveTemplateContext(:73)；ide/typing 4 类全带 Lua 而 annotation/completion 不带，同一包两套前缀并存。
- **建议**：择一约定（语言级组件统一 XMake*，或仅纯 Lua 语义复用件保留 Lua 字样）并统一改名。
- **复核 nuance**：BraceMatcher/QuoteHandler 是通用 Lua 件绑定 XMakeLanguage 的适配器、带 Lua 有语义依据；FoldingBuilder/LiveTemplateContext 非纯 Lua 复用件却带 Lua，说明无统一规则。

#### WRD-05 平台 UI 层三种命名并存：lua/editor、xmake/ide、intellij，守卫还封禁已退役的第四种 io.xmake.lang.ide.
- **严重度**：低（factual）｜**涉及模块**：总体架构与认知模型
- **证据**：三目录并存且子目录高度对应（lua/editor 8 子目录/18 kt vs xmake/ide 12 子目录/63 kt，completion/formatting/highlighting/navigation/reference/template/typing 双方均有）；PureSemanticModelDependencyGuardTest.kt:21 将 'import io.xmake.lang.ide.' 列为禁用前缀；git 历史补证该名字曾存在（3c4df3eae 等提交添加 io/xmake/lang/ide/ 文件）后由 f3aa8cbc9/d3c173807/895572a31 等迁移删除。
- **建议**：统一为一个词（建议 xmake 层与 lua 层同用 editor 或同用 ide），文档写明 intellij 专指粘合层。

### 2.7 认知模型优雅（model-elegance，9 条）

#### ELG-01 ResolutionSource 证据体系过度工程化：4 层嵌套 + 5 份恒真身份校验 + 不可达死分支 + 从未多源的 universe
- **严重度**：高（factual）｜**涉及模块**：语义解析α（resolution/modules）
- **证据**：ResolutionSourceEvidence.kt:3-32 Evidence>Knowledge>CompleteResult>value 四层嵌套；5 个包装类（SandboxBindingResolutionSource.kt:10-112 等，行号区间逐一核实）各复制约 27 行 requireSlotIdentity/requireCandidateIdentity/requireEvidenceIdentity（4 处逐字同构、SandboxBinding :80-110 同模板），require(result.value === request.slot) 恒真——4 个类直接以 request.slot/candidate 同一引用构造 Match（RuntimeApiCatalog.kt:34 等），SandboxBinding 经 identity == 比较恒真亦成立；生产者 when 只产 Applicable（LuaLexicalDeclarationResolutionSource.kt:20-37 三分支全 Applicable），消费者 NotApplicable→error 不可达（LuaLexicalPrefixResolutionOutcomeProjection.kt:31-32 等；复核补充同型死分支还见于 XMakeResolutionComposer.kt:54、RuntimeInstanceCallableMemberProjection.kt:15-16）；Complete universe 生产从未构造（仅测试，比原报更极端）。每个源等价于可直接计算的枚举结果，包装层不增加信息。
- **建议**：把 Evidence/Knowledge/CompleteResult 三层折叠为一个 sealed interface（Match/NoMatch/Unknown），删除复制的身份校验与不可达分支；多源合成设计先有第二个真实生产调用方再维持抽象。

#### ELG-02 概念家族数量与命名不成体系 + KPU 三态 43 个独立重复实现（本 diff 最大学习曲线门槛）
- **严重度**：高（factual）｜**涉及模块**：总体架构与认知模型
- **证据**：457 个生产文件含 646+ 顶层声明（复核口径：顶层 class/interface/object 680 个、含 fun/val/var 783，"646"处于合理区间）；家族词 Facts/Knowledge/Projection/Lookup/Resolver/Binding/Resolution/Semantics/State(s)/Composition/Universe/Evidence/PointStates 并存（逐 grep：Resolver 22、Projection 29、Knowledge 文件 6、Composition 3、State+States 10、Semantics 11）；**复核实测 sealed `*Knowledge` 接口 43 个**（多于原报 39，指控保守成立）、全 diff 手写 equals/hashCode 各 66 处；KPU 三态重复例：DescriptionScopeState.kt:43-59 与 DescriptionScopeReducer.kt:44-60 逐行核对属实，第三例（复核修正）应为 RuntimeInstanceMemberAvailabilityKnowledge.kt:21-31 或 DescriptionIncludesCallObservation.kt:57-59（原引 ResolutionSourceEvidence.kt:40-46 不存在，该文件仅 32 行）。新人读懂任何查询链需先掌握约 15 个自造家族词。
- **建议**：收敛家族词表（如 Knowledge/Projection/PointStates 合并为一套"投影"词汇），KPU 三态提为共享泛型实现，并为新人写一页概念地图。

#### ELG-03 PureSemanticModelDependencyGuardTest 单类 3080 行，生产文件清单硬编码，任何增删文件都假红
- **严重度**：中（taste）｜**涉及模块**：测试⑦（intellij/catalog/language/资源）
- **证据**：wc -l 恰 3080 行、唯一顶层类 :14-:3080；**25 个 test 方法**（复核修正：非 20）；最长方法 testResolutionOwnerHasExactDependenciesAndNoConsumers :541-1547 恰 1007 行；:546-571 为 analysis.resolution 的 **24** 文件清单（复核修正：非 23）、:2494-2526 为 modules 31 文件清单——与实际目录 ls 输出逐一核对一致，即必须随生产同步维护；BoundaryTestSupport.kt:78-138 missing+unexpected 双向卡；37 处 assertOwnerPackageShape/36 处 rootFiles 硬编码。长期会训练出"改测试让构建变绿"的习惯。
- **建议**：按 owner 拆成多个守卫类；"精确清单"断言降级为"禁止未知文件进入"或仅在迁移期保留。

#### ELG-04 域/执行域概念层级偏多：三个高度重叠枚举 + 两套知识密封类跨包复用
- **严重度**：低（taste）｜**涉及模块**：语义解析β（context/imports）
- **证据**：DomainState.kt:23-28 DomainKind、ExecutionDomain.kt:3-7、XMakeExecutionContextDerivation.kt:19-22 ResolvedExecutionDomain（ExecutionDomain 去 UNKNOWN 的同构镜像，:53-65 逐值搬运，主源码仅该文件消费）；XMakeExecutionContext.kt:14-26 两套密封类（ContextKnowledge 二态、OptionalContextKnowledge 三态，Known 形状相同）被 catalog/ContextualRuntimeApiCatalogKnowledge.kt:3-6 跨包复用并在 :63-81 深度使用。
- **建议**：若保留执行上下文链，合并 ResolvedExecutionDomain 进 ExecutionDomain 并把知识类移独立包；若删链则自然消解。

#### ELG-05 "Complete/Partial/Unknown knowledge 信封"样板在 ≥9 个载体上复制（实测约 301 行机械重复）
- **严重度**：低（taste）｜**涉及模块**：描述与脚本 DSL
- **证据**：9 个信封逐字同构（snapshot+手写 equals/hashCode；种子 31/37/41/43/47 仅哈希常数不同，equals 均含类型检查故种子无实际作用）；ordinal 连续/递增不变量在 3 个带 ordinal 的信封重复（复核修正：9/9 同构部分是 snapshot+equals/hashCode，ordinal 部分仅 3/9；LifecycleStageOrderEvidence 无种子偏移为例外）；逐段统计 9 信封合计 301 行；grep 显示同款信封更多（DescriptionIncludesCallObservation 等），"≥9"为保守下界；项目规则文档按通道逐条独立定义契约、KDoc 亦有 "deliberately separate"。
- **建议**：为"有序出现列表"类载体抽泛型 OrderedOccurrenceKnowledge<T>（含连续/递增不变量），领域特异校验留在各通道。

#### ELG-06 三个一行 fun interface 端口被配对称单测测转发（零逻辑行为），映射间接层过深
- **严重度**：低（taste）｜**涉及模块**：测试①（analysis: modules/resolution）
- **证据**：ImportModuleExportSources.kt 全文 19 行（复核修正：非 24）恰 3 个 internal fun interface；ImportModuleExportSourcesTest.kt:11-56 三测试逐个断言"包装器原样传参/返回"；ImportModuleExportsStrategyTest.kt:12-37 同款转发断言（复核修正："不吞 ProcessCanceledException"用例在 :39-49）；五层结构（端口→策略→resolver→outcome→sources）佐证：Resolver.kt:15-30 用 lambda 把三个端口逐一原样包装到真实实现——端口层生产仅此一处恒等转发用法。
- **建议**：若端口层为测试替身而设，可考虑以函数类型参数表达并删除转发测试；保留亦无错，属取舍。

#### ELG-07 catalog 五态状态机（Unavailable/Ready × Unknown/Partial/Complete）使每个投影测试重复同一样板
- **严重度**：低（taste）｜**涉及模块**：测试③（analysis: 其余）
- **证据**：生产侧概念乘法确认（CatalogSnapshot.kt:46-60 两态就绪载体；两个三态 Knowledge；两个投影函数相同 when 包装）；六个引用位置全部核实（RuntimeApiCatalogCandidatesTest.kt:84-104 等）；**复核实测为 6 文件 9 个测试方法**，且 git grep 'RemainDistinct' 显示 resolution/description/policy 等包还有十余个同模板测试——样板面比引用更大。
- **建议**：抽公共断言助手（如 assertSnapshotPassThrough(projector)）集中状态区分契约，或评估投影层数能否合并。

#### ELG-08 【正向确认】自建 IDE 测试 DSL 质量良好、必要性成立
- **严重度**：低（taste，正向）｜**涉及模块**：测试④（ide/DSL 框架）
- **证据**：IdeScenarioDsl.kt 恰 742 行；editor{} 统一派生 formatting/liveTemplate/typing/folding（:203-229）；ConceptualXxxHook 构造器（:53-91）复用比原报更广（含 analysis/inference）；断言器命名一致（CompletionView:455、ReferenceView:553、HighlightingView:605、ImportLookupSubject 家族）；行为测试文件全部走 DSL（XMakeCompletionContributorTest.kt 恰 834 行、XMakeUnresolvedSymbolInspectionAnalysisTest 全文走 DSL）。
- **复核修正**："57 个消费文件"无法按任何口径复现——实测直接 import test.dsl 12 个、调用 DSL scenario 方法 46-47 个、继承 XMakeTestCase 156 个；修正后消费面约 47 个测试文件、300 个测试块。
- **建议**：维持现状；后续补测试优先扩展 DSL 而非在用例内旁路 fixture API。

#### ELG-09 DSL 使用 Kotlin 冷门的"带接收者函数类型的扩展式调用"，形似不存在的成员调用，极易误读
- **严重度**：低（taste）｜**涉及模块**：测试④（ide/DSL 框架）
- **证据**：XMakeTestCase.kt:124-132 `code(source: IdeCodeBuilder.() -> String)` 内 `source = builder.source()`；同款 XMakeReferenceProviderHostTest.kt:257-263、IdentifierTypeInferenceTest.kt:543；IdeCodeBuilder 并无 source()/code() 成员（git grep "fun IdeCodeBuilder" 全库为空；:32-140 成员清单核实）；能编译是因 Kotlin 允许对接收者函数类型值用接收者调用（文档化特性）；且 :126-127 真成员调用 builder.scenario(...) 与函数值调用 builder.source() 同表达式混用，初读者误读风险确实存在。
- **建议**：改为显式调用形式（source.invoke(builder) 或调整签名直接传 lambda+builder）。
- **复核修正**：Kotlin 文档示例为 2.intPlus(3)（原报记为 1.intPlus(2)，特性描述无误）；编译性由类型推断、未实际编译验证。

---

## 3. 存疑项（未证实，2 条）

### UNC-01 IdeTestOwnerMirrorBoundaryTest 约六成是"ghost-guard"（其断言的 legacy/retired 包在仓库历史中从未存在）——**未证实，核心主张被复核反驳**
- **原判**：高 / architecture / 测试④（ide/DSL 框架）
- **主张**：该 909 行文件约六成是 ghost-guard，其断言的 legacy/retired 包与 FQCN 在本仓库历史中从未存在，当前恒真，"909 行不值得按当前规模保留"。
- **争议点（复核反驳与限定）**：
  - **"从未存在"为假**：本仓库是完整克隆，`backup/pre-rewrite-execution-20261010` 与 `feature/xmake_lua_support/main` 两分支（同头 4730bd441，2026-09-09，共 560 提交）可达历史中这些包真实存在——aa14906a4 添加 `src/main/kotlin/io/xmake/lang/ide/completion/member/` 下 4 文件 466 行（正是测试 74-79/100-105 断言"必须解析失败"的 FQCN）；3c4df3eae 存在 `io/xmake/lang/ide/inspection/XMakeUnresolvedSymbolInspection.kt`；ide/settings、navigation/structure、highlighting 及 test 根四目录均有历史提交。守卫防的是**有真实历史的命名空间回流**，非遗影。工作区 rewrite-playbook/07-retire-evidence.tsv 也记录了刻意保留的退役路径证据。
  - **计数无法复现**："128 行 legacy/retired"实测大小写敏感 119、不敏感 142、词边界 39。
  - **张冠李戴**："有价值的残余：plugin.xml 注册 FQCN 断言、DumbAware 契约"在该文件中 grep 计 0。
  - **仍成立的外围事实**：909 行（wc -l）；50-106/225-280/359-464/791-843 行段确为 legacy 空根 + Class.forName 断言；846-886 守卫 test 根四目录；各边界测试 legacy/retired 引用计数（30/22 处）精确；master 主线历史从未有 io/xmake/lang。
- **处置建议**：不按"ghost-guard"定性删除；守卫规模是否值得属取舍，可与已证实的守卫收敛类发现（OPT-11/13、ARC-05/06）统一处理。

### UNC-02 task 域域内 API（set_category/set_menu/on_run）在插件 catalog 中整体缺失——**未证实，核心结论被复核反驳**
- **原判**：中 / xmake-fit / xmake 需求符合度
- **主张**：task 域域内 API 在插件 catalog 中整体缺失，根因是 xmake show 自身导出分组遗漏被插件忠实继承。
- **争议点（复核反驳与限定）**：
  - **"整体缺失"不成立**：ProjectApiModelComposition.kt:26 在 compose() 中调用 sourceVerifiedTaskModels(snapshot)（:104-126），SOURCE_VERIFIED_TASK_ITEMS（:129）恰为 listOf("set_category","set_menu","on_run")，以 TASK 域 + CONFIGURATION_ONLY + SOURCE_VERIFIED 补入最终 catalog；仅当 runtime 导出已含时去重并以 XMAKE_SHOW_EXPORT 呈现。测试 testTaskDomainOnlyIncludesSourceVerifiedTaskItems **实跑通过**（连同 ProjectApiModelCompositionTest 共 12 个测试 0 失败 0 错误）。
  - **属实的部分**：task.apis() 确在官方 task.lua:351-365；本机 `xmake show -l apis` 的 description_scope_apis（439 项）前缀分布 target:179/rule:78/package:68/option:62/toolchain:52 无 task.*；apis.lua:117-126 分组只 join 六域不含 task——**上游分组遗漏的观察真实**；RuntimeApiModelProjection.kt:36-49 就 runtime 投影层而言为 task 域投影 0 条属实。
  - **根因**：发现者只看到 runtime 投影层，遗漏了 catalog 合成层已有的 SOURCE_VERIFIED 补偿。
- **处置建议**：向 xmake 上游反馈 `xmake show -l apis` 的 task 域分组遗漏仍有价值；插件侧不构成缺陷，不应列入改进 backlog。

---

## 4. 优先级改进 backlog

### 高优先级

| # | 事项 | 相关发现 | 理由 / 关键证据 |
|---|---|---|---|
| H1 | 修复权威语法位运算优先级：按 Lua 5.4 §3.4.8 把 bitwise 候选移到比较与 `..` 之间并拆分内部次序，补 `1 \| 2 == 2` 树形断言 | FIT-03 | 语法层是宣称忠实建模 Lua 的权威源；实测解析树与真实 Lua 全部反向；当前无用户可见破坏，越早修越便宜 |
| H2 | 刷新管线回归 XMakeCommandFactory/XMakeExecutionService 体系，修复 WSL 工作目录丢失与静默吞错 | FIT-01 | WSL 下 targets 刷新静默得到空结果（实测 rc=127 被吞）；catalog 路径已有错误处理而 targets/platforms 没有 |
| H3 | 对六批零生产消费资产做"接线或删除"决策，并同步解除把零消费者锁死为契约的守卫断言 | CMP-01/02/03/06/10/11、OPT-01、CMP-04 | 约 1245 行契约岛 + resolution 管线（5 源/3 投影/3 outcome）+ 执行上下文链 + catalog 管道 + DSL 状态机链（~1300 行）+ 两个 observer；同一领域逻辑（域解释器 vs reducer）两套实现并存 |
| H4 | 消解 xmake.analysis ↔ intellij 双向依赖：门面端口下沉到 xmake 层，守卫把 xmake/analysis 纳入语义层扫描并移除 ProjectApiIndex 豁免 | ARC-01/03 | 29 处反向 import + 门面 18 个下行 import；豁免清单把违规合法化而非修复；实施需同步更新 lang-boundaries.md |
| H5 | 恢复 XMakeInfo 不可变快照替换语义（或收敛并文档化线程契约），让消费方真正读 xmakeInfo 或删字段镜像 | FIT-08、CMP-07 | 并发契约从"原子快照"退化为跨线程可变共享 + 每轮 8 个子进程结果写入 write-only holder |
| H6 | 守卫测试元层瘦身：删除风格禁词与逐字 import/源码文本断言、合并双份文件清单、删除矛盾/永真空守卫、退役 retired-FQCN 反射断言 | ARC-02/05/06、OPT-11/13/15、ELG-03、FIT-11/12、FIT-02/09 | 142 文件/19607 行（占新增测试 33%）；每次合理重构都要改守卫，长期侵蚀全部守卫的信号价值 |
| H7 | 概念词汇收敛：合并家族词表、KPU 三态提为共享泛型载体、写新人概念地图 | ELG-01/02、WRD-01、FIT-14 | 43 个 sealed *Knowledge、66 处手写 equals/hashCode、约 15 个家族词是本 diff 最大学习曲线门槛 |

### 中优先级

| # | 事项 | 相关发现 |
|---|---|---|
| M1 | PsiPredicates.isLabel/isTableFieldAccess 改用 prevVisibleLeaf/LuaPsiVisibleLeaves，补 `:: label ::` 与 `t . field` 空格夹具 | FIT-04 |
| M2 | includes 引用按实际 opener/closer 长度计算 range，补 rangeInElement 断言 | CMP-05 |
| M3 | XMAKE_DIR 改读官方 XMAKE_PROGRAM_DIR（或两者都读），KDoc 注明来源快照 | XMK-01 |
| M4 | 三处性能修复：ExportScanner 开头缓存提取结果 + isTopLevelScope 共享；ImportExpressionTypeInference 复用单例 resolver；synthetic API 按 generation 缓存已解析文件 | OPT-04/05/06 |
| M5 | 功能接线：补 Find Usages/Rename 扩展点；inspection 描述文件重命名 XMakeUnresolvedSymbol.html；NOTICE.md 复制进 resources | CMP-13/08/09 |
| M6 | keyword 映射收敛：Classifier 从单一来源派生、删各处手写副本（实为 4~5 份）；ConfigurationDomainTypeKeywords 反向依赖显式豁免或下沉 | OPT-07/18、ARC-09 |
| M7 | XMakeInfo parse 合并为单一入口（apis/policies 解码二选一、测试对准生产路径）；CommandEx.runProcess 与 awaitBounded 统一形状与命名 | OPT-08/09 |
| M8 | ErrorStrategyAdaptor 继承修正（或补 EOF 高亮行为测试）；LuaLexerBase 合并去死分支；Trees 死 import 清理 | OPT-10/16/22 |
| M9 | 死参数/别名清理：includeDeclarationElement 与 declarationScope 整链删除（同步 7 处测试引用）；importScope 删除或注明退役计划 | FIT-05/13/17 |
| M10 | 测试去重与上收：mirror 断言二选一、fixture 助手（policy 假源/dumb-mode/caret 定位/防御快照）上收 XMakeTestCase/test.dsl、5 个纯静态 boundary 改 plain TestCase、Test①死链与测试同步处理 | OPT-01/12/14/24/25/26 |
| M11 | rule 域钩子 receiver 纳入 verified 表（不含 TASK 域）；单引号 add_rules 兼收或记录缺口 | XMK-09/08/06 |
| M12 | 补真实 xmake.lua 片段表征测试（官方示例词汇）；add_requires 包名值域接入数据源并标注补偿来源 | XMK-02/03 |
| M13 | 转义行为钉住（contentText"只去引号不解码"契约 + 长括号 \r\n 首换行分支 + level 负例 + f[[x]]）；区间端点语义统一为单一谓词 | CMP-12/20/21、FIT-15/16、OPT-17 |
| M14 | 命名统一：resolution Source/Evidence 二选一；UI 层 editor/ide 统一；JUnit 风格向多数派靠拢；语义门面收敛单一入口 | WRD-01/03/04/05、FIT-13 |

### 低优先级

| # | 事项 | 相关发现 |
|---|---|---|
| L1 | LuaDialectProfile 接线落地前不扩面；短期不接建议移出主源码集 | CMP-14 |
| L2 | nocache 保持现状，文档与其它边界并列；includes 通配展开后续用项目内 glob 补齐 | CMP-15、XMK-10 |
| L3 | file()/DomainFileProjection 删除或补消费者（同步 rootFiles 白名单与 FileScopeTest） | CMP-04 |
| L4 | tab 缩进改深度感知工厂或注释记录近似 | CMP-17 |
| L5 | DSL 七个死 API 删除（nearestIdentifier 与测试内复制版合并）；接收者函数调用改显式 invoke | CMP-19、ELG-09 |
| L6 | 域/执行域枚举合并与知识类迁移（若保留执行上下文链）；有序列表信封抽泛型载体；catalog 五态抽公共断言助手 | ELG-04/05/07 |
| L7 | 观察守卫/helper 提取共享（九份守卫、三份 observer 前置守卫、keyword 尾版）；Partial 语义统一或字段名区分；import 三载体注明对应关系、归一化共用函数 | OPT-19/21、FIT-16 |
| L8 | 根级 add_imports 测试注明插件自定语义；namespace("a::b") 接线层用例明确 UI 取舍；assertOwnerPackageShape 清单降为"必须包含" | XMK-07、FIT-18/19 |
| L9 | NOTICE.md 补记裁剪范围并修正措辞；boundary 辅助迁 io.xmake.lang.test.boundary；镜像断言谱系统一收敛为共享 helper | WRD-02、ARC-08/10 |
| L10 | identifier 角色收敛为单一谓词/枚举入口；invalidExpressionStatement 删 parser 侧 notifyErrorListeners 或统一常量 | OPT-02/03 |

> 正向确认条目（XMK-04、XMK-05、XMK-10、CMP-18、ARC-07、ELG-08）无需行动，仅作记录；存疑两条（UNC-01、UNC-02）在争议解决前不进入 backlog。
