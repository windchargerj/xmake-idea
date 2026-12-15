# 错误与高亮：通道、视觉与修复

> **历史记录。** 这是上一轮审计的记录，含当时的判断。新一轮审计从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。


审查基线：`preview-v3-validation` / `4bf81842` 之后的本分支工作树，对应提交 `feaf2c47`（调用形状规则与实验开关）、`2b30d075`（错误通道）、`e5a51b85`（重解析离开分发线程）、`750baebc`（视觉引导）、`34b20a3b`（两套主题），以及 2026-12-12 复审后的 `c2e5d450`（语法错误只读一次）、`db97942d`（文件末尾按 Enter 的缩进）、`378a5c7d`（作用域两端在输入后重画）。范围只覆盖编辑器里的错误与颜色表现，不改变 Xmake 的语义判定。

只想看结论，翻到下面的“按题目整理：现状与来路”。修订记录按时间留档，每一条写的是当时的结论，被后面的条目更新的，以后面的为准：主题的现行结论在第 13 条，错误样式在第 6 条。


> **2026-12-11 晚间迭代（用户反馈后修订，本文以下描述以本节为准）：**
> 1. 错误样式按用户选择改为 **Kotlin 式二分**：名字/用法层面的语义错误（未解析、API 域错误、未知表键、label 规则）= **红色文字**（`ProblemHighlightType.LIKE_UNKNOWN_SYMBOL` → `WRONG_REFERENCES_ATTRIBUTES`），对应 xmake 自己的 `unknown interface` 家族。结构层面的语法错误（`PsiErrorElement`）= 红色波浪。坏 token（无法识别的字符、未闭合的字符串与长注释）跟随 Kotlin 对未闭合字符串的做法，也是红色文字：键 `XMAKE_LUA_BAD_TOKEN` 的 fallback 从 `ERRORS_ATTRIBUTES` 改为 `WRONG_REFERENCES_ATTRIBUTES`，两套附加方案都不再覆盖它。普通警告 = 黄波浪，弃用 = 删除线（见第 6 条）。
> 2. 暗色调色板经用户在 IDE 里逐版对比后**定稿为最初的主题对齐粉彩方案**：藕紫内建 `c39bb9`、淡黄斜体 DSL `d9c78f`、青色域入口 `84b7c7` 粗斜体、天蓝表键 `8dbfe0`（baseAttributes 名修正为真实的 `DEFAULT_*` 外部名，表键补 `DEFAULT_METADATA` 继承）。迭代中被否决的版本与原因保留：v3 内建青 `56b6c2` 与主题数字青 `2aacb8` 撞色；v4 紫罗兰 `b180d7` + 暖沙金 `dcb67a` 被否；v5 蓝 DSL 与主题声明蓝撞车、陶橙域与关键字同色。候选配色先渲染成对比图自审、再上 IDE 实测的流程保留。
> 3. 参数提示内联标签的双冒号是缺陷：平台 `InlayParameterHintsProvider` 契约是 provider 返回裸参数名、默认 `getInlayPresentation` 自动补冒号；此前标签自带冒号导致 `name::`。已改为返回裸名，回归断言更新为单冒号契约。
> 4. 基础设施备忘：`prepareSandbox_runIde` 的增量检查不感知插件 jar 内容变化，改完资源需 `:jar --rerun` 后手动把 `build/libs/xmake-idea-1.4.25.jar` 拷入沙箱 `plugins/xmake-idea/lib/`。（2026-12-12 更正：进沙箱的最终 jar 是 composed jar，要跑 `:instrumentedJar --rerun :composedJar --rerun`；只跑 `:jar --rerun` 时 `xmake-idea-1.4.25.jar` 还是旧的。）
> 5. 启动时的 EDT 慢操作告警已修：方言重解析的索引查询挪到池化线程 + 读操作，重解析本体留在分发线程（`ProjectLuaDialect.parseXMakeLuaFilesAgain`）。
> 6. **诊断分类学对齐 Kotlin + xmake（2026-12-12）**：Kotlin 的 `KotlinDiagnosticHighlightVisitor.getHighlightInfoType` 按"诊断种类优先、severity 回退"决定视觉（未解析家族 → `WRONG_REF` 红字；`DEPRECATED` → 删除线；其余按 severity 波浪）。xmake 自己的词汇表（`core/base/interpreter.lua`）恰好同构：`unknown interface: x(), please check the api name or its scope` 是对 Lua nil-call 的改写，"名字不存在"与"API 放错 scope"在 xmake 眼里是同一条错误；`add_subdirs`/`add_subfiles` 是弃用别名，xmake 运行它们时发 `... is deprecated, please uses includes(...) instead of it`。据此：a) `XMakeDiagnosticKind.isUnresolvedFamily` 承载 unknown-interface 家族 → 红字；b) 新增 `DEPRECATION` kind（severity WARNING）→ `LIKE_DEPRECATED` 删除线，与 Kotlin 弃用符号的渲染一致；c) 高亮类型改为 kind 优先、severity 回退，未来非名字层错误（如值类型错）不会误涂红字。实测对照：xmake 对 `set_kind("binry")` 连构建都接受（invalid value 不是加载期错误），故不做无效值错误诊断；`add_subdirs` 的弃用已有回归测试钉住（删除线 + 消息 + includes 干净）。xmake 还有 `includes("@builtin/check")` 路径形式的弃用警告与 `invalid value type` 等值错误，前者需要模块路径级数据、后者 xmake 自己不校验，均记为后续增量。
> 7. **视觉引导补齐（2026-12-12）**：面包屑、作用域结束标签、块关键字匹配三样此前缺失。a) 面包屑由 `XMakeBreadcrumbsProvider` 回答，路径是 `xmake.lua › target core › on_load`，依次是文件、作用域（以打开它的调用为代表，写作“关键字 名字”）、回调所在的调用或函数声明。作用域在 PSI 上不是父子（`target("core")` 与其后的 `set_kind` 是兄弟语句），所以上一级取两者里更深的那个：PSI 上最近的函数，与包含当前元素的最内层作用域的打开调用。作用域与函数会固定在编辑器顶部，文件不固定。b) 结束标签由声明式内联提示 `XMakeClosingLabelHintsProvider` 画出，在 `target_end()` 后面用小号灰字写出作用域名。单行作用域、运行时才算出的名字、尚未闭合、解析器恢复出来的作用域都不给。c) `function`、`if`、`do`、`repeat` 与 `end`、`until` 进入括号匹配，光标落在一段的两端之一时另一端高亮。实测在沙箱 CLion 2026.3 的 Islands Dark 与 Light 两套主题下逐项截图核对，三项都按上面的样子出现。
> 8. **主题按 C/C++ 的角色重做（2026-12-12）**：用户觉得原粉彩方案“还算可以但没那么好看”，要求对齐 C 的高亮并从色彩与视觉上研究清楚。做法分三步。a) 取事实：从本机 IDE 读出用户实际在用的主题（IDEA 与 CLion 都是 Islands Dark）的底色与各角色取值，以及 CLion 给 C/C++ 的角色色（结构体 `B5B6E3`、结构体字段 `9373A5`、宏 `908B25`、类型别名 `B9BCD1`、类型引用 `769AA5`）。b) 量旧方案：在 OKLab 里算角色之间的距离（0.02 约为可察觉，0.05 以上才分得开），并做红绿色弱模拟。旧暗色方案里域入口 `84B7C7` 与表键 `8DBFE0` 只差 0.040，与主题的数字青 `2AACB8` 只差 0.085；内建 `C39BB9` 与主题的字段紫 `C77DBB` 同族，色弱模拟下与数字青只差 0.006。四种强调色实际挤成蓝青与紫粉两团，这是它“不够好看”可以量出来的原因。旧亮色方案里 DSL 蓝 `005CC2` 与数字蓝 `1750EB` 只差 0.069。c) 重新分配角色：Xmake 的每一类只借用主题里 C/C++ 已经在用的一个角色，不新增色相。作用域（`target`、`option`…）在 xmake.lua 里的地位相当于 C 里的结构体定义，取结构体色，粗斜体作为声明。xmake 提供的名字（`includes`、`import`、`print`）是同一色系的斜体，即 Language Defaults 里“预定义符号”的含义。表键取结构体字段色。DSL 调用（`set_kind`…）保留用户选定的淡黄斜体，它是脚本自身词汇的唯一专色。字符串、数字、关键字不动。暗色取 `B5B6E3`、`9373A5`、`D9C78F`。亮色取 `008080`、`660E7A`，DSL 改为赭色 `7A5C00`，淡黄在白底上读不出来，蓝色又已经属于关键字与数字。新方案里域入口与数字青相距 0.079、与函数声明蓝相距 0.074、DSL 与关键字相距 0.125（均为色弱模拟下的较小值）。表键与注释在色弱模拟下相距 0.044，这一对沿用的是 CLion 自己的 C 配色。候选先用真实取值渲染成对比图自审（C 参考、旧、新三栏）。被量出来否决的候选：内建取类型引用的青灰 `769AA5`（色弱下与数字青只差 0.028）、内建取无色斜体（`import` 看起来像被禁用）。定稿后在沙箱 CLion 的 Islands Dark 与 Light 下逐项截图核对。
> 9. **文档转写的调用形状进了实验开关（2026-12-12）**：参数名、参数类型、文档列出的取值、尾表选项键都来自文档快照，xmake 自己并不发布参数元数据。按用户的意思把它做成实验特性：Settings › XMake › Experimental 里一个开关，默认打开，说明文字写明数据来源与快照基线。关掉后 `XMakeApiSignatures` 什么参数也不回答，参数名提示、Ctrl+P、补全里的签名后缀与文档取值、尾表选项键一并消失，编辑器只回答 xmake 自己给出的内容（API 名、可用域、检查器接受的取值）。快速文档不受影响，仍然给出文档正文与签名。开关存在 `XMakeExperimentalSettings`（应用级，`xmake.experimental.xml`），改动后把打开的 xmake.lua 重新解析一遍，让已经画出的参数名提示离开编辑器。沙箱里实测关与开两个方向都即时生效。等 xmake 上游发布参数元数据（knowledge-sources.md 的 U2），这一路换成上游数据并默认并入，开关随之删除。本轮全量：237 个测试类、1694 个用例，0 失败。
> 10. **作用域的两端互相指认（2026-12-12）**：用户问要不要把 `target`…`target_end` 也并入块关键字匹配，并明确不放进词法层，以保住“纯 Lua 之上叠加 Xmake”的结构。结论是做，但不走括号匹配。括号匹配只认词法 token 的类型，`target` 与 `target_end` 都是普通标识符，按文本识别会配错：`on_load(function(target) ... end)` 里回调的参数 `target` 会被当成开括号。做法照平台自己的括号高亮器：`XMakeScopePairHighlighter` 跟随编辑器的光标，配对来自域模型（`ScopePairs`），光标落在开或闭调用的名字上时，两端用 `MATCHED_BRACE_ATTRIBUTES` 高亮，样式与括号匹配相同。词法层没有任何改动，`function`、`if`、`do`、`repeat` 的匹配仍只在 `PairedBraceMatcher` 里。只做高亮，不做跳转，Ctrl+] 走括号匹配，对作用域无效。沙箱实测：光标在 `target_end` 上时，第 11 行的 `target` 与第 23 行的 `target_end` 同时高亮。
> 11. **主题重做第二轮：三色两字重（2026-12-12）**：第 8 条的“全部借用 C 的角色”被用户否了，“都做成紫色的，区分度很差”。用户要求先认真调查，不要急着进 IDE 看。这一轮没有打开 IDE，所有判断都来自测量和按主题真实取值的离线渲染。**先量清楚了约束**：用户的主题（Islands Dark）已经把六个色相均匀铺在色环上，关键字橙 48°、字符串绿 148°、数字青 204°、函数声明蓝 249°、字段粉 333°、元数据橄榄 105°。在这六个之外再放四个同明度、同彩度的颜色，无论怎么选，总有一对在 OKLab 里的距离不超过约 0.06（0.02 约为可察觉，0.08 以上才分得开）。所以“四个角色、四个同明度的颜色”在这个主题里放不下，这才是两轮都觉得区分度差的根源。上一轮的淡紫方案里，作用域、内建、表键三个角色同属紫色，作用域色与正文灰的明度又接近。最初那版四个颜色里，域入口青与表键天蓝只差 0.040。**结论是减少颜色、改用字重分工**：作用域是结构，粗体，取一个比主题数字青亮得多的青 `81cfe0`，与数字青相距 0.124、与函数声明蓝相距 0.130，红绿色弱模拟下最低 0.074，而原 `84b7c7` 与数字青只差 0.085，色弱下 0.021。DSL 调用保留用户选定的淡黄斜体 `d9c78f`。xmake 提供的名字（`includes`、`import`、`print`）也是调用，不再占一个色相，改为正文色的斜体，即 Language Defaults 给预定义符号的写法。表键是唯一的浊色 `c39bb9`。亮色同理：结构取主题里没有的绯红 `9b2d44`，与最近的主题色相距 0.153，而原先的青与函数声明只差 0.081；DSL 赭色斜体 `7a5c00`，内建正文色斜体，表键紫 `7c4dab`。这样四个角色各有一种样子：粗体青、斜体黄、斜体灰、常规藕紫。**量出来否决的候选**：内建用薄荷绿 `9ad5b8`（离字符串绿太近，读起来像字符串）、内建用类型引用青灰 `769aa5`（色弱下与数字青差 0.028）、表键用粉 `e6adcf`（比 DSL 更抢眼）、所有角色都斜体（斜体过多）。渲染图见会话附件，左栏是同一主题下的 C/C++ 参考，中栏是上一版，右栏是本版。
> 12. **暗色 DSL 的黄调干净了（2026-12-12）**：用户觉得三色方案里 DSL 调用的黄“不是那么好看”。量了它在屏幕上的位置：`d9c78f` 的 OKLCH 是 L 0.83、C 0.076、H 92°，彩度是全屏最低的，主题自己的六种颜色彩度在 0.08 到 0.14 之间，所以它读起来发灰发土，像卡其。沿同一个色相扫了明度与彩度，并渲染对比了偏暖的金（75° 到 85°）、桃色（50°）和 Darcula 自己的函数黄 `ffc66d`。偏暖的金与桃色离关键字橙太近（0.13 与 0.14），放在 `if is_plat(...) then` 这种相邻的位置上会和关键字混成一片，否决。明度 0.84、彩度 0.14 的 `ebc751` 更艳，留作用户觉得还不够时的备选。定稿保持用户原先选的 92° 色相，把明度提到 0.86、彩度提到 0.121，即 `edcf6f`：与关键字橙的距离从 0.143 升到 0.160，与作用域青从 0.137 升到 0.178，与表键从 0.152 升到 0.189，色弱模拟下最低 0.112（原 0.092）。亮色的赭色不动。
> 13. **暗色 DSL 换成净黄（2026-12-12）**：用户否了第 12 条的 `edcf6f`，“看着很累，太偏橙”，随后说明亮黄、淡黄都可以，只是不要偏橙。先量后选。在 OKLCH 里，`edcf6f` 与最初的 `d9c78f` 色相同为 92°，落在琥珀与黄之间，离主题的关键字橙（48°）近，读起来就是橙的浅一层；要到 105° 以上才是黄。沿色相往黄走，明度必须跟着高：L 0.83、C 0.11 的 `d3cb74` 渲染出来发橄榄，L 0.86 以下都不新鲜，所以黄只能亮，比被否的那版更暗的黄不存在。能降的只有彩度。被否的那版 C 0.121，本版取 C 0.090，与主题关键字的 0.092 相齐；彩度再低的 `dcdcaa`（C 0.066，VS Code Dark+ 的函数色）和最初的卡其（C 0.076）一样会发灰。定稿 `dedc96`，L 0.88、C 0.090、H 107°：与关键字橙相距 0.197，与字符串绿 0.209，与作用域青 0.153，与表键 0.201，色弱模拟下最低 0.129。同批渲染过更亮的 `e3dd71`（C 0.131，与关键字 0.210）和更淡的 `dcdcaa`，换色只需改一个十六进制值。非黄的备选也量过并否决：薄荷 `9fe4b1` 与字符串绿同色相，调用和它自己的字符串参数分不开；青 `74d3b6` 与作用域青只差 0.067，除非把作用域挪成浅蓝；玫粉 `ecb0c6` 与表键藕紫只差 0.087。`XMakeColorSchemeTest` 现在断言 DSL 的色相在 100° 到 115° 之间，并断言它与关键字、字符串、作用域、表键的距离下界。亮色的赭色不动。
> 14. **暗色 DSL 提饱和（2026-12-12）**：用户对第 13 条的 `dedc96` 的评价是“还行，能接受，但没有那么好”，问有没有更好的。先把非黄的方向重新量了一遍，结论是不换色相：玫瑰粉 `ecb0c6` 在红绿色弱模拟下与正文灰只差 0.016，等于没有高亮；薄荷 `9ad5a5` 与字符串绿同色相；青绿 `74d3b6` 与作用域青只差 0.067。黄站得住，是因为它同时靠明度（比正文亮 0.07）和蓝黄轴与正文分开，色弱模拟下仍有 0.071。淡的原因在第 13 条为了压低刺眼把彩度降到了 0.090，在 IDE 的细笔画斜体里撑不住。这一轮明度降一档、彩度提上来：`dad35d`，L 0.85、C 0.139、H 106°。它比被否的琥珀 `edcf6f` 略暗（与底色的对比度 11.2 对 11.4），彩度比 `dedc96` 高一半，与关键字橙相距 0.189、与字符串绿 0.191、与作用域青 0.185、与表键 0.218。三档都在沙箱 IDE 的 Islands Dark 里看过实际渲染：更饱和的 `d8cb46`（L 0.83、C 0.150，与关键字 0.177）开始发冲；把斜体改成正体的 `dad35d` 更硬朗，但会丢掉“斜体 = xmake 提供的名字”这一层与 `import`、`print` 的分组，没有采用。定稿 `dad35d` 斜体，测试里的色相范围与距离下界沿用。
> 15. **暗色 DSL 换成玫瑰色（2026-12-12）**：第 14 条的 `dad35d` 被用户否了，“太艳了，我还是不喜欢”。到这里黄的两头都试过了：淡的发虚（第 13 条），浓的发艳（第 14 条），中间没有用户喜欢的点，所以不再围着黄调。这一轮按“柔而不淡”重扫色相，先把约束摆清楚：主题已经占了橙、绿、青、蓝、粉、橄榄六个色相，青和蓝离作用域与函数声明太近（0.053 到 0.074），绿和字符串同族，紫被用户否过，黄两轮都不过，剩下能用的只有玫瑰。玫瑰取低饱和的一档：`efbcb5`，L 0.84、C 0.060、H 27°，彩度只有被否的 `dad35d` 的四成。它靠明度与色相和其它角色分开：与正文灰 0.074、与关键字橙 0.141、与字符串绿 0.214、与作用域青 0.143、与表键 0.117。代价是色弱：红绿色弱模拟下它与正文灰只差 0.030，调用会读成偏亮的正文。这一点比黄弱，黄靠明度差，色弱下仍有 0.07 以上，是这一版明确的取舍。同批量过更粉的 `e6aac0`（H 355，与表键只差 0.070）、鲑色 `f6c2bf`（更淡）、与作用域同族的淡青 `a9e4ea`（与作用域 0.074，整个 Xmake 层会变成一个色相）、天蓝 `abcff0`（与作用域 0.053）。玫瑰、淡青、淡黄三档都能在 Settings › Editor › Color Scheme › XMake 里即时切换。斜体保留，理由同第 14 条。
> 16. **红字专属错误，回到淡黄（2026-12-12）**：第 15 条的玫瑰之后，用户提出 DSL 用大红更好看，并同意把域关键字和 DSL 当一组整体调整。大红上屏后才看清它直接撞上错误的语义：红字一直是“这个名字有问题”的标记，用户随即否掉，“绝对不能用红色的”。这一条没有留下代码改动，暗色 DSL 回到第 13 条的 `dedc96`，作用域回到亮青 `81cfe0`，错误样式保持第 6 条的 Kotlin 式二分。约束记在这里：**红字专属错误，DSL 调用不取红色系**，大红、玫红、珊瑚红都算。到此被否过的色相是紫、黄橙、玫瑰粉、大红；用户没有否过而仍然可用的只有淡黄 `dedc96`（“还行，能接受”）和与作用域同族的淡青 `a9e4ea`（没有在 IDE 里单独试过）。

