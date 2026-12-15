# Preview V3 语言支持验证 —— 结论

> **新一轮审计从 [audit-brief.md](audit-brief.md) 进入。** 那里只陈述系统现状、守规则的测试和已知状态的证据等级，不含上一轮的评价。本目录里只有 `audit-brief.md` 与 `README.md` 描述当前线；其余专题文档、矩阵和 `inputs/` 下的报告都是旧线历史记录，开头有历史说明，只作对照。
>
> 分支 `preview-v6`：2026-12-15 从 `dev` 新建的一条线。前 47 个提交是底座（编译器支持 18 个沿用原提交，其余 29 个重做），后 44 个提交是语言部分，从最终树按依赖顺序一次写成，每个提交只加最终代码，不在后面的提交里删改（建法与验证见 [audit-brief.md](audit-brief.md) 第五节）。`preview-v6` 把审计发现的语言部分修复折回引入它们的提交，树与 `preview-v5` 相比还包含这些修复，提交序列不变。更早的 `preview-v5` 与 `preview-v4` 历史留在同名分支里；下面各专题文档写于更早的线，其中的提交号属于旧线。本目录是 XMake Lua 语言支持
> 正确性验证的产出物：覆盖矩阵、IDE 行为矩阵、样例工程、问题清单。
> 验证日期：2026-11-16，最后更新 2026-12-15。

## 一、结论一句话

**语言核心（lang/）语法支持正确**：Lua 5.4 语法面与 xmake 域语法面在修复 4 个已确认
缺陷后全部验证通过（单元级 2218 例全绿 + 沙箱真实键入实测三项修复均生效）；未发现
崩溃类（P0）缺陷。**但沙箱实测发现两个工程接入层缺陷（I-10/I-11，其中 I-11 为 P1）**：
工程打开后 toolkit 检测无自动触发点 → runtime API catalog 恒空 → API 补全/域校验
在默认打开路径下静默失效。语言引擎本身正确，"开箱可用性"断链在 catalog 供给链上。

