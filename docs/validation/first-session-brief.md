# Preview V3 语言支持验证任务简报

> **历史记录（2026-11-21）。** 这是第一轮验证会话开工时写在仓库根目录的交接简报，现已归档。
> 下面的“已知风险区”多数已修（逐条状态见 [issues.md](issues.md)），测试基线的数字早已过时，沙箱路径也未必还在。
> 新的工作从 [audit-brief.md](audit-brief.md) 进入，那里只有现状、规则和证据等级。
> 本文件是给新会话的交接简报。你在 `E:/Projects/IdeaProjects/xmake-idea-preview-v3`
> 工作树（分支 `preview-v3-validation`，= `preview-v3` 的语言支持 preview）里，
> 专职验证 XMake Lua 语言支持的正确性并尽力找出漏洞。

## 任务目标

1. 在**终端用户层面**验证语法支持的正确性：模拟各种输入——包括各种**半截的、处于
   中间状态的输入**（打字打到一半时的补全/高亮/解析暂态），以及各种 API 用法。
2. 对 XMake Lua 的使用做**尽可能完整的覆盖**，并产出**清单**证明语法支持是正确的
   （覆盖矩阵 + 问题清单）。
3. 配套创建**尽可能丰富的样例工程**，用它们测出所有问题。
4. 发现的问题：能修的修在本分支（`preview-v3-validation`）并补回归测试；
   不能立即修的记入问题清单（带复现步骤/证据/严重度）。

## 方法要求（业主指定）

- (a) **电脑控制**（computer-use skill）：驱动沙箱 CLion，真实键入半截输入，
  观察补全弹窗、高亮、错误的暂态表现。
- (b) **idea MCP**：处理代码方面的问题（`get_file_problems`、PSI 树、build、
  `search_text` 等），用于定位与复核。
- (c) **clion MCP**：控制沙箱内状态（打开文件、切换工具窗口、读 `idea.log`），
  以达到更完整的测试目的。

## 环境事实

- 本工作树 = `E:/Projects/IdeaProjects/xmake-idea-preview-v3`，分支
  `preview-v3-validation`（基于 `preview-v3` = `feat/native-workspace` 的
  CLion 原生 workspace 特性 + 完整语言支持）。
- 语言支持构成：ANTLR 语法栈（`src/main/kotlin/io/xmake/lang/`，grammar 在
  `src/main/antlr/`）；runtime catalog 由 `XMakeRuntimeCatalogService`（lang 侧）
  自持刷新；旧词法栈（`io/xmake/file/`）已删除。
- 语言注册在主 `plugin.xml` **无条件启用**：fileType `xmake.lua`（大小写不敏感）；
  CLion 专属能力在可选模块 `clion/`（`xmake-idea.clion.xml`）。
- **运行沙箱**：`gradlew.bat runIde` → 共享沙箱
  `D:/caches/intellijPlatform/sandbox/xmake-idea/CL-2026.2`。
  注意：该沙箱与主克隆（`E:/Projects/IdeaProjects/xmake-idea`）**共享**——
  如需隔离，可在本工作树 gradle.properties 覆盖沙箱目录后再 runIde。
- 测试基线：`gradlew.bat test` 当前 **438 个测试类全绿**；你发现的每个 bug
  都应尽量补一个先红后绿的测试。
- 参考审计材料：`docs/validation/inputs/xmake-line-audit-report.md`
  （403 条发现的全量报告；`已知风险区` 大多出自它）。

## 已知风险区（优先验证，均为此前审计确认、当前分支未修的问题）

1. **位运算优先级与真实 Lua 相反**：`1 | 2 == 2` 解析为 `1|(2==2)`（正确为
   `(1|2)==2`）；`LuaParser.g4:96-105` 的 bitwise 候选排最后（最低优先级）。
   用户可感知面：涉及位运算表达式的解析树/依赖它的分析。
2. **空白叶子谓词假 ERROR**：`:: label ::`（label 带空格）与 `t . field`
   （点号后空白/换行）会误报 "Label not visible" / "Unresolved variable"
   （`PsiPredicates.kt:142-146,162-163` 用了裸 prevLeaf+trim）。
3. **includes 长括号字符串引用 range 越界**：`includes([[first.lua]])` 的
   引用范围是 `[first.lua]` 而非 `first.lua`（`XMakeIncludePsiReference.kt:18-19`
   硬编码 1 字符边界）——悬停/重命名体验错位。
4. **半截输入的补全**：`CompletionReceiverResolver` 两条推断管线对标识符的
   选择策略不同（firstOrNull vs firstNotNullOfOrNull），且 expression 版有
   SIMPLE_IDENTIFIER 全文门槛——中间态输入下补全可能早退或不弹。
5. **synthetic API 声明每次引用解析全量重建**（`SyntheticApiDeclarationIndex`
   无按代缓存）——连续触发引用解析时的卡顿暂态。
6. **域解释器不感知文件角色**：任何 xmake.lua 一律按 DESCRIPTION 全局域起步，
   被 import 的模块文件顶层会被按描述域 API 可用性评估——模块文件里的
   误报/误提示预期会出现。
7. 大盘参考：审计报告第 2/3 节（认知模型符合度、功能完善度）标 medium/high
   的 IDE 交互类问题。

## 覆盖清单要求（产出物骨架，建成 `docs/validation/`）