## 按题目整理：现状与来路

| 题目 | 现状 | 记录 | 提交 |
| --- | --- | --- | --- |
| 错误怎么标红 | 名字类错误红字，语法错误红波浪，坏 token 红字，弃用删除线，警告黄波浪。编辑器里只有注解器一条通道。 | 第 1、6 条 | `2b30d075` |
| 参数提示的双冒号 | 已修，provider 返回裸参数名。 | 第 3 条 | `feaf2c47` |
| 亮色主题没有高亮 | 已有独立的亮色方案。 | 第 3 条 | `34b20a3b` |
| 暗色主题的配色 | 三色两字重：作用域粗体亮青 `81cfe0`，DSL 斜体淡黄 `dedc96`，xmake 提供的名字正文色斜体，表键藕紫 `c39bb9`。 | 第 2、8、11 到 16 条，见下表 | `34b20a3b` |
| 视觉引导 | 面包屑、作用域结束标签、块关键字匹配。 | 第 7 条 | `750baebc` |
| 作用域两端互相指认 | 光标在其中一端时两端高亮，配对来自域模型，词法层保持纯 Lua。 | 第 10 条 | `750baebc` |
| 文档转写的调用形状 | 实验开关，默认打开，等上游发布参数元数据后并入。 | 第 9 条 | `feaf2c47` |
| 启动时的慢操作告警 | 已修，索引查询离开分发线程。 | 第 5 条 | `e5a51b85` |
| 沙箱备忘 | 改完资源要重打 composed jar，再拷进沙箱。 | 第 4 条 | 无 |