> 2026-12-03 补记：语法不再固定为 Lua 5.4。`xmake.lua` 按工程配置的 xmake 自报的 Lua 引擎解析
> （报告未到之前按 5.5，可在 XMake > Lua 里固定），模块搜索目录、作用域种类、文档取值的取舍
> 同样跟着那个 xmake 走。没有官方 API 清单的老版本 xmake（实测了 WSL 里的 2.8.7）也能拿到
> 完整的 API 清单，API 的补全和校验跟着安装的那个版本走；放在 WSL 分发版自己目录里的工程
> 也能用。
>
> 2026-12-05 补记：目录刷新这条链路做过一次设计级审计并修正。xmake 列不出清单时，空答案
> 不再冲掉已有的好目录；读目录只在第一次问一次；目录只对回答它的那个工具包生效；每次运行会
> 翻转的两个 API 类型不再算作变化；SSH 暂存把路径当参数传；旧的回退路线删除。设置页 Refresh now
> 按钮下面会显示上次刷新的结果，失败了会写原因。数据来源与验证级别见 completion-deep-dive.md 第二十四节。
>
> 2026-12-06 补记：从整体概念出发把设计决策重新审了一遍，然后处理了该处理的问题，共 16 个提交。
> 目录刷新这条链路上：没有选出 xmake 与进程起不来分开说；策略并进 dump，一次进程回答两份目录；
> 版本拒绝靠会加载工程脚本的 `xmake show -l toolchains` 来学；没有构建配置选中 xmake 时编辑器里
> 有横幅说明；dump 报告它加载的描述文件，这些文件变化时插件会再问一次 xmake。语言支持这边：
> 大写拼写的根描述文件也得到支持；没闭合的长字符串、长注释有 BAD 着色信号（I-04 关闭）；
> 未闭合的 namespace 不再报错（xmake 不报）；`import` 的路径可以跳转；测试不再依赖机器上的
> xmake。最终全量是插件 226 个测试类 1614 个用例、工具 7 个、零失败。细节、验证级别与没有验证的
> 地方见 completion-deep-dive.md 第二十五节；新记的问题条目是 issues.md 的 I-17 到 I-20。
>
> 2026-12-11 补记：编辑器错误与高亮做了一次设计级修正。语义诊断合并到注解器一个通道，视觉对齐
> Kotlin 与 xmake 自己的词汇：未解析、API 放错域、未知表键是红色文字，语法错误是红色波浪，弃用是
> 删除线。亮色主题补了独立配色（Default 方案的 PREDEFINED_SYMBOL/CLASS_NAME 本来没有颜色），暗色
> 定稿为最初的粉彩配色并修正了继承名。半截输入时未解析名字在含语法错误的语句里沉默，真实作用域错误
> 保留。详见 error-and-highlighting.md。
> 2026-12-12 补记：把语言支持里每一条 Xmake 事实的来路审了一遍，分问运行中的 xmake、文档快照、手写三种。
> 分层原则成立，会报错的部分都以运行时回答为准。薄弱点在参数元数据：描述域 DSL 的参数名只能来自文档，
> 因为 xmake 的 api_define 只登记名字与类型，二进制里没有逐条 API 的参数名，3.1.2 上文档覆盖 440 个里的 322 个。
> 二进制已经导出的 574 条脚本域反射签名则被解码后闲置。另记下 dump 对内部入口的依赖、文档快照缺出处、
> 版本门控不一致三处结构风险，以及七条需要向 xmake 上游提的需求草稿。详见 knowledge-sources.md。
>
> 同日补齐三项此前缺失的视觉引导：面包屑（`xmake.lua › target core › on_load`）、作用域结束标签（`target_end() core`）、
> 以及 `function`、`if`、`do`、`repeat` 与 `end`、`until` 的括号匹配。亮暗两套主题下在沙箱里实测过。
>
> 主题前后试了九轮，现行是三色两字重：作用域粗体亮青，DSL 调用淡黄斜体（`dedc96`，色相 107°，不偏橙），xmake 提供的名字正文色斜体，表键唯一的浊色。原因是主题已经占了六个色相，第四个同明度的颜色放不下。
> 紫色、黄橙、琥珀、饱和黄、玫瑰、大红都被否过，其中大红是因为红字专属错误。每一轮的方案与结论见 error-and-highlighting.md 的“按题目整理：现状与来路”。
> 文档转写的参数名、类型与取值进了实验开关（Settings › XMake › Experimental，默认打开），等上游发布参数元数据后默认并入。
>
> 作用域的开闭两端也互相指认：光标在其中一端时两端高亮。配对来自域模型，词法层保持纯 Lua，Xmake 只做叠加。
>
> 2026-12-12 复审：分层成立，问题在具体位置。清单已与代码对账，L01、L04 勾掉，L03、L05、L07 写明做到哪一步；新增 A01 到 A11，其中两条 P1 是文件末尾按 Enter 的缩进和解析恢复的抑制范围。见 language-release-checklist.md 的“2026-12-12 复审新增”。

>
> 2026-12-12 晚：知识来源落地。运行时反射的 574 条签名接到参数提示、Ctrl+P、补全与快速文档（`cc3ea9a5`）；文档事实按种类过一道门；文档快照每条带出处并有严格生成（`b20d873d`）；dump 互校自己的两张清单（`4f219f95`）。两个不稳定来源各挂一个实验开关，默认都开。顺带修了作用域配对高亮不跟随目录答案（`2cbd37b6`）和四个测试类依赖运行顺序两处。K05 到 K08 与上游需求仍然开着。见 knowledge-sources.md 的 1.2 与发布清单。

## 二、统计

| 项 | 数量 |
|---|---|
| 覆盖矩阵格子（syntax + ide-behavior） | 46 + 31 = **77** |
| 其中 ✅ 通过 | 64 |
| 其中 🛠 修复后通过（先红后绿回归测试） | **5**（I-01、I-02、I-08、I-09 + 词法高亮映射） |
| 其中 ⚠️ 带瑕疵通过（遗留问题） | 8（含沙箱实测回填的 I-10/I-11 表现） |
| 其中 ⬜ 未覆盖 | 0 |
| 已修复缺陷 | **4**（详见 issues.md I-01/02/08/09） |
| 遗留缺陷 | **7**（I-03~I-07 P2/P3 + I-10 P2 + **I-11 P1**） |
| 新增回归测试 | 6 个测试类 / 47 个用例（见下） |
| 全量基线 | `gradlew clean test` **443 个测试类 / 2218 个用例 / 0 失败**（修复前基线 438 类 / 2181 例） |
| 沙箱动态实测 | 7 组用例（电脑控制真实键入，见 ide-behavior-matrix 第八节） |

## 三、已修复缺陷（本分支提交级变更）

