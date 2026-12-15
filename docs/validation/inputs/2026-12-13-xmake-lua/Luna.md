# 交给 Luna 的 Xmake Lua 执行清单

基线 `90d80bab` · 2026-12-13 · 仅语言支持。[判断依据](README.md) · [复现命令与预期](Evidence.md) · [生产文件索引](inventory.csv)

**目标**　维护者打开一个编辑器入口，能顺着“语法角色、当前位置、绑定、证据、展示”读到答案。相同位置与角色只有一个决定绑定的地方。现有正例继续工作，错误不再由另一路径重新引入。所有改动留在本地，向上游提交 PR 或评论之前由仓库负责人终审。

## 执行顺序

| 批次 | 任务 | 交付时用户能观察到什么 |
|---|---|---|
| 0　建立对照 | T0 | 已有测试与新增回归可以分辨旧预期、真实行为及编辑器选择 |
| 1　独立修复 | B1、G1、L1、L2、C1，I2 的别名指针部分 | 结构树有限，合法语句可解析，冷目录不乱报，引用有正确角色与位置 |
| 2　统一名字答案 | R1、L3、R2、R3 | 找得到的名字不再报不存在，点击成员不会跳到同名局部，改名可控 |
| 3　接通描述执行 | D1、D2、D3、D4、H1 | 入口、回调、根、重复实体和预加载按真实语义工作 |
| 4　接通脚本执行 | I1、M1、I2 其余部分、H2、C2 | import、模块、别名、写入与工具链有可解释的来源 |
| 5　让界面共享结果 | E1、E2、E3 | 补全、缩进、折叠、字符串和诊断不再各判一次 |
| 6　收尾 | A1、A2、K1、V1、Z1 | 新路径替代旧路径，依赖可读，可复跑和上线验收 |

批次表示依赖方向，允许拆成小提交。B1、G1、L2 以及 I2 的指针修复不必等待整个解释器。A1 的类型归属、K1 的局部清理和 V1 的测量随相关任务做，最后统一核账。文中的“阻断”是这轮审查的建议。未覆盖的动态行为可通过诚实地返回未知收口，不要求实现完整 Lua 虚拟机。

### T0　先把可观察行为固定下来

- [ ] 从仓库根目录按 [实验步骤](Evidence.md) 重放，核对提交、平台、工具链、API 夹具版本。维护前后两份输出。原有 2,161 项是本次基线，不要把这个数字固化成未来必须相等的检查。
- [ ] 将 [DecemberReviewProbe](probe/DecemberReviewProbe.kt) 中的输入按下列任务拆入对应行为测试，给预期结果写断言。一个案例同时验证诊断、引用等需要一致的消费者。`println` 只用于此次观察。
- [ ] 每个修复先让新断言在旧实现上失败。若旧测试锁定错误行为，注明对应的实测或官方来源，保留仍有效的子断言，再迁移预期。边界约束阻碍正确改动时修改约束本身并保留真实依赖保护。
- [ ] 增加三类对照。目录不可用与已就绪，物理文件与补全副本，稳定 PSI 与正在输入。保留当前 `init`、`recur`、`hook` 正例。记录修复前大文件扫描和请求次数，供 V1 对比。

## 1　先修容易独立验证的问题

### B1　阻断 · 结构树必须有限