### 暗色配色走到现在的路

主题是 Islands Dark，关键字橙、字符串绿、数字青、函数声明蓝、字段粉、元数据橄榄，六个色相已经占满。下表一行是一轮，结论一栏是用户的原话或当时的判断。

| 轮次 | 方案 | 结论 |
| --- | --- | --- |
| 最初 | 域 `84b7c7` 粗斜体、DSL `d9c78f`、内建 `c39bb9`、表键 `8dbfe0` | 还算可以，但没那么好看 |
| 第 2 条 | 内建青 `56b6c2`；紫罗兰 `b180d7` 加暖沙金 `dcb67a`；蓝 DSL 加陶橙域 | 都否：分别与数字青撞色、不好看、与声明蓝和关键字撞 |
| 第 8 条 | 全部借用 C 的角色 | 否：都做成紫色，区分度差 |
| 第 11 条 | 三色两字重，DSL 沿用 `d9c78f` | 淡黄不是那么好看 |
| 第 12 条 | DSL `edcf6f`，琥珀 | 否：看着累，偏橙 |
| **第 13 条** | **DSL `dedc96`，净黄** | **还行，能接受，现行** |
| 第 14 条 | DSL `dad35d`，饱和黄 | 否：太艳 |
| 第 15 条 | DSL `efbcb5`，玫瑰 | 否：不好看 |
| 第 16 条 | DSL `ff6453` 大红，作用域改青绿，名字类错误补波浪 | 否：绝对不能用红色，全部撤回 |
| 未采用 | DSL 同色改成正体 | 丢掉“斜体 = xmake 提供的名字”这层与 `import`、`print` 的分组 |

