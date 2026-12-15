# Xmake Lua 语言支持架构审查

> **历史记录（旧线）。** 本文写于 Preview V3 及更早的线，提交号与判断属于旧线；新一轮审核从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。

2026-12-13 · `feature/xmake_lua_support/preview-v2` · `90d80bab129f70035b5e18a109a34ce564a27c28`

[执行清单](Luna.md) · [复现实验与来源](Evidence.md) · [逐文件索引](inventory.csv)

## 1　先看系统怎样工作

打开 `xmake.lua`，插件先把 Lua 变成 PSI。此后并没有一个统一的“理解这份文件”的步骤。编辑器按需发起几种查询，分别组合文件区间、Lua 声明、Xmake 目录和模块搜索。**能否读懂的关键，在于能不能从某个标识符一直追到“为什么选中了这个声明”。目前追到一半，就要切换到另一条独立做判断的路径。**

```mermaid
flowchart TB
  XML["plugin.xml · xmake.lua"] --> P["Lua grammar → ParserAdaptor → PSI"]
  P --> L["声明、调用形状、文本恢复"]
  P --> D["XMakePsiDomainInterpreter → FileScope"]
  D --> U["结构视图、折叠、缩进"]
  D --> C["PsiApiLookupContext"]
  D --> I["导入扫描、可见性、绑定"]
  L --> I
  I --> M["文件查找、导出扫描、模块索引"]
  S["XMakeRuntimeCatalogService"] --> K["CatalogSnapshot → ProjectApiIndex"]
  K --> M
  K --> F["XMakeApi 项目服务"]
  I --> F
  C --> A["调用及标识符分类 → IdentifierFactsCache"]
  F --> A
  L --> A
  A --> H["高亮、校验、未解析检查"]
  A --> R["引用资格 → 再次找声明 → 真 PSI 或合成 API"]
  L --> R
  F --> R
  C --> E["补全位置恢复 → 候选收集 → 插入"]
  L --> E
  F --> E
  S --> Y["策略目录 → 字符串补全、警告"]
```

图中箭头表示供给关系，省略适配层。上图只画当前产品走的路。`language` 这个最内层包主要注册语言、文件类型与位置对象。实际支持横跨以下九块，均属同一 Gradle 生产源集里的包，边界主要靠代码约定维持。

| 范围 | 文件 / 行 | 今天承担的工作 | 判断 |
|---|---:|---|---|
| `lang/lua` 含 grammar 与 Java 基类 | 91 / 5,788 | 语法、PSI、词法可见性、通用编辑器操作 | 有清楚的宿主边界。调用形状与词法角色需要收口 |
| `lang/xmake/language` | 9 / 189 | 文件、语言、解析注册、坐标、文件角色 | 小且自然。角色尚未驱动解释器 |
| `xmake/description` | 37 / 2,522 | 配置、命名空间、实体、include、策略、预加载事实 | 领域概念有用。区间解释器另行实现了大量规则 |
| `xmake/script` | 34 / 1,606 | 环境写入、生命周期、模块、实例 | 能表达绑定历史。真实导入仍主要走列表合并 |
| `xmake/catalog` | 10 / 597 | 目录内容、来源、版本、API 和策略类型 | 有清晰的快照协议。可用性与分析包双向依赖 |
| `xmake/modules/path` | 1 / 63 | 模块路径工具 | 应与模块路径值及搜索约定一起读 |
| `xmake/analysis` | 212 / 13,471 | 映射 PSI、位置上下文、查询、索引、文件系统、推断、解析 | 主要阅读成本在这里。同名业务被分散到多个处理步骤 |
| `xmake/ide` | 63 / 3,931 | 补全、引用、检查、视图、格式、设置等扩展 | 入口清楚。补全和缩进仍自己推导语义 |
| `lang/intellij/project` 与 `project/language` | 3+3 / 426+616 | 项目服务组合、运行时目录获取 | 目录获取有边界。项目服务被分析层反向调用 |