入口 [XMakeDomainStructureViewElement:48](../../../src/main/kotlin/io/xmake/lang/xmake/ide/navigation/structure/XMakeDomainStructureViewElement.kt#L48)、[XMakeDomainStructureViewModel:15](../../../src/main/kotlin/io/xmake/lang/xmake/ide/navigation/structure/XMakeDomainStructureViewModel.kt#L15)。依赖 T0。

- [ ] 直接修复 getChildren。文件可列根节点，只有 namespace 开启的 DESCRIPTION 节点可列所属孩子，配置节点一律为叶。不要靠限制树深或每层 distinct 来截断。
- [ ] D1 落地后以声明出现位置和父出现位置建立 children 索引，语义路径相同的两次重开分别展示，各自只含自己的语句。`isAlwaysLeaf` 与 `isAlwaysShowsPlus` 使用相同判断。
- [ ] 扩展 `XMakeDomainStructureViewElementTest`。访问到叶为止，断言每条路径源位置不重复。单层、嵌套、同名重开、动态名、未闭合 namespace 各测一次。`tree` 只出现 0、18 两个节点。

### G1　阻断 · 让合法 Lua 优先，限制恢复范围

入口 [LuaParser:86](../../../src/main/antlr/io/xmake/lang/lua/grammar/LuaParser.g4#L86)、[LuaParserATNSimulator:26](../../../src/main/kotlin/io/xmake/lang/lua/parser/LuaParserATNSimulator.kt#L26)、[LuaParserBase:13](../../../src/main/java/io/xmake/lang/lua/grammar/LuaParserBase.java#L13)、[LuaLexer:70](../../../src/main/antlr/io/xmake/lang/lua/grammar/LuaLexer.g4#L70)、[LuaParserErrorStrategy:10](../../../src/main/kotlin/io/xmake/lang/lua/parser/LuaParserErrorStrategy.kt#L10)。依赖 T0。

- [ ] 给 `factory().value = 1`、`factory()[i] = v`、`f().g()`、`a.b:c()`、`f "s"` 和 `f{}` 做语法树快照。恢复优化仅在不会吞掉有效 varlist 时启用。检验是否可去掉自定义预测，不以替换 parser 框架为目标。
- [ ] 按优先级拆开移位、按位与、异或、或，并固定它们与比较、拼接、逻辑运算的关系。断言子树，不只检查错误列表为空。补幂与一元负号、右结合拼接回归。
- [ ] 区分短串中的裸换行、转义换行、长括号和未闭合字符串。审查其他宿主转义、shebang 和方言特性。只为有依据的版本标严格错误；恢复中的字符串不能吞掉后续声明。
- [ ] 运行 `XMakeParserBaselineTest` 等现有恢复用例，补全副本、未闭合 callback、块结束符、Unicode 偏移和长括号分级都要保留。修改 grammar 后重新生成；生成代码不手改。

### L1　阻断 · 同一标识符先认角色

入口 [PsiPredicates:76](../../../src/main/kotlin/io/xmake/lang/lua/psi/shape/PsiPredicates.kt#L76)、[LuaFunctionCall:11](../../../src/main/kotlin/io/xmake/lang/lua/psi/LuaFunctionCall.kt#L11)、[LuaCallChainDetector:18](../../../src/main/kotlin/io/xmake/lang/lua/analysis/callsyntax/LuaCallChainDetector.kt#L18)、[LuaMemberAccess:23](../../../src/main/kotlin/io/xmake/lang/lua/analysis/callsyntax/LuaMemberAccess.kt#L23)、[LuaPlainCallObservation:28](../../../src/main/kotlin/io/xmake/lang/lua/psi/host/LuaPlainCallObservation.kt#L28)。依赖 T0，和 G1 对齐树形。

- [ ] 给完整 PSI 提供一次识别。区分变量读、裸写、声明、表键、字段读写、标签、直接调用头、接收者、成员名、参数内嵌套调用。为链式调用保留每一步接收者、分隔符、实参和范围。首个后代 NAME 只能是候选。
- [ ] 将“第一个参数”“第二个参数就是回调”“参数内部另含函数体”分开。普通调用判断和结构入口共用一条观察。不要把未知的复杂接收者退成裸名。
- [ ] 用语法节点或可见叶子处理 `s . x`、`:: finish ::`、带注释的点号、表键与索引。测试 `t.name=2` 不能声明全局 `name`，`print(t:name(),name)` 的两个 name 角色不同。动态索引、多个 args、括号表达式解析不出时返回未知。

### L2　阻断 · 词法可见性和写入

入口 [LuaLexicalNameResolver:83](../../../src/main/kotlin/io/xmake/lang/lua/psi/lexical/LuaLexicalNameResolver.kt#L83)、[LuaLexicalDeclarations:82](../../../src/main/kotlin/io/xmake/lang/lua/psi/lexical/LuaLexicalDeclarations.kt#L82)、[LuaNameVisibilityResolver:30](../../../src/main/kotlin/io/xmake/lang/lua/analysis/visibility/LuaNameVisibilityResolver.kt#L30)。依赖 L1 的角色约定。

- [ ] 给 `until` 的条件补充 repeat 体声明，保持声明前界限。验证同名遮蔽、for 头、函数参数、嵌套块、标签不跨函数、赋值语句右侧和递归。`repeat`、`label` 不再误报。
- [ ] 区分局部声明、已有局部的写入、全局环境写入。`x=x+1` 的右值不可指向该次新写入。`t.x`、`t[i]` 不把字段或下标算入裸变量列表。多赋值按变量槽对齐，无法证明多返回时保持未知。
- [ ] 稳定解析不消费脱离的恢复参数。补全可显式选择恢复模式。把重复的完整参数表判断收进 Lua PSI。普通标识符查找与可见声明枚举必须在同名遮蔽时一致。

### C1　阻断 · 冷启动先停止错误确定性

入口 [ProjectApiModelComposition:17](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/ProjectApiModelComposition.kt#L17)、[CatalogSnapshot:46](../../../src/main/kotlin/io/xmake/lang/xmake/catalog/CatalogSnapshot.kt#L46)、[IdentifierDiagnosticProjection:50](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/diagnostics/IdentifierDiagnosticProjection.kt#L50)。依赖 T0。

- [ ] 给分析请求携带当前目录知识。`Unavailable`、`Ready(empty)`、部分导出和静态结构项分别可观察。禁止用模型列表为空代替未知。只有依赖缺失来源的诊断降级，语法错误与已证明的局部检查继续工作。
- [ ] `cold` 中 `add_files` 不再报缺失。模拟初始化、首次失败、成功、同来源刷新失败、换来源失败、恢复成功，检查诊断随世代更新且高亮与补全不泄漏旧来源。完整源确实无匹配的负例仍应有检查。
- [ ] 保留两代导出样例，优先小型固定资料覆盖差异和来源。按设备与版本记录真实全集的生成方式。静态测试不得依赖开发机恰好安装哪个版本。

## 2　把查找结果变成唯一依据

### R1　阻断 · 分开“存在”“可调用”“在此可用”

入口 [IdentifierFactsCache:25](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/IdentifierFactsCache.kt#L25)、[IdentifierClassificationAnalyzer:24](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/IdentifierClassificationAnalyzer.kt#L24)、[CallableClassificationAnalyzer:16](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/CallableClassificationAnalyzer.kt#L16)、[XMakeCallableClassificationAnalyzer:54](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/XMakeCallableClassificationAnalyzer.kt#L54)。依赖 L1、L2、C1。

- [ ] 对裸名先查可见声明，得到稳定的绑定或未知。再判断函数值、命名函数、参数、可调用模块和未知类型。禁止把 `ApiResolutionResult.NotFound` 翻译为所有名字都找不到。保留现有公开行为所需的区别，例如已存在但明确不可调用的值。
- [ ] 将直接调用、成员调用、输入恢复的分派写成穷尽式分支。消除总为 true 的 `isUnqualifiedCall`、多层 `return@computeBlocking`、重复查 visibleSymbol 和重复 null 计算。已算无结果是一次完整计算。
- [ ] `localfun`、`callback` 可跳转且不再报 unresolved。增加 `local f=1` 后 `f()`、未知参数、同名 builtin、局部命名函数、动态 callable 的正反例。执行高亮、inspection、引用三端检查。

### L3　阻断 · 引用与改名必须保住身份

入口 [LuaReferenceProvider:26](../../../src/main/kotlin/io/xmake/lang/lua/editor/reference/LuaReferenceProvider.kt#L26)、[IdentifierReferenceDeclarationResolver:29](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/reference/IdentifierReferenceDeclarationResolver.kt#L29)、[XMakePsiReference:29](../../../src/main/kotlin/io/xmake/lang/xmake/ide/reference/XMakePsiReference.kt#L29)、[LuaIdentifier:27](../../../src/main/kotlin/io/xmake/lang/lua/psi/LuaIdentifier.kt#L27)。依赖 L1、L2，随 R2 收口。

- [ ] 按角色分派引用。成员只沿接收者查找，裸写若命中已有局部则提供写引用。声明、键、标签、匿名合成 API 各自处理。未解析、恢复和可信度不足时不能仅凭名字自动改写。
- [ ] 把物理声明恢复移到最后，保留项目、文件、原文、范围、指针有效性检查。`local m=import(...)` 的 `m` 指局部，`m.fn` 的 fn 指模块成员，拿不到真实声明时仅在有对应目录事实时降级到合成声明。
- [ ] 验证 `member`、`write`、`assignfield`、同一 API 不同来源、编辑后定位与过期指针。用平台 Find Usages 和 Rename 真实动作改局部 `name`，`t:name()` 不动；改 `x` 时读写均变。新名字合法性、撤销、跨文件不可写、文档提交一并测。

### R2　阻断 · 只保留一条绑定决策

入口 [IdentifierSemanticProjection:30](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/identifier/IdentifierSemanticProjection.kt#L30)、[XMakeResolutionComposer:32](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/XMakeResolutionComposer.kt#L32)、[XMakeIdentifierResolver:24](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/XMakeIdentifierResolver.kt#L24)、[XMakeMemberCallResolver:30](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/member/XMakeMemberCallResolver.kt#L30)、[XMakeCallKnownnessRules:48](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/member/XMakeCallKnownnessRules.kt#L48)。依赖 R1 和 L3 的身份用例。

- [ ] 从裸名和成员两种请求开始。记录原文件、偏移、角色、稳定性、来源及声明身份。在同一请求中先查词法，再按执行环境查被允许的来源。成员只查接收者槽。把位置传到模块查询，去掉当前点查询里的 `place=null`；文件汇总另命名。
- [ ] 复用或简化已有 `XMakeResolutionOutcome`。适用性与完整度分开，词法前缀未命中不能冒充所有来源耗尽。已确定命中、确定缺失、证据不足分别有用例。位置、符号、类型、候选和诊断可各自投影，不再存两套独立的成功标志。
- [ ] 首先接通引用和诊断，再把高亮、补全接上同一来源优先级。保留仅在要求导航时才恢复 PSI 的惰性。删除旧 knownness 重查、无效 `includeDeclarationElement` 和重复 `resolveIdentifier` 路径。未接入的 Query 明确去向，不新增同名中间层。
- [ ] 同一源码位置启用不同编辑器功能，获胜声明与可用性理由相同。存在优先级更高但未知的写入时，不可假定低优先级来源唯一胜出。

### R3　P1 · 校验和展示各司其职

入口 [XMakeAnnotator:15](../../../src/main/kotlin/io/xmake/lang/xmake/ide/annotation/XMakeAnnotator.kt#L15)、[IdentifierDiagnosticQuery:22](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/diagnostics/IdentifierDiagnosticQuery.kt#L22)、[IdentifierHighlightQuery:30](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/highlighting/IdentifierHighlightQuery.kt#L30)、[DiagnosticPresentationPolicy:15](../../../src/main/kotlin/io/xmake/lang/xmake/ide/diagnostics/DiagnosticPresentationPolicy.kt#L15)。依赖 R2。

- [ ] 单次访问复用分类与校验。合并重复的元素有效性前置检查，保留恢复指针和跨请求处的重新验证。把与界面无关的高亮类别放在分析侧，IDE 映射颜色。
- [ ] 明确语法、作用域、策略、导入、隐藏高亮和未解析各由谁展示。文件级 EOF 问题锚定可见开头，内部加载异常与动态未知不转成用户代码错误。
- [ ] 测语法错误、校验与未解析同点、关掉 inspection、目录缺失、作用域未闭合与索引期间。每个确定问题只出现一次。


## 3　从描述程序得到作用域和实体

### D1　阻断 · 用执行事件生成区域

入口 [XMakePsiDomainInterpreter:59](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/XMakePsiDomainInterpreter.kt#L59)、[PsiDescriptionScopeCallResolver:19](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/description/PsiDescriptionScopeCallResolver.kt#L19)、[DescriptionScopePointStateProducer:8](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopePointStateProducer.kt#L8)、[DescriptionScopeReducer:73](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopeReducer.kt#L73)。依赖 L1、L2。

- [ ] 文件角色与语法识别分开。默认只按既有注册接管 `xmake.lua`。被 include、被 import、普通未分类文件分别携带调用上下文，同一物理文件必要时有不同角色。
- [ ] 只用当前语法、词法遮蔽、已知前态和注册信息判定结构效果。不能从解释器调用反过来依赖 `PsiDomainModelCache` 的全量解析。给普通调用、遮蔽、成员、损坏 PSI、确知入口分别建例。
- [ ] 顺序遍历产生进入前、体内、返回后三个状态。名称实参在进入前求值。单独处理零参种类根、显式 nil、空串、字典、false、普通函数和动态第二参数。已注册配置 end 按本机效果清配置，命名空间按栈保存恢复。区分不匹配提示与后继计算。
- [ ] 从这份轨迹导出原有区域视图、结构出现位置与问题。入口不再反向猜父区间。删除重复的 OpenDescriptionFrame 转换规则。`shadow`、`dot`、`mismatch`、`wrongEnd`、`nsEnd`、`zero`、`false` 全部有断言，额外验证名字实参嵌套调用、EOF 和空区间。

### D2　阻断 · 函数体和分支按执行证据解释

- [ ] 依赖 D1。配置 callback 与 namespace callback 立即执行且返回规则不同；已确认的生命周期 callback 使用脚本环境。不能从 `LuaFunctionBody` 一律推出 SCRIPT。`helper` 能证明描述调用则给描述上下文，不能证明也不能报肯定的脚本域错误。
- [ ] 为局部 helper、多处调用、闭包捕获、延迟执行、表内函数、回调中再声明、同名局部钩子建例。`if false` 排除不可执行分支，未知分支按可能后继合并。循环、递归、动态注册设置可取消的保守退出。
- [ ] 不完整编辑优先提供临近结构体验。恢复结果只用于可撤销的展示，不能发布确定的环境写入或重构目标。验证补全副本映射回原文件后的语义位置。

### D3　P1 · 实体与 include，已知重复目标误报为阻断

- [ ] 依赖 D1。接通 `DescriptionEntityIdentity`、`DescriptionEntityGraph` 和 `IncludeLineage` 的必要部分。区分语义实体、一次声明位置和一次引入。先支持同文件同名目标重开、同 namespace 重开，不同 namespace 同名不能串。
- [ ] 让 `includes` 复用一次调用观察和文件选择。静态文件、目录下 xmake.lua、长括号、重复 include、嵌套、同文件不同上下文、循环、未保存编辑、缺失后创建与移动都要测。跳转与执行前缀的完整度可以不同。
- [ ] 按本机实现验证子文件进入时的根、当前种类、作用域与返回后的贡献。动态、通配符、多候选和跨环境路径可先未知，避免全项目隐式猜测。文件级缓存不存跨调用上下文的唯一答案。
- [ ] 将 add_imports 挂在实体或适用根贡献上，在选定回调环境时应用。`reopen` 可见 json，相邻 target 不可见。补 root、namespace、option、rule、package 的独立正反例。没有证明归属时不能做确定注入。

### D4　P1 · 策略字符串只校验完整值

- [ ] 依赖 L1、D1、C1。复用 `DescriptionPolicyCallObserver` 可用的直接调用和静态值观察，替换对任意后代字符串的判定。严格区分名称候选、出现位置与最终策略值。
- [ ] `policy` 不再提取 `build.` 作为完整名称。测拼接、转义、长括号、同名局部、限定调用、表内部、尚在输入、全局或 target 上下文和无目录。确定未知的文字只警告一次，输入前缀仍可补全。

### H1　P1 · 生命周期通过钩子确定参数，误推类型为阻断

- [ ] 依赖 D2、D3。依据已解析的 hook、owner 类型与变体、参数位置获取槽位。`hookshadow` 不能推断 target。`hook` 仍推断 target。`rule` 对已验证的目标规则 on_load 补 target 首参，project rule、jobgraph、task 分别验证，证据不足保持未知。
- [ ] 保留实际目录存在性校验。已核验的钩子签名表与来源、版本放一起，目录每次变更再算可用交集。删除传 null 后必无结果的重载。对第 2 个参数、嵌套 function、同名方法调用和不完整参数恢复建例。

## 4　把脚本写入与模块查找分开

### I1　阻断 · 选项只解析一次

入口 [ImportCallOptionsParser:15](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/script/imports/ImportCallOptionsParser.kt#L15)、[PsiScriptImportCallParser:65](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/script/imports/PsiScriptImportCallParser.kt#L65)、[ScriptImportRequestBindingProjection:13](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/script/imports/ScriptImportRequestBindingProjection.kt#L13)。依赖 L1。

- [ ] 从直接 table field 产生明确值、缺省、显式 nil、动态未知。支持 `alias=` 与 `['alias']=`，保留顺序、重复键和未知键可能覆盖的事实。空字符串依据 Lua 真值处理，不能默认补回模块短名。
- [ ] 由同一结果派生查找选项、捕获和环境效果。普通 import 注入、anonymous、alias、inherit、匿名继承、`_super`、`_super_fn`、`try`、rootdir、nolocal、父模块接口、main 可调用各有用例。动态或加载可能失败时不假定已绑定。
- [ ] 删除并行的宽松解析与严格观察。保留捕获与注入独立。`key`、`super` 通过，对照 `hooks.lua` 断言普通继承与匿名继承差异。

### M1　阻断 · 明确搜索来源和导出依据

入口 [ImportModuleExportsResolver:32](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/ImportModuleExportsResolver.kt#L32)、[ModuleSearchStrategy:34](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/ModuleSearchStrategy.kt#L34)、[ModuleFileFinder:28](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/ModuleFileFinder.kt#L28)、[LocalModulePsiExportScanner:23](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/LocalModulePsiExportScanner.kt#L23)、[ResolvedModuleFileExportsStrategy:54](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/ResolvedModuleFileExportsStrategy.kt#L54)。

- [ ] 先修普通沙箱导出。区分局部表字段、环境公开函数、新增函数值赋值、动态赋值与私有名。`surface` 中仅 plain 有顶层函数依据。保留真实内置模块和目录资料的独立路径，不用 `return M` 推断所有加载器。
- [ ] 把搜索候选、实际选中的来源、导出完备性与执行结果分开。`.lua`、目录、native、父接口、索引、已知找不到、加载失败和未知根必须可区分。索引覆盖文件时给出理由，局部同名文件不能从无关目录偷得成员。
- [ ] 对本机可验证的搜索顺序做夹具。含脚本目录、显式 rootdir、nolocal、环境和安装目录、多目录与不同工具链。`add_moduledirs`、addon、远端等未覆盖路径保留未知。搜索和路径补全共享根来源。
- [ ] 将赋值识别从整段正则改为基于 PSI 槽的观察，一次扫描形成声明，名称与 API 列表从声明派生。测试同名重复定义、局部表、非函数、注释、空白、多行、`main` 和未知返回。

### I2　阻断 · 绑定事件独立于模块对象

入口 [ImportBindingDestinationIndex:20](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportBindingDestinationIndex.kt#L20)、[ImportDeclarationReachability:12](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportDeclarationReachability.kt#L12)、[ImportMemberResolver:110](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/ImportMemberResolver.kt#L110)。别名修复只依赖 T0，其余依赖 D2、D3、I1、M1。

- [ ] 第一小步将声明位置和指针与每个独立写入关联。复用模块数据但不复用写入身份。`alias` 的 a、b 分别跳到自己的 import。再测同名多次导入、同路径不同 rootdir、捕获与环境别名同名、同名不同块。
- [ ] 从词法声明身份回到捕获表达式，替换按名字从 primary、shadowed、conflicts 猜捕获的逻辑。`declarationScope` 若已有更精确的身份则删掉。可见性判定始终传原文件和具体位置。
- [ ] 用现有 `ScriptEnvironmentMutationReducer` 的可验证部分按执行点应用效果。add_imports 是回调初始环境，import 是执行中写入。两者冲突必须按真实先后。`before` 不出现绑定。分支可能执行时不能肯定覆盖。
- [ ] 确认继承合并时已有函数保留、冲突别名与多次继承顺序。用引用、补全、诊断共同验证别名遮蔽和过期绑定。删除不再使用的列表合并或同义查询。

### H2　P1 · 类型随写入变化

- [ ] 依赖 L2、H1、I2。[IdentifierTypeInference:83](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/inference/identifier/IdentifierTypeInference.kt#L83) 由当前可达写入决定可用推断。`typeof` 在 `a=1` 后不再提供 target 方法。补多赋值、分支覆盖、别名链和环、外层局部被内部重写。
- [ ] 成员返回类型缺少证据时明确未知。[ProjectBackedXMakeTypeLookup:39](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/typing/ProjectBackedXMakeTypeLookup.kt#L39) 恒返回 null 的分支应显式表示能力缺失，移除无效推断往返。不能从方法名或 owner 反推返回自己。

### C2　P1 · 目录世代与工具链来源

- [ ] 依赖 C1。将 `XMakeRuntimeCatalogService` 的刷新身份与工具链、版本和有效环境关联。相同来源失败可保留旧成功；切换到其他来源时不可暗用旧成功。同项目 API 和策略可分别成功或失败。
- [ ] 验证持续查询、晚到 profile、工具链卸载、A→B→A、多世代返回顺序、取消、dispose、首次失败后恢复。明确发布快照与重启分析的时点，避免无内容变更的反复重算。
- [ ] 复核注册来源与 fallback，去掉脚本目录同名推断和不可达判断。测试新增 JSON 键、缺必需键、非字符串 token、空列表、task 与 policy 补偿。导出注册失败也应能单独表达已知 API 名称和未知注册。


## 5　让编辑器成为语义的消费者

### E1　P1 · 一次补全只解释一次位置

- [ ] 依赖 R2、I2、H2。[CompletionContextDetector:45](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/context/CompletionContextDetector.kt#L45) 创建一次请求，携带原文件位置、恢复锚点、前缀、替换范围、接收者和依据。移除多处分别找光标、扫描文本、清理 dummy identifier 的代码。
- [ ] [CompletionLookupContextResolver:198](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/context/CompletionLookupContextResolver.kt#L198) 不按域的固定强弱覆盖新证据。[XMakeApiCompletionSource:74](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/candidates/XMakeApiCompletionSource.kt#L74) 不通过改域制造可用性。直接调用和恢复访问共享同一接收者判断，后者可少给结果。
- [ ] 明确获胜绑定后再排序和展示。普通候选来源不共享可变 seenNames。已有 `IdentifierCompletionQuery` 若接入要补词法候选并纠正来源顺序，否则删除重复策略。空结果和不可用在分析层分开。
- [ ] 测 `.`、`:`、多段接收者、别名与 builtin 重名、继承冲突、连续输入、空行、闭合后的下一行、长字符串与注释。候选选中后插入正确文本、光标与跳转一致。索引期间保留已有关键字降级。

### E2　P1 · 结构、折叠、格式化与插入共享事实

- [ ] 依赖 B1、D1、D2。统一结构记录的声明位置、父位置、起止、名字、配置种类、关闭方式和返回状态。[XMakeLuaBlockIndentation:42](../../../src/main/kotlin/io/xmake/lang/xmake/ide/formatting/XMakeLuaBlockIndentation.kt#L42)、[XMakeLuaFoldingBuilder:54](../../../src/main/kotlin/io/xmake/lang/xmake/ide/folding/XMakeLuaFoldingBuilder.kt#L54)、[XMakeCompletionInsertHandlers:85](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/insert/XMakeCompletionInsertHandlers.kt#L85) 只消费所需字段。格式化不要再次按首词判定 DSL。
- [ ] 验证表入口、动态第二参数、回调、同级切换、名称表达式里的字符串、空行、三层 namespace、空格与 tab、注释和未闭合输入。回车、插入与重新格式化结果一致，二次格式化无变化。
- [ ] 检查自闭调用后插入新结构不会补出额外 end。折叠范围与结构树声明位置一致。保留 Lua 格式策略注入，通用 Lua 不依赖 Xmake。

### E3　P2 · 轻量编辑体验

- [ ] [LuaTypedHandler:99](../../../src/main/kotlin/io/xmake/lang/lua/editor/typing/LuaTypedHandler.kt#L99) 的输入前后判断共用一个带清晰偏移的函数。检查当前行注释、长注释、转义、短串、长括号与跨行状态，不在每个分支复制整份文档。
- [ ] 保留薄的语言注册、颜色属性与设置类。实际测注释反注释、配对跳过、选区、Enter、实时模板、暗色主题与用户自定义缩进。确认普通其他文件不触发全局 typed/enter handler。只改有证据的问题。

## 6　可读性、性能与放行

### A1　P1 · 类型应放在解释它的概念旁边

- [ ] 让 `ConfigurationDomainType`、`DescriptionScopeId`、`DomainKind` 与 `ExecutionDomain` 各有唯一用途。内置配置词表集中到 description。开放自定义 scope 保留原名，不能塞进 UNKNOWN 后丢失身份。`ApiAvailability` 不再强迫 catalog 依赖 analysis。
- [ ] `xmake.language` 中只放语言和文件接入及必要基础值。实体、声明出现、文件角色与定位分开。`FileIdentity` 的路径与临时同名副本不能混用。`xmake/modules/path` 的字符串转换与 `ModulePath` 共享路径定义。
- [ ] 清掉 analysis 到 ide 的高亮类型反向依赖。用依赖检查保护 Lua 不反向 import Xmake、纯领域不接 PSI、analysis 不依赖 IDE 展示。只约束方向，避免强制每个小类独立一个文件。

### A2　P1 · 项目服务负责组合

- [ ] 依赖 R2、C2。把 [XMakeProjectSemantics:13](../../../src/main/kotlin/io/xmake/lang/intellij/project/semantics/facade/XMakeProjectSemantics.kt#L13) 的多级构造和延迟闭包压缩为读者可以直接看出的项目组装。只在存在实际替代实现时保留可覆写点。原 facade 可以暂留做逐个消费者迁移，最终不保留同义入口。
- [ ] 向分析传已确定的目录快照和必要的窄能力。`ProjectBackedXMakeTypeLookup` 不回取 `XMakeApi`。统一项目级 API 索引和 tracker。模块搜索、读文档和 PSI 指针恢复放在能明确检查平台条件的位置。
- [ ] 逐一消除重复转发、无效参数和多层 read action。入口拥有读锁或明确要求调用者提供，避免相互套用。保护取消、项目关闭、跨项目元素、文件无效、Dumb Mode 和并发读。

### K1　贯穿各批 · Kotlin 阅读验收

- [ ] 从 [FileScope:50](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/FileScope.kt#L50) 开始做一次等价清理。绑定局部 `region`，合并重复终点计算。保留 EOF、空区间与同长度覆盖的测试。为坐标转换使用有含义的命名参数。
- [ ] 一段只做一个判断。状态推进用 `for`，穷尽分类用 `when`，单值投影用表达式，简单失败用早返回。删除嵌套 `let` 中不必要的非局部返回。`runCatching` 不得吞取消。
- [ ] 每个暴露出来的布尔参数说明会改变哪一个结果。不改变结果的删除。互斥状态用封闭变体，真正独立的维度保留独立。优先删除多余输入，不把长参数表原封不动装进万能 context。
- [ ] 将短且必须一起理解的私有类型靠近使用者。按动作命名入口，名称要准确表达过滤、替换、解析、恢复或猜测。删除不提供信息的转发和 KDoc。保留解释“为什么”的注释，例如零参根、namespace 恢复、继承冲突和类型证据缺失。
- [ ] 快照按边界冻结，明确何处按值、何处按身份比较。消除纯重复的 equals/hashCode 和每次取值复制，不牺牲原有可变输入隔离测试。不要机械把所有类变 data class。
- [ ] 对 [文件索引](inventory.csv) 中无外部类型提及的条目逐项核查扩展函数、注册、同文件调用及测试。给每份并行模型选择接入、合并、移到测试或删除，并记录决定。禁止仅凭引用计数删除。
- [ ] 各批结束做一次陌生读者复述。选 `target → on_load → t:name()` 和 `import → alias → member` 两例。读者能指明语法角色、执行前态、获胜声明、可信程度、IDE 展示和缓存失效点。若同一问题还要读两条互不关联的实现，继续合并。

### V1　性能验收任务 · 先测再缩小重算

- [ ] 记录小文件、200 个 target、每个含 10 个调用、深层嵌套回调、多文件 import 四类场景。测首次分析、无修改重复、单键编辑、无关文件改动、补全和快速导航。相同设备下记录样本数、中位数、P95、取消延迟与分配情况。不将冷启动与热查询混为一组。
- [ ] 记录每请求的 `regionAt`、声明枚举、`classify`、`validate`、导入收集、模块读取与临时解析、项目索引构建次数。先消除可数重复，比较增长趋势，再决定是否做区间索引。避免无测量地增加多层缓存。
- [ ] 一次文件快照只扫描一次直接导入与前文错误位置。同一查询复用解析过的模块和作用域。新建、删除、移动、外部更新、未保存更改、工具链切换、关闭项目均验证正确失效。缓存不泄漏跨请求的活动 PSI。
- [ ] 热路径长遍历可取消。比较 UI 线程文件读取与大范围锁占用；遇到不可访问记录具体原因，不静默转成“没有这个符号”。附变更前后数据与仍未解决的风险。

### Z1　提交给负责人复核前

- [ ] 对照 [实测表](Evidence.md) 逐条填入修复前、修复后、测试名与未覆盖范围。阻断项均需有可复现的后验断言。未验证的动态场景明确写出降级方式。
- [ ] 跑相关的纯模型、平台、边界、注册与行为测试，再按实验记录执行不带临时脚本的语言套件。确认报告里没有探针方法充数，检查实际执行、跳过和失败情况。涉及构建生成的变动验证干净生成。
- [ ] 在目标 CLion / IDEA 环境做真实交互验收。打开项目、等待目录、切换工具链、索引中输入、展开结构到叶、补全并插入、转定义、查找用法、改名与撤销、改外部模块、重开文件。记录平台版本、证据和被跳过的场景。
- [ ] 更新面向维护者的一页入口说明，给出当前生产路径、两个真实样例和仍未知的边界。删除已失效的旧迁移承诺与无实际消费的过渡路径。保留历史审计的日期和适用版本。
- [ ] 交付本地变更摘要、验证结果和剩余风险；不直接向上游发 PR 或评论。