作用域的色只换过一次，从 `84b7c7` 到 `81cfe0`。青绿 `94d7c9` 和天蓝是随大红方案一起试的，一并撤回。

### 配色的约束，照此执行

- 字符串、数字、关键字继承主题，不动。
- 红字专属错误，DSL 调用不取红色系，大红、玫红、珊瑚红都算。
- 紫、黄橙、玫瑰粉已否；饱和黄太艳；琥珀偏橙。
- 作用域的青可以换。换之前先量它和数字青、字符串绿、函数声明蓝的距离，下界是 0.12。
- 没试过、也不踩已否色相的方向只剩一个：Xmake 层整体走青系，作用域粗体青，DSL 淡青 `a9e4ea` 斜体。它和作用域只差 0.074，动之前要先定“同一色相靠字重区分”是否接受。

## 一、结论

1. **语义错误只剩一条编辑器通道，视觉按诊断种类决定。** 校验错误和未解析名字都由 `XMakeAnnotator` 产生。名字层面的错误属于 Xmake 自己的 `unknown interface` 家族，画成红色文字（`LIKE_UNKNOWN_SYMBOL` → `WRONG_REFERENCES_ATTRIBUTES`），悬停有消息。弃用画删除线。今后的其它错误种类保留平台的标准错误波浪。原先“校验错误走注解器、未解析名字走本地检查”的两条通道已删除。
2. **词法坏 token 画成红色文字。** 无法识别的字符、未闭合的字符串、未闭合的长注释统一使用 `XMAKE_LUA_BAD_TOKEN`，它以 `WRONG_REFERENCES_ATTRIBUTES` 为 fallback，与未解析名字是同一种表现。语法解析错误（`PsiErrorElement`）仍然走平台的标准错误波浪。
3. **亮色主题有了自己的配色。** 平台 Default 方案的 `PREDEFINED_SYMBOL` 只有斜体、没有前景色，`CLASS_NAME` 回退到标识符黑色，`FUNCTION_CALL` 为空，`FUNCTION_DECLARATION` 缺省；这四个正是 xmake.lua 最主要的类别。新增 `colorSchemes/xmake-lua-light.xml` 后，描述域 API、配置域入口、内建函数、脚本 API、函数声明、表键都有明确前景色。
4. **两套主题都是三色两字重。** 作用域是结构，粗体，颜色比主题的数字亮一档。DSL 调用是斜体的暖色。xmake 提供的名字是正文色的斜体。表键是唯一的浊色。字符串、数字、关键字继承主题。