共 **463 个生产源码文件，29,209 行**，含空行和注释。另核对 [插件注册](../../../src/main/resources/META-INF/plugin.xml#L70)、模板和配色入口。未延伸审查构建、调试、运行配置等功能。逐文件索引覆盖上述文件，核心链路做源码追踪与样例验证，外围文件做边界、调用和重点实现检查。没有把全量清点当成逐行正确性保证。

### 用一段代码定位每条主线

```lua
target("demo")
    add_imports("core.base.json")
    on_load(function(t)
        local name = "fallback"
        print(t:name(), json.encode({name}))
    end)
```

1. **这是谁的语言？** [注册入口](../../../src/main/resources/META-INF/plugin.xml#L74) 按文件名识别 `xmake.lua`。[XMakeParserDefinition:5](../../../src/main/kotlin/io/xmake/lang/xmake/language/XMakeParserDefinition.kt#L5) 给通用 Lua parser 注入语言、元素类型和文件工厂。[LuaParserDefinition:65](../../../src/main/kotlin/io/xmake/lang/lua/parser/LuaParserDefinition.kt#L65) 把规则转换成专门的 PSI。自动接管普通 `*.lua` 不在当前注册范围。导入文件另有非物理解析路径。
2. **这个位置在做什么？** [XMakePsiDomainInterpreter:91](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/XMakePsiDomainInterpreter.kt#L91) 打开 target 帧，`on_load` 函数体成为 script 区间。[FileScope:50](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/FileScope.kt#L50) 以区间选择决定位置状态。[PsiApiLookupContext:29](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/PsiApiLookupContext.kt#L29) 为结构入口反查父区间。这种补丁源自“入口名已落在自己开启的区间里”。把进入前、体内、返回后三个状态显式保存，入口就能直接查进入前。
3. **`t` 和 `name` 指谁？** [LuaLexicalNameResolver:83](../../../src/main/kotlin/io/xmake/lang/lua/psi/lexical/LuaLexicalNameResolver.kt#L83) 从内向外枚举声明，[VerifiedHookParameterTypeInference:21](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/inference/hooks/VerifiedHookParameterTypeInference.kt#L21) 识别回调首参，[VerifiedHookReceiverTypeResolver:18](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/inference/hooks/VerifiedHookReceiverTypeResolver.kt#L18) 查所属配置、钩子表与实际目录，推断 `t` 为 target。`t:name` 的 `name` 是成员槽，`{name}` 的 `name` 是变量读取。当前导航会把前者也交给裸名查询。
4. **`json` 从哪里来？** [ImportLookupCacheCollector:11](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/cache/ImportLookupCacheCollector.kt#L11) 收集脚本 import 和描述侧 add_imports，[ImportDeclarationReachability:12](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportDeclarationReachability.kt#L12) 按位置、根与区间过滤，[ImportLookupViewAssembly:37](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportLookupViewAssembly.kt#L37) 延迟装配，[ImportModuleExportsResolver:32](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/ImportModuleExportsResolver.kt#L32) 依次尝试文件、父模块接口和索引。导入来源与绑定位置必须独立。仅用模块路径表示二者会丢失别名和遮蔽。
5. **谁告诉编辑器？** [XMakeAnnotator:15](../../../src/main/kotlin/io/xmake/lang/xmake/ide/annotation/XMakeAnnotator.kt#L15) 和 [XMakeUnresolvedSymbolInspection:14](../../../src/main/kotlin/io/xmake/lang/xmake/ide/inspection/XMakeUnresolvedSymbolInspection.kt#L14) 消费诊断投影，[IdentifierHighlightQuery:20](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/highlighting/IdentifierHighlightQuery.kt#L20) 另算校验。[XMakePsiReference:53](../../../src/main/kotlin/io/xmake/lang/xmake/ide/reference/XMakePsiReference.kt#L53) 先算资格，再用 [IdentifierReferenceDeclarationResolver:29](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/reference/IdentifierReferenceDeclarationResolver.kt#L29) 重找声明。[XMakeCompletionProvider:44](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/XMakeCompletionProvider.kt#L44) 自行识别上下文，[XMakeCompletionCandidateCollector:86](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/candidates/XMakeCompletionCandidateCollector.kt#L86) 按来源去重。结构树、折叠、格式直读区间。策略字符串直接访问独立目录。
6. **目录怎么进来？** [XMakeRuntimeCatalogService:61](../../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogService.kt#L61) 响应刷新请求，取当前工具链，分开发布 API 和策略快照。[ProjectApiModelComposition:17](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/ProjectApiModelComposition.kt#L17) 组合结构模型、运行时项、task 和 policy 补偿。[ProjectApiIndex:28](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/ProjectApiIndex.kt#L28) 以来源、快照、修订复用索引。`show -l apis` 给出名字；名字出现、此位置可用、调用后返回什么类型是三件不同的事。

### 第二套设计接到了哪里

| 设计意图 | 已存在的构件 | 当前接线 |
|---|---|---|
| 从真实调用推导作用域 | [PsiDescriptionScopeCallResolver:19](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/description/PsiDescriptionScopeCallResolver.kt#L19)、[DescriptionScopePointStateProducer:6](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopePointStateProducer.kt#L6)、[DescriptionScopeReducer:71](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopeReducer.kt#L71) | 有进入、活动、后继和不确定性。文件解释器仍按首个名字和手写栈生成区间 |
| 文件角色、描述上下文、脚本生命周期独立 | [XMakeExecutionContextDerivation:24](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/XMakeExecutionContextDerivation.kt#L24)、[DescriptionExecutionContextProjection:14](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/description/DescriptionExecutionContextProjection.kt#L14)、`LifecycleSlotContract` | 文件根固定为 DESCRIPTION，普通函数体默认 SCRIPT，`DomainKind.CONFIGURATION` 兼任阶段和配置 |
| 通过实体传播根贡献、脚本预加载 | `DescriptionEntityGraph`、`DescriptionAddImportsOwnerCorrelation`、`DescriptionRootContributionPropagationProjection` | include 能跳文件。实际预加载按区间匹配，未按实体合并 |
| 以实际脚本环境决定注入名 | [ScriptImportRequestBindingProjection:11](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/script/imports/ScriptImportRequestBindingProjection.kt#L11)、[ScriptImportEffectiveBindingProjection:14](../../../src/main/kotlin/io/xmake/lang/xmake/script/environment/ScriptImportEffectiveBindingProjection.kt#L14)、`ScriptEnvironmentMutationReducer` | 解析器写入两份选项，实际绑定从 `spec` 计算，未消费这条环境模型 |
| 多来源解析给出可信结论 | [XMakeResolutionComposer:32](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/XMakeResolutionComposer.kt#L32)、[LuaLexicalPrefixResolutionOutcomeProjection:19](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/LuaLexicalPrefixResolutionOutcomeProjection.kt#L19) | 生产接入的组合器只拿到 Lua 词法前缀。`IdentifierSemantics.resolution` 和 `resolutionOutcome` 并列，导航和诊断并未统一消费后者 |
| 每种 IDE 操作只投影一次 | `CallSemanticQuery`、`MemberSemanticQuery`、`IdentifierSemanticQuery`、`IdentifierCompletionQuery` | 这些类型没有在其他生产文件中发现显式使用。引用直接用 `IdentifierSemanticProjection`，补全直接用 collector |

静态索引中 34 个源码文件的顶层类型未在其他受查生产文件中出现，且未匹配 plugin.xml 类名。它是复查名单，可能含同文件调用和非类型入口，**不能直接当作删除名单**。上表各条另沿生产入口核过。设计是否完成要看消费者实际拿到了什么。

## 2　总体裁决

**保留 Lua 宿主、PSI、目录快照和薄的编辑器适配。重做从位置到绑定、再到编辑器答案的主链。当前版本不宜直接上线。** 最严重的风险是图中不同分支对同一段源代码给出互相矛盾的答案。另有可重复的结构树自包含、合法语法报错和冷启动误报。已有设计值得用，但整体一次切换会同时改动太多行为。

我判断“优美”的标准是，读者在一个入口能依次回答四个问题。眼前是什么语法角色。这里执行到哪一步。这个名字由谁提供。证据不足时编辑器应做什么。每一步读一个小而有含义的函数即可，遇到复杂规则再下钻。下面按破坏这条阅读顺序的具体原因展开。


## 3　从用户看到的错误反查设计

证据标识为 **实测** 时，结果来自本轮 IntelliJ Platform 测试夹具，或注明的本机 Xmake。**静态** 表示可以定位到实现，尚未在真实 IDE 操作中测量。P0 是我建议的上线阻断项，P1 是应在正式版收口的行为与维护成本，P2 可独立排期。实验名对应[原始结果](probe-results.txt)。

### B1 · P0　结构树把自己的目标当成孩子　实测

`namespace("demo") → target("app") → target_end() → namespace_end()`。连续取五层子节点，得到 `Namespace@0 → Target@18 → Target@18 → Target@18 → Target@18`。[XMakeDomainStructureViewElement:48](../../../src/main/kotlin/io/xmake/lang/xmake/ide/navigation/structure/XMakeDomainStructureViewElement.kt#L48) 允许所有 `region.root is Namespace` 的节点继续列出该 namespace 的全部配置，目标本身也满足同一个筛选条件。`distinctBy` 只能去掉本层重复项。[XMakeDomainStructureViewModel:15](../../../src/main/kotlin/io/xmake/lang/xmake/ide/navigation/structure/XMakeDomainStructureViewModel.kt#L15) 因而还会继续显示展开标记。这里已证实自包含，未声称 IDE 一定栈溢出。

先限制只有文件与 namespace **声明节点**能拥有孩子。再按打开位置建立直接父子索引。两个同名 namespace 的语义路径可能相同，源代码中的两次出现仍各自拥有孩子。这个区分也适用于下面的导入问题。

### L1 / L3 · P0　成员名、词法变量和写入被当成同一种名字　实测

- `member` 中 `local name=5` 与 `t:name()` 同时出现。回调接收者已知为 target，成员却跳回偏移 6 的局部 `name`。[IdentifierReferenceDeclarationResolver:31](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/reference/IdentifierReferenceDeclarationResolver.kt#L31) 先执行裸名可见性查询，[LuaNameVisibilityResolver:30](../../../src/main/kotlin/io/xmake/lang/lua/analysis/visibility/LuaNameVisibilityResolver.kt#L30) 不知道当前位置是成员。[IdentifierSemanticProjection:72](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/identifier/IdentifierSemanticProjection.kt#L72) 也先找裸名。修一条会留下另一条。
- `write` 中 `local x=0` 后的 `x=1` 没有引用。[LuaReferenceProvider:26](../../../src/main/kotlin/io/xmake/lang/lua/editor/reference/LuaReferenceProvider.kt#L26) 一律排除赋值左侧。`assignfield` 中 `t.name=2` 又会让 `print(name)` 跳到字段名。[PsiPredicates:131](../../../src/main/kotlin/io/xmake/lang/lua/psi/shape/PsiPredicates.kt#L131) 只看父节点是不是变量定义，[LuaNameVisibilityResolver:151](../../../src/main/kotlin/io/xmake/lang/lua/analysis/visibility/LuaNameVisibilityResolver.kt#L151) 把它记成隐式全局。两个错误有相同根因。
- [XMakePsiReference:29](../../../src/main/kotlin/io/xmake/lang/xmake/ide/reference/XMakePsiReference.kt#L29) 在未解析但属于候选时仍可直接改文本，[LuaIdentifier:27](../../../src/main/kotlin/io/xmake/lang/lua/psi/LuaIdentifier.kt#L27) 自行写文档并提交，[LuaDeclarationOwner:21](../../../src/main/kotlin/io/xmake/lang/lua/psi/LuaDeclarationOwner.kt#L21) 假定能转换回 LuaIdentifier。**静态风险**是误改同名字段或漏改写入。尚未模拟完整 Rename 操作，不能由跳转错误直接推断必然损坏文件。

先按语法角色分派。`t:name()` 只对 `t` 做变量查找，再在它的成员集合里找 `name`。裸变量写入先关联可见声明，表字段写入不产生全局名。给导航、查找使用处、改名相同的身份与范围。宁可返回身份未知，也不要把一个可解析但无关的 PSI 交给重构。

### R1 / R3 · P0　名字找到了，检查器仍报未解析　实测

`local f=function() end` 后 `f()` 和 `local function each(cb) cb() end` 都能跳转到对应声明，却报 `Unresolved function`。[CallableClassificationAnalyzer:44](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/CallableClassificationAnalyzer.kt#L44) 优待命名函数语句，[LuaVisibleSymbolResolver:32](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/symbol/visible/lua/LuaVisibleSymbolResolver.kt#L32) 创建的 Local 没有推断类型，[XMakeCallableClassificationAnalyzer:181](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/XMakeCallableClassificationAnalyzer.kt#L181) 又期待它已有 Function 类型。[XMakeIdentifierResolver:54](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/XMakeIdentifierResolver.kt#L54) 把“本地符号，不走 API”表示成 `NotFound`，同文件第 77 行再把 API 没找到当成整个名字没找到。

另一个出口是 `cold`。目录变成 `Unavailable` 后，正确的 `add_files` 产生 `Unresolved function`。[ProjectApiModelComposition:17](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/ProjectApiModelComposition.kt#L17) 仍能合成本地结构项，但运行时项为空。[IdentifierDiagnosticProjection:50](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/diagnostics/IdentifierDiagnosticProjection.kt#L50) 将未解析状态直接投为 ERROR。项目未配置、加载中、刷新失败均需验证。[XMakeApiCallValidation:68](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/validation/identifier/XMakeApiCallValidation.kt#L68) 对注册未知有局部保护，不能保护另一条未解析路径。

**结论要分三步。** 先确定绑定，再判断是否能调用，最后决定是否有足够证据报错。已绑定的参数可以类型未知。目录尚未取得时可继续提供确定的局部与结构补全。只有角色适用、优先来源已穷尽且证据完整时才能断言缺失。不要通过关闭整个 inspection 解决。

### D1 / D2 · P0　文本形状代替执行效果　实测并对照运行时

| 样例 | 插件表现 | 应有结论 |
|---|---|---|
| 局部 `target` 同名函数，或 `target.foo("ghost")` | `shadow`、`dot` 都把下一句判为 target | 被遮蔽或限定的调用不直接产生 DSL 入口。未知副作用按证据处理 |
| `target("a")` 后 `option_end()` | 报错，下一句仍是 target | 本机 3.1.2 已注册的配置 end 清除当前配置。可保留风格提醒，后继回根 |
| `target()` | 产生缺名称错误和恢复帧 | 本机接受零实参，当前 kind 为 target，无命名实体。需与显式 `nil` 和编辑中缺参区分 |
| `target("one", false)` | 下一句为 DESCRIPTION | 本机仍在 one。字典与回调会收束，不能让任意第二实参都收束 |
| 描述阶段调用局部 helper，内部调用配置 API | `helper` 被标为 SCRIPT，给出不可用与未解析两条内部诊断 | 普通函数按调用点执行。可证明时用描述上下文，否则保持未知。呈现层已抑制部分重复 |

[LuaFunctionCall:11](../../../src/main/kotlin/io/xmake/lang/lua/psi/LuaFunctionCall.kt#L11) 取首个后代标识符，[XMakePsiDomainInterpreter:91](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/XMakePsiDomainInterpreter.kt#L91) 直接拿这个名字改变状态，[XMakeConfigurationEntryCall:29](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/XMakeConfigurationEntryCall.kt#L29) 以 `!= PERSISTENT` 收束，[XMakePsiDomainInterpreter:156](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/XMakePsiDomainInterpreter.kt#L156) 把例外名单以外的函数体全部判为脚本。`if` 的分支也被同一可变栈依次遍历。相反，调用分类在 [XMakeCallableClassificationAnalyzer:178](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/XMakeCallableClassificationAnalyzer.kt#L178) 考虑遮蔽。**读懂第一个模块后去读另一个，刚建立的规则就失效了。**

[解释器源码](https://github.com/xmake-io/xmake/blob/master/xmake/core/base/interpreter.lua)将配置种类、当前实例、namespace 栈分开处理。配置回调立即执行，结束时清配置。namespace 回调也立即执行，退出时恢复保存的配置。两者不能共用“总是恢复外层”的规则。调用实参求值发生在进入之前，区域覆盖整句还会误导实参中的嵌套查询。

已有 [DescriptionScopeReducer:124](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopeReducer.kt#L124) 对 end、namespace 保存恢复和不确定范围更合适。但**不能直接换上**。[PsiDescriptionScopeCallResolver:36](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/description/PsiDescriptionScopeCallResolver.kt#L36) 把已知非直接调用与未知都投成 Indeterminate，[DescriptionScopePointStateProducer:41](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopePointStateProducer.kt#L41) 会让后续全部未知。要区分“无此结构效果”“副作用未知”和“确知转换”，识别零参根、未知控制流及其重新汇合。先从 PSI 与已知前态生成观察，不可反过来调用依赖完整文件模型的 `VisibleSymbolResolver`，否则可能递归建模。

### I1 / I2 · P0　同一导入的写入位置、模块身份、局部捕获混在一起　实测

```lua
import("core.base.json", {alias="a"})
import("core.base.json", {alias="b"})
a.encode({})
```

`alias` 跳到第二条 import。[ImportBindingDestination:10](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportBindingDestination.kt#L10) 的相等性仅含合并后的模块、来源类别、是否捕获。[ImportBindingDestinationIndex:22](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportBindingDestinationIndex.kt#L22) 用它作为声明指针的键。两个别名指向同一模块时键相等，第二次赋值覆盖第一次。修复点在声明身份。把声明指针挂在独立绑定事件上，目标模块只保留可共享的导出。给数据类增加别名只能修这个例子，同名重复导入仍然需要出现位置。

- `key` 中 `{['alias']='lib'}` 导致 `lib` 未解析。[ImportCallOptionsParser:15](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/script/imports/ImportCallOptionsParser.kt#L15) 与同文件 53 行分别按后代和直接字段解析。[PsiScriptImportCallParser:67](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/script/imports/PsiScriptImportCallParser.kt#L67) 两份都存，[PsiImportBindingProjection:40](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/PsiImportBindingProjection.kt#L40) 只读第一份。动态值也会被当成默认值。
- `super` 中 `inherit` 后的 `_super` 未解析。[PsiImportBindingProjection:11](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/PsiImportBindingProjection.kt#L11) 明确排除继承接收者，另一份 [ScriptImportEffectiveBindingProjection:30](../../../src/main/kotlin/io/xmake/lang/xmake/script/environment/ScriptImportEffectiveBindingProjection.kt#L30) 实际有这条规则。本机验证普通继承既合并函数，也注入 `_super`。匿名继承仍合并但不注入，需分开建模。
- `before` 中 `if false then import(...) end` 后仍能跳到该导入。[ImportDeclarationReachability:17](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportDeclarationReachability.kt#L17) 把区间和文本顺序当作必然执行。[XMakeCallKnownnessRules:55](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/member/XMakeCallKnownnessRules.kt#L55) 又把位置传成 `null`，退化成文件汇总。静态可排除的分支应排除，其余用可能集合，绝不能用“最后扫描到”代替“最后执行”。
- **静态**　[XMakeImportedModuleMemberResolver:98](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/XMakeImportedModuleMemberResolver.kt#L98) 找到捕获声明并传下去，[ImportMemberResolver:110](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/ImportMemberResolver.kt#L110) 明确忽略 `declarationScope`，再按名字找首个捕获。[XMakeIdentifierResolver:113](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/XMakeIdentifierResolver.kt#L113) 还会跳过本地接收者的物理声明定位。给两个块内同名的 `local m=import(...)` 加用例，沿 Lua 声明身份回到实际初始化器。捕获与环境注入是两条独立关系。

### M1 · P0　把普通 Lua 表当成 Xmake 沙箱导出　实测

`local M={}`、`M.answer=42`、`function M.inner() ... end`、`function plain() ... end`、`return M`。[LocalModulePsiExportScanner:18](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/LocalModulePsiExportScanner.kt#L18) 的正则发现 M 和字段，[LocalModuleExportsAssembler:41](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/LocalModuleExportsAssembler.kt#L41) 把它们做成 API。夹具的名字列表是 `inner, plain, answer`。本机普通脚本 `import` 得到 `nil, function, nil`，只有 `plain` 可调用。对应 [sandbox:module](https://github.com/xmake-io/xmake/blob/master/xmake/core/sandbox/sandbox.lua) 比较加载前后的环境，导出新增公开函数。`return M` 在其他加载路径可以有其他含义，结论限制在已验证的沙箱路径。

当前 `ModuleExportSurface.Partial` 是正确的保守选择，但列表里的每一个肯定候选仍需要依据。另见 [ResolvedModuleFileExportsStrategy:54](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/ResolvedModuleFileExportsStrategy.kt#L54)，名为 `mergeXmakeSourceApis` 的实现是索引非空时整表替换。[ImportedModuleMemberLookup:43](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/ImportedModuleMemberLookup.kt#L43) 本地缺项又查同路径目录。区分实体来源、声明位置、静态候选和加载成功，避免不同来源互相补出不存在的成员。

### D3 / H1 / H2 · P1，其中错误确定性按 P0 处理　实例与源码区间不一一对应

- **实测**　同一个 `target("foo")` 第一次 `add_imports`，第二次声明 `on_load`，本机回调看到 `json`，插件 `reopen` 却报未解析。[PsiDescriptionAddImportsOwnerScopeGate:20](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/hooks/PsiDescriptionAddImportsOwnerScopeGate.kt#L20) 只返回配置种类，后续要求区域包含当前点。应以种类、命名空间、名字及本次项目解释上下文归并实体，再把预加载交给相应回调。[target 脚本选择](https://github.com/xmake-io/xmake/blob/master/xmake/core/project/target.lua)在执行前注入 imports。
- **实测**　`rule("r")` 的 `on_load` 在应用到目标时收到 target，本机打印 `rule foo`。插件 `rule` 推断为空。`hook` 正常推断 target，但局部函数 `on_load` 调用 `f(42)` 的 `hookshadow` 也推断出 target。[LuaCallbackContextResolver:63](../../../src/main/kotlin/io/xmake/lang/lua/psi/host/LuaCallbackContextResolver.kt#L63) 找包含的第一个函数体，[VerifiedHookReceiverTypeResolver:20](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/inference/hooks/VerifiedHookReceiverTypeResolver.kt#L20) 把 owner 当首参类型，显式排除 rule。要同时验证已绑定的钩子、实参位置与参数表。只增加 rule 分支解决不了误判。
- **实测**　`local a=t` 后 `a=1`，再读 `a` 仍为 target。[IdentifierTypeInference:97](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/inference/identifier/IdentifierTypeInference.kt#L97) 跟声明初始化式，未跟踪到达此处的写入。优先让重新赋值消除旧类型，再按需增加控制流。对象方法返回类型没有可靠元数据时维持未知是对的。
- **静态**　[StaticDescriptionIncludeSelectionProducer:125](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/project/StaticDescriptionIncludeSelectionProducer.kt#L125) 支持按顺序选取明确相对路径，未知时保留前缀。[XMakeIncludeReferenceResolver:64](../../../src/main/kotlin/io/xmake/lang/xmake/ide/reference/XMakeIncludeReferenceResolver.kt#L64) 为跳转重新选择，文件模型里的 `includeSelections` 没有其他生产读取者。`includes` 的“跳到文件”和“在父调用点解释子文件”是两种服务。后者要跟踪调用次序、根贡献、命名空间及返回后的状态。相同文件可能被重复执行，检测递归应检查活动链。优先处理确定的相对路径，glob、addon 与动态路径可先保守。


### G1 / L2 · P0　Lua 宿主的语法与作用域　实测

1. [LuaParserATNSimulator:31](../../../src/main/kotlin/io/xmake/lang/lua/parser/LuaParserATNSimulator.kt#L31) 只要语句以 `NAME (` 开始就强选函数调用。`factory().value = 1` 在实际 Xmake 中赋值成功，插件在点号报错。[LuaParser:108](../../../src/main/antlr/io/xmake/lang/lua/grammar/LuaParser.g4#L108) 本已有以调用为前缀的变量规则。把合法语句先交给常规预测，恢复只处理真的不完整输入，保护原有残缺 callback 的局部恢复。
2. [LuaParser:96](../../../src/main/antlr/io/xmake/lang/lua/grammar/LuaParser.g4#L96) 把所有二元位运算放在同一个最低级。实测 `a & b == 0` 成了 `a & (b == 0)`，`1 | 2 & 4` 成了 `(1 | 2) & 4`。本机后者值为 1。按 [Lua 运算符优先级](https://www.lua.org/manual/5.4/manual.html#3.4.8) 为支持这些运算的方言分层。[LuaLexer:72](../../../src/main/antlr/io/xmake/lang/lua/grammar/LuaLexer.g4#L72) 的短串还允许裸换行，95 行保留其他宿主的特殊转义。保留编辑中恢复，但将容错 token 与合法字面量区别开来。
3. `repeat local done=true until done` 的末尾 `done` 被误报。条件在语法树中是 block 的兄弟，[LuaLexicalNameResolver:125](../../../src/main/kotlin/io/xmake/lang/lua/psi/lexical/LuaLexicalNameResolver.kt#L125) 只向祖先查找。按 [Lua 可见性](https://www.lua.org/manual/5.4/manual.html#3.3.4) 为该条件增加声明入口。另测 `:: finish ::` 配 `goto finish` 和 `s . x`，分别误报标签不可见和变量未解析。[PsiPredicates:142](../../../src/main/kotlin/io/xmake/lang/lua/psi/shape/PsiPredicates.kt#L142)、163 用相邻叶子，遇到空白就改变语义。
4. **要保住的例子**　`init` 中 `local n=n` 的右值指外层，`recur` 中递归函数名指自己。现有 `processDeclarations` 和边界控制有价值。先补回归，再精简 [LuaLexicalDeclarations:82](../../../src/main/kotlin/io/xmake/lang/lua/psi/lexical/LuaLexicalDeclarations.kt#L82) 的先全收集后排序。

### C1 / C2 · P1　目录、工具链和刷新　静态风险，冷启动误报已实测

- [CatalogSnapshot:63](../../../src/main/kotlin/io/xmake/lang/xmake/catalog/CatalogSnapshot.kt#L63) 按内容变更修订号，失败保留上次成功，思路很好。同一工具链瞬时失败适合这样做。[XMakeRuntimeCatalogService:97](../../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogService.kt#L97) 缺 profile 或 toolkit 时直接返回，190、231 行失败复用旧成功值，未见以当前工具链隔离。A 成功后切到 B，B 不可用时有沿用 A 的风险。[XMakeModuleSearchEnvironment:15](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/XMakeModuleSearchEnvironment.kt#L15) 又从进程环境找目录。应把来源、版本、可确定的搜索根与一次请求绑定，避免目录和源码来自不同安装。
- [XMakeRuntimeCatalogService:89](../../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogService.kt#L89) 初次查询只要尚未尝试就反复向带 debounce 的通道发信号，失败后又依赖外来触发。测试持续打字、工具链晚到、无 profile、切换、取消与旧请求晚返回。[XMakeRuntimeCatalogRefresh:63](../../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogRefresh.kt#L63) 严格比较七个键。新增键的兼容策略要明确；字段类型损坏和新增扩展键分开报告。第 114 行对 JsonPrimitive 只取 content，数字等也可能作为名字通过。
- [DescriptionApiRegistrationProjection:25](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/DescriptionApiRegistrationProjection.kt#L25) 用脚本组同名推断描述侧内建，50 行再次检查同一条件，后者不可达。[XMakeRuntimeCatalogRefresh:190](../../../src/main/kotlin/io/xmake/project/language/XMakeRuntimeCatalogRefresh.kt#L190) 的注册导出器只给 `project.apis`。[ApiContextualAvailability:17](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/ApiContextualAvailability.kt#L17)、[ProjectApiModelIndex:40](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/ProjectApiModelIndex.kt#L40) 与 [XMakeApiCallValidation:59](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/validation/identifier/XMakeApiCallValidation.kt#L59) 分别解决可见、可补、可诊断。把实际注册来源、当前配置与根 fallback 的查找顺序做成一次可追溯决策，拿不到依据时保留未知。不要凭名字组推断实现。`task` 与 `set_policy` 的本地补偿保留来源和版本用例。
- [SyntheticApiDeclarationIndexBuilder:13](../../../src/main/kotlin/io/xmake/lang/xmake/ide/navigation/SyntheticApiDeclarationIndexBuilder.kt#L13) 按 fullName 去重，[XMakePsiReference:16](../../../src/main/kotlin/io/xmake/lang/xmake/ide/reference/XMakePsiReference.kt#L16) 也按 fullName 比较。同名跨域 API 是否应共用声明取决于是否确是同一个公开接口。给脚本与描述侧同名、不同来源同名做对照，不能只凭字符串断定同一身份。

### E1 / E2 / E3 / D4 · P1　编辑器开始重做语义分析

- **补全**　[CompletionLookupContextResolver:198](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/context/CompletionLookupContextResolver.kt#L198) 按 SCRIPT > CONFIGURATION > DESCRIPTION 选更具体的上下文。[XMakeApiCompletionSource:74](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/candidates/XMakeApiCompletionSource.kt#L74) 在实例补全里可强制改成 SCRIPT。[CompletionReceiverResolver:103](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/member/CompletionReceiverResolver.kt#L103) 取区间里靠后的标识符先猜绑定，复杂路径可能误用同名局部。[XMakeCompletionProvider:178](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/XMakeCompletionProvider.kt#L178)、200 再从文本找一次接收者和前缀。原文件、补全副本、光标偏移必须先归一一次。错误恢复候选要标明依据，不能倒灌成稳定查找结果。
- **优先级**　[XMakeCompletionCandidateCollector:89](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/candidates/XMakeCompletionCandidateCollector.kt#L89) 先 builtin module，后 imported receiver，先顶层 API，后 inherited；[XMakeVisibleOverlaySymbolResolver:22](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/symbol/visible/xmake/XMakeVisibleOverlaySymbolResolver.kt#L22) 先 synthetic，再 builtin；[VisibleModuleLookup:111](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/VisibleModuleLookup.kt#L111) 又先 builtin。名字相同，候选展示、插入模板、实际跳转可能选择不同来源。可对候选作不同排序，但获胜的绑定必须一致。区分“可建议导入”和“此刻可直接引用”。
- **策略**　实测 `set_policy('build.' .. suffix, true)` 被 [PsiDescriptionPolicyNameExtractor:21](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/description/policy/PsiDescriptionPolicyNameExtractor.kt#L21) 提取为 `build.`。[XMakePolicyAnnotationStage:15](../../../src/main/kotlin/io/xmake/lang/xmake/ide/annotation/policy/XMakePolicyAnnotationStage.kt#L15) 拿这个片段查目录会有误警风险。仅在整个实参静态可知且调用已被确认时校验。输入中未闭合字符串依旧可以补全。与 [XMakePolicyCompletionSource:18](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/candidates/XMakePolicyCompletionSource.kt#L18) 共用按修订编好的名称集合。
- **缩进和结构**　[XMakeLuaBlockIndentation:35](../../../src/main/kotlin/io/xmake/lang/xmake/ide/formatting/XMakeLuaBlockIndentation.kt#L35) 再按首叶认结构，92 行用“含函数体”代表自闭合，和配置表入口不一致；102 行将多层 tab 都映射为 continuation。[XMakeLuaFoldingBuilder:54](../../../src/main/kotlin/io/xmake/lang/xmake/ide/folding/XMakeLuaFoldingBuilder.kt#L54) 用首个后代字符串当标题，动态名会拿到内层字面量。[XMakeCompletionInsertHandlers:180](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/insert/XMakeCompletionInsertHandlers.kt#L180) 又维护一张 end 关键字表。让三者读同一份结构记录，仍由各自决定显示和文本编辑。
- **打字**　[LuaTypedHandler:99](../../../src/main/kotlin/io/xmake/lang/lua/editor/typing/LuaTypedHandler.kt#L99)、125 是两段几乎相同的前后判断，差别是哪个偏移用于转义和字符串。先命名“将插入的位置”和“此刻光标”，再共用一个函数。长括号与注释状态尽量复用现有扫描器。模板、配色、通用注释与语法高亮入口本身没有理由重写。检查真实 Enter、粘贴、补全插入、格式化再格式化的稳定性。
- **诊断归属**　[DiagnosticPresentationPolicy:15](../../../src/main/kotlin/io/xmake/lang/xmake/ide/diagnostics/DiagnosticPresentationPolicy.kt#L15) 明确谁负责呈现，值得保留。但 `PsiDomainDiagnosticQuery` 和 `importDiagnostics` 没有通往编辑器的完整消费链。解释器产生的 EOF 未闭合 namespace 问题不在任一标识符上。文件问题要有文件级出口和可见锚点，内部加载失败不能直接指责用户脚本。

## 4　把可读性落到每一个尺度

### 一行和一段

**把一个有名字的观察只做一次。** [FileScope:50](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/FileScope.kt#L50) 为构造一个状态调用七次 `regionAt(offset)`，每次都会筛选并排序。读者必须确认七次取到的是同一个东西。首先可以作下面的等价改写，无须改动区间规则。

```kotlin
fun stateAt(offset: Int): DomainState {
    val region = regionAt(offset)
    val location = SemanticLocation(
        fileIdentity = fileIdentity,
        offset = offset,
        rangeStartOffset = region.rangeStartOffset ?: offset,
        rangeEndOffset = region.rangeEndOffset ?: offset,
    )
    return DomainState(
        location = location,
        domain = region.domain,
        configurationType = region.configurationType,
        root = region.root,
        region = region,
        evidenceSource = region.evidenceSource,
        issues = issuesAt(offset),
    )
}
```

[PsiDomainFileModel:37](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/PsiDomainFileModel.kt#L37) 又在每个候选的 filter 内求所有区间的最大终点。[DomainRegionSelection:10](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/DomainRegionSelection.kt#L10)、FileScope、ImportDeclarationReachability 还各有“包含”定义。统一空区间与半开区间，光标 EOF 和声明可见性若需要不同规则，分别用会说明目的的名字。

**让条件准确描述事实。** [XMakePsiDomainInterpreter:95](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/XMakePsiDomainInterpreter.kt#L95) 的 `isDescriptionApi` 只代表遍历阶段；[LuaParserBase:13](../../../src/main/java/io/xmake/lang/lua/grammar/LuaParserBase.java#L13) 的 `IsFunctionCall` 实际为 NAME 后面不是左括号的预测条件；`mergeXmakeSourceApis` 是二选一；`resolveLocal` 包括隐式全局；`isSelfClosingConfiguration` 还包含动态未知。优先修改会误导下一位调用者的名字，不批量更名。

**别把控制流藏进接收者和标签。** [CallableClassificationAnalyzer:19](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/CallableClassificationAnalyzer.kt#L19) 在 `?.let { return ... } ?: ...` 里混用非局部返回和 Elvis，声明变量甚至没用到。[XMakeCallableClassificationAnalyzer:66](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/XMakeCallableClassificationAnalyzer.kt#L66) 的 `isUnqualifiedCall` 所有能走到尾部的分支都为 true。[LocalModulePsiExportScanner:31](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/LocalModulePsiExportScanner.kt#L31) 在 filter 内重算整份声明列表。用明确分支、局部值、`firstNotNullOfOrNull` 或早返回，让每条分支只回答一个问题。

### 函数和类

**以调用角色组织函数。** [XMakeCallableClassificationAnalyzer:54](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/XMakeCallableClassificationAnalyzer.kt#L54) 在同一段里处理读锁、语法、接收者、目录、遮蔽、恢复与分类。[XMakeMemberCallResolver:91](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/member/XMakeMemberCallResolver.kt#L91) 得到 `callKind` 后再强转类型。[CallAnalysis:18](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/classification/call/CallAnalysis.kt#L18) 的来源、意图和分类可以构造互相矛盾的组合。建议让类别携带必要参数，Kotlin 的穷尽式 `when` 就能说明主流程。以下是方向示例，供迁移时对照，不要求逐字照搬。

```kotlin
internal sealed interface NameUse {
    data class Read(val name: String) : NameUse
    data class Write(val name: String) : NameUse
    data class Member(val receiver: Receiver, val key: String, val access: Access) : NameUse
    data class Label(val name: String) : NameUse
}

internal fun resolve(use: NameUse, at: Position): BindingResult =
    when (use) {
        is NameUse.Read -> lookupName(use.name, at)
        is NameUse.Write -> lookupWrite(use.name, at)
        is NameUse.Member -> lookupMember(use.receiver, use.key, use.access, at)
        is NameUse.Label -> lookupLabel(use.name, at)
    }
```

调用是对某种读取或成员访问再施加的操作。声明、固定表键、恢复中的输入要在构建请求时分开。`Receiver`、`Position` 等是示意类型。不要再添加一套平行的公开 API。优先让现有 `XMakeResolutionOutcome` 或缩减后的同一协议承担答案，并删除另一套可独立赋值的结论。保持“无此来源”“有来源但不知道”“完整查无”“已绑定但类型未知”的差别。

**把接口留给真正的差异。** [XMakeProjectSemantics:13](../../../src/main/kotlin/io/xmake/lang/intellij/project/semantics/facade/XMakeProjectSemantics.kt#L13) 的抽象父类加多级构造、Components、延迟闭包、大量 open 转发，使读者难以发现 `importScope` 与 `importVisibility` 是同一个操作。`createImportLookup` 的 lookup 参数没有使用。[ProjectImportComposition:24](../../../src/main/kotlin/io/xmake/lang/intellij/project/composition/imports/ProjectImportComposition.kt#L24) 到 [ImportMemberResolver:110](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/ImportMemberResolver.kt#L110) 之间多次传声明开关，[ImportedModuleMemberLookup:32](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/resolution/identifier/ImportedModuleMemberLookup.kt#L32) 却忽略它。[VerifiedHookParameterTypeInference:11](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/inference/hooks/VerifiedHookParameterTypeInference.kt#L11) 的单参重载传 null 后必然返回 null。先消除不可能改变结果的参数和入口。保留必要的项目服务、可替换目录源与有不同策略的文件查找。

**让不变式由构造保证。** [DescriptionScopePointStateProducer:13](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopePointStateProducer.kt#L13) 在 `map` 内更新外部状态，靠 `as Enter` 假定有活动体的事件必然是入口。顺序解释用 `for` 更直白，可让 callback 事件直接持有 Enter。[DescriptionScopeReducer:10](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopeReducer.kt#L10) 用 `require` 限定 call 子集，后面又有 `else -> error`。把能进入、能结束的变体做成明确子集，保留对外部数据的检查。[XMakePsiDomainInterpreter:309](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/XMakePsiDomainInterpreter.kt#L309) 的缩进、`isDescriptionStructureEntryFunction` 等同义转发也该在触及相关代码时一并处理。

**Kotlin 的短和清楚是两件事。** 索引里有 84 处 getter 调用 `toList/toSet/toMap`，66 个显式 `equals`。[IdentifierCompletionQuery:6](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/completion/IdentifierCompletionQuery.kt#L6) 的 Complete 和 Partial 重复快照、相等、哈希；[DescriptionScopePointStateProducer:77](../../../src/main/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopePointStateProducer.kt#L77) 的值对象手写了整套样板。保留可变输入隔离和输出不可污染的约束，在真正的边界冻结一次，内部复用不可变视图。`List` 只读接口本身不能保证不可变。只在相等性确实是按值时用 data class，定位指针、身份和可恢复句柄不可机械替换。`Unknown`、`None` 与 `Partial` 也不要被一个 `T?` 抹平。

### 模块内部与模块之间

生产 import 的方向比目录名更能反映成本。以下统计按文件去重，不是运行时调用次数。

| 关系 | 观测 | 调整 |
|---|---|---|
| Lua → Xmake | 0 个反向 import | 保住 Lua 可独立读的边界。通用 PSI 和编辑器代码可以依赖平台 |
| description / catalog → analysis | 各 3 个文件反向导入 | `ConfigurationDomainType` 在 `DomainState.kt`，`ApiAvailability` 在 context。把配置身份归还 description，把 API 可用性与位置判断分开 |
| analysis → intellij/project | 19 个文件；项目组合也依赖 analysis | 由项目组装实现，分析接收当前请求需要的目录、绑定或模块查询能力。不要将整个服务通过参数原样下传 |
| analysis → ide | [IdentifierHighlightQuery:18](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/query/highlighting/IdentifierHighlightQuery.kt#L18) 引入 IDE 的两个高亮类型 | 将与 UI 无关的高亮分类交给 analysis，或直接在 IDE 映射稳定事实。颜色键只留在 IDE |
| 项目服务 → 类型服务 → 项目服务 | [ProjectBackedXMakeTypeLookup:20](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/typing/ProjectBackedXMakeTypeLookup.kt#L20) 延迟取回 XMakeApi | 真实依赖只是模块可见性及少数类型信息，直接注入这些能力。当前是依赖环，未观察到初始化死锁 |
| 业务概念 → 多处字符串 | 配置种类和关键字在 hooks、add_imports、folding、insert 等处各有 when | 统一结构描述符，区分配置所有者与实例类型。不同概念即使同名也不要合并 |

**建议的最终阅读顺序**是 `Lua PSI → 语法角色 → 当前位置的执行上下文 → 名字/成员绑定 → 可调用性与可用性 → IDE 操作`。用同一条问题线组织文件。描述和脚本有各自的解释规则，项目层提供目录快照、可用搜索根和文件访问。`analysis` 负责组合，`ide` 只做输入恢复和展示。不要把每次查询都变成建完整项目图；用同一来源的可按需计算的结果。不要新建一层与现有逻辑并行的“统一入口”。

### 性能与可取消性也是可读性问题

| 位置 | 可直接从代码数出的工作 | 先做什么 |
|---|---|---|
| [IdentifierFactsCache:25](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/IdentifierFactsCache.kt#L25)、[IdentifierClassificationAnalyzer:28](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/facts/IdentifierClassificationAnalyzer.kt#L28) | 第一次调用分类为 null 时被当成“还没算”再算一次。高亮和诊断还分别校验 | 区分已算无结果和未算。一次注解访问复用校验，不缓存失效的 PSI |
| [LuaLexicalDeclarations:90](../../../src/main/kotlin/io/xmake/lang/lua/psi/lexical/LuaLexicalDeclarations.kt#L90)、[LuaPlainCallObservation:130](../../../src/main/kotlin/io/xmake/lang/lua/psi/host/LuaPlainCallObservation.kt#L130)、[LuaMemberAccess:25](../../../src/main/kotlin/io/xmake/lang/lua/analysis/callsyntax/LuaMemberAccess.kt#L25) | 声明按前缀扫子树后排序，普通调用观察可能扫前文错误，成员查询扫整个调用含回调体 | 按作用域预存直接声明和出错位置。只在调用头查成员，先测扫描次数 |
| [ImportLookupCacheCollector:15](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/cache/ImportLookupCacheCollector.kt#L15)、[ImportLookupCacheViewAssembler:36](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/cache/ImportLookupCacheViewAssembler.kt#L36) | 文件与每个嵌套脚本根重复收集，再去重；新建 view 才做 lazy 解析 | 每个调用点一次收集，归属到所属执行环境。请求内共享绑定与导出 |
| [LocalModuleExportsAssembler:31](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/LocalModuleExportsAssembler.kt#L31)、[LocalModuleTextPsiParser:12](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/modules/LocalModuleTextPsiParser.kt#L12) | 非 XMakeFile 读文档或流，再造 `module.lua`。临时 PSI 上的缓存难以跨查询复用 | 按项目、物理来源、未保存内容版本和目录版本缓存脱离 PSI 的导出。传明确 project |
| [ProjectApiIndex:128](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/catalog/ProjectApiIndex.kt#L128) | 5 处 `create`，每次新建，含文件 import 缓存、模块扫描和合成声明服务 | 每项目共享一套目录索引。避免把完整重建放在 modification tracker 读取路径 |
| [PsiDomainModelCache:21](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/context/PsiDomainModelCache.kt#L21)、[ImportLookupCache:35](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/cache/ImportLookupCache.kt#L35) | 前者只依赖文件却计算 include 文件选择，后者同时依赖全局 PSI 与 VFS。标识符缓存依赖又不同 | 区分纯本文件状态、文件选择、内容、目录与工具链依赖，新增/移动文件和未保存变更做失效测试 |
| [ImportLookup:25](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportLookup.kt#L25)、[ImportLookupView:76](../../../src/main/kotlin/io/xmake/lang/xmake/analysis/imports/lookup/ImportLookupView.kt#L76)、[XMakeModuleCompletionSource:47](../../../src/main/kotlin/io/xmake/lang/xmake/ide/completion/candidates/XMakeModuleCompletionSource.kt#L47) | 多层自行开启 read action；另有 20 处宽泛 Exception 或 RuntimeException 捕获，部分返回空结果 | 划清读锁入口，在长循环检查取消。区分不可访问、无候选和程序错误；保持取消传播 |

以上是复杂度和依赖风险，没有编造毫秒值或认定已发生卡顿。参考 [JetBrains PSI 性能指引](https://plugins.jetbrains.com/docs/intellij/psi-performance.html)。特别注意切换到新模型时不能把所有 evidence、候选及其多次复制都搬到每个字符的热路径上。


## 5　回头看旧审计和测试

先以当前注册和生产代码形成上述判断，再查以下材料。旧结论的日期和基线与本次不同。

- [七月架构规格 §7–8](../../plans/specs/2026-07-13-lang-architecture.md#L279) 已指出配置维度、沙箱写入和继承问题。本次认同这些方向。我的调整是从最小可观察案例接通一个消费者，随即删去重复判断。无需等到完整项目解释器或所有动态行为都确定才开始修复。
- [九月边界文档](../../architecture/lang-boundaries.md#L24) 对不少模型标注了暂无生产消费者；[预览说明](../../plans/2026-09-09-xmake-author-preview.md#L13) 以迁移归档和局部测试描述进展。`cold`、`before` 和 `key` 表明“不确定性不会变成确定错误”还不能作为产品承诺。以前的文件计数也不能直接套用到这个提交。
- [语义问题记录](../../plans/2026-07-27-lang-upstream-semantic-questions.md#L22) 对继承、作用域与预加载有价值。尚未澄清的加载身份和动态效果，可在结果里保留未知。无需为本轮已能复现的问题等待上游答复。
- 原语言测试 2,161 项通过。另跑的 5 个探针方法只记录实际行为，成功运行不代表行为正确。尤其要分开检验模型内部守约与产品用对模型。`src/test/kotlin/io/xmake/lang` 的 447 个 Kotlin 文件中，138 个以 `BoundaryTest.kt` 结尾。部分测试约束目录、文本或调用形状。它们有保护宿主边界的作用，不能代替从真实 PSI 出发的验证。

| 现有用例 | 应怎样处理 |
|---|---|
| [结构树](../../../src/test/kotlin/io/xmake/lang/xmake/ide/navigation/structure/XMakeDomainStructureViewElementTest.kt#L48) | 保留前两层断言，检查孙节点为叶、无祖先回边和同名 namespace 重开 |
| [作用域查询](../../../src/test/kotlin/io/xmake/lang/xmake/analysis/context/PsiDomainContextQueryTest.kt#L18) | 严格区分 end 本身、下一句和 EOF。第 155 行将零参视为缺名，按实测重写。保留未闭合输入恢复 |
| [导入引用](../../../src/test/kotlin/io/xmake/lang/xmake/ide/reference/XMakeImportedBindingReferenceTest.kt#L35) | 两条 `DoesNotExposeSuper` 是插件旧行为，普通继承改为可见。匿名、短名、冲突分别测，别只改断言极性 |
| [模块导出](../../../src/test/kotlin/io/xmake/lang/xmake/analysis/modules/LocalModuleExportExtractorTest.kt#L126) | 如果要保留表成员提取，应明确它只是语法观察。另断言普通沙箱不把这些成员当顶层导出。保留真实内置模块特例的来源证据 |
| [钩子参数](../../../src/test/kotlin/io/xmake/lang/xmake/analysis/inference/hooks/VerifiedHookParameterTypeInferenceTest.kt#L137) | 原例涉及 before_build、project rule、jobgraph。此次只验证目标规则 on_load，不要把整个 rule 类别反向改成 target |
| [目录刷新](../../../src/test/kotlin/io/xmake/project/language/XMakeRuntimeCatalogServiceTest.kt#L43) | 保留空成功、失败沿用、晚到世代与双目录独立。补不同 toolkit 的失效及消费端诊断 |
| [作用域归约](../../../src/test/kotlin/io/xmake/lang/xmake/description/scope/DescriptionScopeReducerTest.kt)、[词法和环境](../../../src/test/kotlin/io/xmake/lang/xmake/analysis/resolution/LuaLexicalSandboxBindingResolutionSourceTest.kt) | 保留纯模型测试，加入真实文件 → 当前点 → 绑定 → 高亮、检查、跳转或补全的贯通用例 |

## 6　推荐的改动次序

第一批先修结构树、会把人带去错误声明的引用、合法输入被误报，以及当前运行时明确否定的推断。第二批把位置、绑定、导出和诊断各自收敛为一条可追踪的路径。最后消掉重复接口、全表扫描和冻结了实现文本的测试，补齐真实 IDE 验收。每次改动都要让读者少追一条分支。若做完一个抽象后，原消费者仍在重算相同答案，这项就还没完成。

具体步骤、前置关系与验收样例在 [Luna 执行清单](Luna.md)。对照本机和夹具结果时使用[实验记录](Evidence.md)。