1. **I-01 位运算优先级与真实 Lua 相反** — `LuaParser.g4` exp 备选按 Lua 5.4 §3.4.8 重排。
2. **I-02 空白叶子谓词误报**（`:: label ::`、`t . field`）— `LuaIdentifierRoles` 改用可见叶子遍历。
3. **I-08 未终止短字符串吞噬后续全部代码** — 词法行界定 + UNTERMINATED token + BAD 高亮。
4. **I-09 includes 长括号引用 range 越界** — `LuaStaticStringLiterals.exactUnescapedStaticContentRange`。

新增回归测试（全部先红后绿）：

- `LuaBitwisePrecedenceTest`（6）
- `LuaIdentifierRolesWhitespaceLeavesTest`（5）
- `XMakeIncludeReferenceRangeTest`（4）
- `LuaGrammarSurfaceTest`（17，语法面冒烟矩阵）
- `XMakeDomainSurfaceTest`（10，域面冒烟矩阵）
- `XMakeParserBaselineTest` 扩充 5 用例（畸形输入优雅性）
- `XMakeCompletionEditorBehaviorTest` 扩充 6 用例（打字中间态）

同步更新的既有守卫（有意变更登记）：`LuaGrammarContractTest`（词表/ATN 哈希）、
owner 镜像守卫 ×3（新测试文件登记）。

## 四、遗留问题摘要（详见 issues.md）

| 编号 | 摘要 | 严重度 |
|---|---|---|
| I-03 | 补全接收者双管线选择策略分歧（2026-12-13 已消除：类型回答统一走共享推断，行为无变化，见 issues.md） | P3 |
| I-04 | 文件中部未闭合长括号吞噬到 EOF（2026-12-06 已修复：到 EOF 的 token 按 BAD 着色，见 issues.md） | P2 |
| I-05 | synthetic API 声明每次查找新建一份单条目的合成 PSI（契约钉死的设计；全量重建已改为微投影） | P3 |
| I-06 | 域解释器不感知文件角色（角色模型已删除；实际误报面因 fileType 限制而收窄） | P3 |
| I-07 | `includes(...)` 字符串无路径补全（2026-11-21 已修复，2026-12-06 核对时改正本表） | P3 |
| I-10 | 非工程根目录打开时 API catalog 永不加载（沙箱实测） | P2 |
| I-11 | toolkit 检测无自动触发点 → 开箱 API 补全/域校验静默失效（沙箱实测；xmake 在 PATH 也不被发现。已修复，提交 `0f2b63ef`，启动时检测 toolkit） | **P1** |

## 五、验证方法与证据链

- (a) 单元/夹具层：`XMakeTestCase` 系（PSI 树、域区域、补全 lookup、引用解析、
  高亮 token 断言），全量 `gradlew test`。
- (b) 样例工程：`sample-projects/p1~p6`（最小合法/嵌套 includes/全结构域/脚本密集/
  恶意畸形/真实主义），矩阵逐格引用文件:行坐标。
- (c) 沙箱：CLion 2026.2 `runIde`（本工作树独立沙箱
  `.intellijPlatform/sandbox/xmake-idea/CL-2026.2`），打开样例工程复核 + 电脑控制
  键入半截输入观察补全/高亮暂态（结果回填 ide-behavior-matrix 🖥 行）。

## 六、产物索引

- [language-release-checklist.md](language-release-checklist.md) — 当前分支的上线审查、Language 执行顺序与 Luna 验收清单
- [language-design-audit.md](language-design-audit.md) — Language 设计复审，含代码级判断、Xmake 实测和清单裁决
- [error-and-highlighting.md](error-and-highlighting.md) — 错误通道与亮/暗高亮的审计、修复与验证
- [knowledge-sources.md](knowledge-sources.md) — 知识来源审计：每条 Xmake 事实的来路、漂移风险、插件侧能做到的程度与需要上游增强的部分
- [syntax-matrix.md](syntax-matrix.md) — Lua 语法面 × xmake 域面覆盖矩阵；按方言的矩阵在 `LuaDialectGrammarTest`（27 种写法 × 4 个方言）
- [ide-behavior-matrix.md](ide-behavior-matrix.md) — 行为矩阵（补全/诊断/导航/引用/格式化…）
- [issues.md](issues.md) — 问题清单（复现步骤+证据+严重度+处置）
- [first-session-brief.md](first-session-brief.md) — 第一轮验证会话的交接简报（2026-11-21），已归档，其中的风险区与数字以 issues.md 为准
- [sample-projects/](sample-projects/) — P1~P6 样例工程
- `inputs/` — 验证输入（既有审计报告）