## 二、原来到底有几条标红路径

编辑器里的红色不是一条链路画出来的，而是四个独立通道叠加的结果。平台的默认方案本身在亮色和暗色下也不一致。

| 通道 | 触发条件 | 原视觉（Default / Darcula） | 产生点 |
| --- | --- | --- | --- |
| 词法坏 token | 无法识别的字符；未闭合的字符串、长字符串、长注释 | 粉底 `ffcccc` / 红波浪 `ff0000` | `LuaSyntaxHighlighter` → `HighlighterColors.BAD_CHARACTER` |
| 语法解析错误 | ANTLR 报错、`PsiBuilder.error`、`PsiErrorElement` | 无前景色，红波浪 `ff0000` + 条纹 `cf5b56` / 红波浪 `bc3f3c` + 条纹 `9e2927` | 平台解析器 |
| 语义校验错误 | API 不在当前域、作用域表键不存在、goto/label 规则 | 同上，标准错误波浪 | 注解器 `DiagnosticAnnotationStage` → `newAnnotation(ERROR)`，默认 `GENERIC_ERROR_OR_WARNING` |
| 未解析名字 | 未解析变量/函数 | 红字 `ff0000` + 红波浪 / **纯红字 `bc3f3c`，无波浪** | 本地检查 `XMakeUnresolvedSymbolInspection` → `LIKE_UNKNOWN_SYMBOL` → `WRONG_REFERENCES_ATTRIBUTES` |
| 策略警告 | `set_policy` 的名字不在目录里 | 黄色警告波浪 | 注解器 `XMakePolicyAnnotationStage` → `newAnnotation(WARNING)` |

这张表解释了实际看到的全部组合：