1. **语法覆盖矩阵**（`syntax-matrix.md`）：Lua 5.4 全语法面 × xmake 域语法面，
   每格：样例（样例工程内文件:行）× 期望行为 × 实际行为 × 判定。
   - Lua 面：chunk/local/赋值/控制流/函数(参数默认?)/闭包/vararg/长括号字符串
     （含 level `[[` `[=[`）/转义（\ddd \xXX \u{...} \z \n）/整除 `//`/位运算
     `& | ~ << >>`/取长 `#`/goto/label/元方法索引/多返回值/表构造符。
   - xmake 域面：`set_xmakever`/`add_moduledirs`/`add_requires`(+`requireconfs`)
     /`includes`（相对/`modules/*`通配/@builtin/绝对/{rootdir}）/
     六个结构域 `target|option|package|rule|task|toolchain`(+`namespace`/
     `_end`)及其域内 API（`set_kind`/`add_files`/`set_values`/`on_config`…）、
     脚本块（`on_load`/`on_config`/`on_build`…与 `before_/after_` 变体）、
     `import`（相对/绝对/继承 `_super`/匿名/`try`/`nocache`/别名）、
     description 域 vs script 域的上下文差异、模块路径（`a.b.c`、前导点）。
2. **IDE 行为矩阵**（`ide-behavior-matrix.md`）：每个语法面 × 每个 IDE 行为
   （解析诊断、语义高亮、补全（含**打字中间态**：域指令打到 `set_` 时、
   `target:` 打到冒号后、字符串里打路径、半截 API 名）、导航（go to
   declaration/usage、结构视图）、引用（include 链接、rename）、格式化、
   折叠、live template、unresolved 检查的误报/漏报）。
3. **样例工程矩阵**（`sample-projects/`，放在本工作树内、不提交或按需提交）：
   - P1 最小合法工程（根 xmake.lua 单 target）；
   - P2 嵌套工程（根 + `src/*/xmake.lua` + `includes`，覆盖通配与子目录）；
   - P3 全结构域工程（六域 + namespace 嵌套 + `_end` 配对）；
   - P4 脚本密集工程（每个 on_* 块 + import 各种形态 + `_super` 链）；
   - P5 恶意/畸形工程（缺右括号、半截指令、错误 API、循环 includes、
     二进制垃圾）——验证失败路径的优雅性；
   - P6 真实主义工程（按 cmsis 形态：toolchain + armcc 选项 + 多目标 + 包）。
4. **问题清单**（`issues.md`）：每条 = 复现步骤 + 证据（截图路径/日志摘录/
   PSI 树）+ 严重度 + 修复提交引用。
5. **结论**（`README.md`）：覆盖矩阵统计（多少格验证通过/失败/未覆盖）+
   已修复数 + 遗留问题数，作为"语法支持是否正确"的证明。

## 沙箱操作要点

- runIde 前：`gradlew.bat compileKotlin compileTestKotlin` 快速自检；
- runIde 后：沙箱 CLion 2026.2 用 clion MCP 接管（打开样例工程、驱动编辑器）；
  电脑控制用于真实键入节奏（`computer-use` skill）；
- 沙箱 `idea.log`：`D:/caches/intellijPlatform/sandbox/xmake-idea/CL-2026.2/log/idea.log`
  （插件异常第一时间看这里）；
- 每轮修改后：`gradlew.bat compileKotlin compileTestKotlin` + 受影响测试类；
  收尾跑全量 `gradlew.bat test`。

## 边界

- 修复只落 `preview-v3-validation` 分支；**不要动 `preview-v3`、
  `feat/native-workspace`、上游 dev**。
- 不重写架构；语言支持的正确性问题优先于风格问题。
- 完成或阶段完成后：更新本文件的"产出物"小节并汇报。

## 产出物（验证会话更新）

- `docs/validation/README.md` —— 覆盖统计与结论（语言核心正确；工程接入层有
  I-10/I-11 两个开箱可用性缺陷）。
- `docs/validation/syntax-matrix.md` —— Lua 5.4 面 29 格 + xmake 域面 17 格，
  0 未覆盖。
- `docs/validation/ide-behavior-matrix.md` —— 行为矩阵 + 第八节沙箱动态实测记录
  （电脑控制真实键入：补全暂态/半截字符串/空白 label/位运算/垃圾文件/internal
  PSI Viewer）。
- `docs/validation/issues.md` —— 问题清单：已修复 4（I-01/02/08/09），遗留 7
  （I-03~07、I-10、**I-11(P1) toolkit 检测无自动触发→catalog 恒空→API 补全
  静默失效**——沙箱两轮实测+代码级唯一触发点证据）。
- `docs/validation/sample-projects/` —— P1~P6 样例工程（另复制到
  `E:/Projects/ClionProjects/XMake` 供沙箱打开）。
- 新增回归测试 6 类 47 例（全部先红后绿）；`LuaGrammarContractTest` 与 owner
  镜像守卫按有意变更同步登记。
- 全量 `gradlew clean test` 443 类 / 2218 例全绿。
- 附带发现（构建卫生）：antlr 增量生成可产出词表错位产物（`LuaParser.tokens` vs
  `LuaLexer.tokens` 编号不一致）→ 全绿语法面突发大面积 mismatched input；清空
  `build/generated-src/antlr` 同轮重生成即恢复（已记入 issues I-08 附带发现）。