- **Darcula 下“纯粹变红”**：未解析名字走 `WRONG_REFERENCES_ATTRIBUTES`，该方案只给前景色 `bc3f3c`，没有波浪。
- **“只有波浪线”**：校验错误和语法错误走 `ERRORS_ATTRIBUTES`，没有前景色。
- **“红字且带波浪线”**：亮色方案的 `WRONG_REFERENCES_ATTRIBUTES` 同时有前景色和波浪；或者一个元素同时被两个通道命中（策略分割失效时会出现）。
- **“粉底/红波浪的坏 token”**：未闭合字符串被映射到 `BAD_CHARACTER`，亮色是粉底，暗色是红波浪。

## 三、修复后的模型

### 3.1 一个语义分析，两个投影

```text
XMakeAnnotator
├── LuaString  → XMakePolicyAnnotationStage          （策略警告，标准 WARNING）
└── LuaIdentifier
    └── IdentifierSemanticQuery.view(element)        （只算一次）
        ├── diagnostics  → DiagnosticAnnotationStage （按诊断种类选视觉，见 3.5）
        └── classification → XMakeSemanticHighlightAnnotationStage
```

- `IdentifierSemanticQuery` 先取 `IdentifierAnalysisEntry` 的共享事实，再跑一次 `IdentifierValidationAnalyzer`，同时产出诊断和着色分类。此前诊断查询和着色查询各跑一次校验，现在只跑一次。
- `IdentifierDiagnosticProjection` 规定**一个标识符最多报一条语义错误**：有校验问题就报校验问题，没有才回退到未解析。原先两者可以同时返回，靠 `DiagnosticPresentationPolicy` 在两个展示器之间分流；现在规则落在诊断模型里，展示器不需要知道“该让给谁”。
- `DiagnosticPresentationPolicy` 与 `XMakeUnresolvedSymbolInspection` 删除。编辑器不再有第二个语义标红入口；`plugin.xml` 的 `localInspection` 注册与描述文件一并删除。
- 所有语义错误带同一个 `ProblemGroup`（`XMake semantic error`），Problems 视图里归为一组，测试也能把语义错误和语法错误区分开。

### 3.2 半截输入

- **未解析名字在“最外层语句含语法错误”时沉默。** 典型场景是 `on_load(function(target)` 还没写 `end)` 时继续输入 `target:name`；解析器会把 `name` 挂到恢复树上，报 `Unresolved function 'name'` 是噪声。现在这个判断按语句局部化，文件里其它合法语句不受影响。
- **校验错误保留。** 同一个未闭合的 `on_load` 里写 `add_files("src/*.c")`，报“not available in script domain”是对的：`on_load` 是脚本域，和回调有没有闭合无关。测试分别钉住这两种形状。
- 文件级“是否有语法错误”用 `CachedValuesManager` 缓存，正常无语法错误的文件每个标识符只多一次缓存读取，不会每个标识符都扫整棵树。

### 3.3 本地遮蔽

`local set_policy = function(...) end; set_policy(...)` 此前被报 `Unresolved function 'set_policy'`：`isUnresolvedApiCall` 把“本地声明遮住了 API”和“没有任何声明”都当成 `NotFound`。现在函数调用在判定未解析前先看 `LuaNameVisibilityResolver.resolveLocal`，可见的本地声明直接算已解析。这个缺陷之前被“未解析检查默认关闭”的测试基线掩盖，合并通道后暴露出来并已修复。

### 3.4 词法坏 token

- `LuaTextAttributes.BAD_TOKEN`（`XMAKE_LUA_BAD_TOKEN`）替代了 `BAD_CHARACTER` 的映射。
- `TokenType.BAD_CHARACTER`、`UNEXPECTED_CHAR` 和四个 `UNTERMINATED_*` 都映射到它。
- fallback 是 `CodeInsightColors.WRONG_REFERENCES_ATTRIBUTES`。亮/暗两套附加方案都没有单独覆盖它，颜色跟随主题的未解析引用样式：亮色是红字加波浪，Darcula 是红字。
- 颜色设置页的条目从“Bad character”改为“Bad token”，演示文本末尾放了一条未闭合字符串，用户可以直接看到并调整这个样式。

### 3.5 诊断种类与视觉

`DiagnosticAnnotationPresentation.highlightType` 先看诊断种类，再按严重度回退。形状取自 Kotlin 的 `KotlinDiagnosticHighlightVisitor.getHighlightInfoType`，对照的是本机 IDEA 2026.3 自带的 Kotlin 插件。

| 诊断种类 | Xmake 自己的说法 | 视觉 |
| --- | --- | --- |
| `VALIDATION_ERROR`、`UNRESOLVED_VARIABLE`、`UNRESOLVED_FUNCTION` | `unknown interface: x(), please check the api name or its scope`，未知的作用域表键 | 红色文字 |
| `DEPRECATION`，警告级 | `... is deprecated, please uses ... instead of it` | 删除线 |
| 今后的其它错误种类 | 结构或取值层面的错误 | 红色波浪 |
| 其它警告 | 未知策略名 | 黄色波浪 |

## 四、主题

### 4.1 亮色为什么像没高亮

从本机 CLion 2026.3 的 `DefaultColorSchemesManager.xml` 读取的 Default 方案：

| 键 | 值 |
| --- | --- |
| `DEFAULT_PREDEFINED_SYMBOL` | 只有 `FONT_TYPE=2`（斜体），没有前景色 |
| `DEFAULT_CLASS_NAME` | 未定义，回退到 `DEFAULT_IDENTIFIER`（黑） |
| `DEFAULT_FUNCTION_CALL` | `<value/>`，回退到标识符黑 |
| `DEFAULT_FUNCTION_DECLARATION` | 未定义，回退到标识符黑 |
| `DEFAULT_METADATA` | 橄榄 `808000` |
| `DEFAULT_INSTANCE_FIELD` | 紫 `660e7a` 粗体 |

因此亮色下描述域 API（`set_kind`、`add_files`）只有斜体，配置域入口（`target`、`option`）和普通函数调用是黑字。暗色方案之所以“有颜色”，是因为 Darcula 方案显式覆盖了这些键。

### 4.2 两套方案的最终配色

| 语义 | 键 | 亮色 | 暗色 |
| --- | --- | --- | --- |
| 配置域入口 | `XMAKE_LUA_CONFIGURATION_DOMAIN_API` | `9b2d44` 粗体（绯红） | `81cfe0` 粗体（亮青） |
| 描述域 API | `XMAKE_LUA_DESCRIPTION_API_CALL` | `7a5c00` 斜体（赭） | `dedc96` 斜体（净黄） |
| 描述域内建函数 | `XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL` | 继承 `DEFAULT_PREDEFINED_SYMBOL`，斜体 | 同左 |
| 脚本域内建函数 | `XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL` | 继承 `DEFAULT_PREDEFINED_SYMBOL`，斜体 | 同左 |
| 脚本域 API | `XMAKE_LUA_SCRIPT_API_CALL` | 继承 `DEFAULT_PREDEFINED_SYMBOL`，斜体 | 同左 |
| 函数声明 | `XMAKE_LUA_FUNCTION_DECLARATION` | `005cc2` 粗体 | 继承 `DEFAULT_FUNCTION_DECLARATION` |
| 表键 | `XMAKE_LUA_TABLE_KEY` | `7c4dab` | `c39bb9` |
| 表字段 | `XMAKE_LUA_TABLE_FIELD` | 继承 `DEFAULT_INSTANCE_FIELD` | 继承 `DEFAULT_INSTANCE_FIELD` |
| 局部变量 / 参数 / 标签 | 对应键 | 继承主题 | 继承主题 |
| 普通 Lua 函数调用 / 实例方法 | 对应键 | 继承主题 | 继承主题 |
| 字符串 / 数字 / 关键字 | 平台的 `DEFAULT_STRING`、`DEFAULT_NUMBER`、`DEFAULT_KEYWORD` | 继承主题 | 继承主题 |
| 坏 token | `XMAKE_LUA_BAD_TOKEN` | 继承主题的未解析引用样式 | 继承主题的未解析引用样式 |

四个角色各有一种样子。作用域是结构，粗体，取一个与主题所有颜色都隔开的色。DSL 调用是脚本自己写的东西，暖色斜体。xmake 提供的名字也是调用，不再占一个色相，正文色斜体，与普通标识符只差一个斜体。表键是唯一的浊色。这样只有三个 Xmake 颜色，因为主题已经用了六个色相，第四个同明度的颜色放不下，详见文首修订记录第 11 条。字符串、数字、关键字在两套方案里都继承主题，这是用户定下的约束。

### 4.3 继承名修正

原 Darcula 方案写的是 `baseAttributes="FUNCTION_CALL"`、`"PREDEFINED_SYMBOL"` 等，但 `TextAttributesKey` 的真实外部名是 `DEFAULT_FUNCTION_CALL`、`DEFAULT_PREDEFINED_SYMBOL`。读取时平台只用 `baseAttributes` 是否存在来决定“继承”，所以颜色碰巧能工作；但序列化和设置页的“Inherit values from”会用错名字。现在全部改为真实外部名，表键补 `DEFAULT_METADATA`。

### 4.4 演示文本

`XMakeColorSettingsPage` 的演示文本现在覆盖全部 13 个语义标签（之前 `scriptApi` 只在映射里、不在演示里），并新增一条未闭合字符串展示坏 token 样式。测试断言“映射里的每个标签都必须在演示里出现”。

## 五、验证

新增/更新的回归测试：

| 测试 | 保护什么 |
| --- | --- |
| `XMakeColorSchemeTest` | 两套方案覆盖全部 `XMAKE_LUA_*` 键。每个语义键有前景色或继承。继承名是真实的平台键。亮色给平台留空的类别上了色，暗色保持定稿的调色板 |
| `XMakeColorSchemeAttributesTest` | 经 `EditorColorsManager` 解析后的属性。亮色的关键类别有前景色。两套方案的坏 token 都是红色文字，没有波浪 |
| `XMakeColorSettingsPageTest` | 描述符与演示标签一一对应 |
| `LuaSyntaxHighlighterTest` | 坏字符、未闭合字符串与长注释映射到 `XMAKE_LUA_BAD_TOKEN => WRONG_REFERENCES_ATTRIBUTES` |
| `XMakeDiagnosticAnnotatorTest` | 校验错误与未解析错误都是 `HighlightInfoType.WRONG_REF`。弃用根别名是 `DEPRECATED`。本地声明遮蔽 API 时不报未解析 |
| `XMakeIncompleteInputTest` | 未闭合调用/赋值/表/嵌套调用/策略调用不产生语义错误；未闭合 hook 保留真实作用域错误；半截成员访问不报未解析 |
| `IdentifierSemanticQueryTest` | 一次分析同时给出诊断与分类 |
| `IdentifierDiagnosticProjectionTest` | 校验问题取代未解析，一个标识符最多一条语义错误 |
| `PolicyDiagnosticContractTest` | 本地 `set_policy` 不触发策略警告，也不被误报未解析 |
| `XMakeBreadcrumbsProviderTest` | 面包屑路径：根层、作用域内、命名空间嵌套、回调、函数声明、无名作用域、动态名字、同级作用域、固定行规则、注册 |
| `XMakeClosingLabelHintsProviderTest`、`ScopeClosingLabelsTest` | 结束标签的位置与取舍：嵌套、单行、动态名字、未闭合、恢复、分号 |
| `LuaBlockKeywordBraceMatchingTest`、`LuaBraceMatcherTest` | `function`、`if`、`do`、`repeat` 与 `end`、`until` 的匹配，用平台自己的匹配 |
| `ScopePairsTest`、`XMakeScopePairHighlighterTest` | 作用域开闭两端的配对来自域模型：光标在任一端时两端高亮，在回调参数 `target` 上与在作用域体内不高亮，未闭合与错配的 `_end` 不配对，释放后不再跟随光标 |

全量结果见 `language-release-checklist.md` 的本轮记录。

## 六、来源稳定性：诊断知识从哪里来，会不会漂移

API、参数、取值、作用域、策略这些知识的完整审计见 [knowledge-sources.md](knowledge-sources.md)。本节保留诊断这条线上的硬编码事实。

用户要求：诊断的来源不能因为 xmake 版本漂移、安装位置（portable / 整目录）或安装形态而漂移。审计了诊断与目录路径上全部**硬编码的 xmake 事实**，逐个裁决：

| 硬编码事实 | 位置 | 漂移风险 | 处置 |
| --- | --- | --- | --- |
| 弃用根别名 `add_subdirs`/`add_subfiles` | `ProjectApiModelComposition.SOURCE_VERIFIED_DEPRECATED_ROOT_APIS` | 未来 xmake 删除别名后，插件仍合成"可调用"模型 → 编辑器说"弃用但可用"，真实 xmake 报 unknown interface（**错误诊断**） | **已二进制化**：dump 新增 `root_api_registrations` 源（读 `interpreter._PRIVATE._ROOTAPIS` 键，真实 3.1.2 实测 52 项含两个别名）；组合层按"根注册表非空则以注册表为准"过滤——别名被删即不再合成，调用回到未解析（与 xmake 一致）。旧 dump（无注册表）保持原兜底，不丢能力 |
| task 三件套 `set_category`/`set_menu`/`on_run` | `SOURCE_VERIFIED_TASK_ITEMS` | 同上：未来 xmake 删除后仍被硬造 | **已门控**：dump 的 `sources.runtime_api_registrations.ok == true` 时以运行时源为准（真实 3.1.2 dump 里三者都在，兜底本就是 no-op）；来源状态缺失（旧 dump）才兜底。**原则：源码验证的兜底只能在来源失败时填空，不能在来源成功但未列出时也硬造** |
| 整文件 scope 种类 `platform`/`language`/`theme` | `ConfigurationDomainType.unmodelledScopeKinds` | 未来 xmake 新增整文件 scope 种类 → 这些文件被误判 | **无法二进制化**（实测：主 dump 的 `api_definitions` 只有 option/package/rule/target/task/toolchain 前缀，platform/language/theme 由独立解释器加载，0 条）。漂移不对称：删种类只是沉默（安全）；加种类会误判。保持源码验证 + 注释记录证据，列为发布审查项 |
| 文档快照（docs-signatures） | 资源 JSON | xmake-docs 原站变动，或上游改了参数表 | 快照随插件发布，不联网。生成器对未知原型失败。取值与选项键有基线版本门控，参数名与说明没有。文件没有出处，生成器合并时会保留过期条目，见 knowledge-sources.md 的 R01 到 R03 |

**安装位置/形态为什么不影响**：所有运行时知识都来自 `xmake-api-dump-v2.lua` 在**工程配置的那个 xmake 二进制**里执行的回答（`os.programdir()`、`debug.require`、`interpreter()`），portable 与整目录安装回答相同的名字；新增的 `_ROOTAPIS` 源同理——它问的是解释器实例，不是磁盘布局。唯一与布局相关的是安装路径解码（`install_layout`），已有独立映射与测试。

**验证**：

- 真实 xmake 3.1.2 运行改后的 dump：`root_api_registrations` 52 项、含 `add_subdirs`/`add_subfiles`，`sources.root_api_registrations.ok = true`。
- 回归测试：根注册表决定别名（存在→保留 / 消失→不造 / 空→兜底）、运行时源成功时停止合成缺失 task 项、解码器读取注册表与来源状态、旧 dump 无来源状态时保持兜底。
- 全量：**229 个测试类、1640 个用例、0 失败**（含本轮之前的全部修复）。

## 七、仍然存在的边界

- 只显式适配了平台自带的 Default（Light）和 Darcula 两套方案。第三方主题按 `baseAttributes` 继承平台语义色；如果某第三方主题本身把 `PREDEFINED_SYMBOL`/`CLASS_NAME` 留空，描述域 API 和配置域入口仍可能偏淡。这是主题作者的选择，插件不覆盖第三方主题。
- 坏 token 的红字没有悬停消息。它来自语法高亮 token，不是 annotation。解析器对未闭合字符串与长注释是故意接受 token 以保持后半文件可编辑的，所以没有额外的 `PsiErrorElement` 消息。坏 token 的颜色设置页条目可以调整。
- 面包屑里的函数只认两种写法：函数声明（`local function helper()`、`function mod.tool()`），以及带回调实参的普通调用（`on_load(function(target) ... end)`）。`foo = function() ... end` 这种赋值出来的匿名函数没有自己的层级，显示它所在的作用域。
- 删除本地检查后，“Inspect Code”批处理不再单独列出未解析名字；编辑器和 Problems 视图仍然显示它们。若将来需要批处理，应作为独立的批量入口实现，不要再建第二个编辑器标红通道。





