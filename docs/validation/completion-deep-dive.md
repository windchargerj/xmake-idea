# 补全功能深挖：运行时函数表导出 / 合成声明 / 参数补全设计

> **历史记录。** 这是上一轮审计的记录，含当时的判断。新一轮审计从 [audit-brief.md](audit-brief.md) 进入，先独立读代码和测试，再回来对照。


> 日期：2026-11-21。针对用户三个问题：①运行时函数表导出的可靠性（"双函数"链路）；
> ②Python（PyCharm）的合成声明怎么做；③xmake 内部机制阐述与参数补全设计。
> 附：Test UI（Starter+Driver）动态测试路线。

## 一、现状："双函数"导出链的真实可靠性（结论：两端都脆，需要换导出方案）

当前插件每次 catalog 刷新跑**两个函数**（`XMakeRuntimeCatalogService.refreshApis`，
`XMakeRuntimeCatalogService.kt:118-142`）：

1. `listing("apis")` → `xmake show -l apis --json`（`ProfileCommands.kt:41`，
   失败回退 plain 形式）→ 产出 7-key JSON（description/script/instance 各类 API 名单）。
2. `REGISTRATION_EXPORTER`（`XMakeRuntimeCatalogRefresh.kt:190-216`）→
   `xmake lua -c` 脚本遍历 `project.apis()` → `runtime_api_registrations`。

**实测脆弱点（xmake v3.1.2，本机）**：

- `xmake show -l api` 在 v3.1.2 直接报 `unknown list name`——CLI listing 端在新版本已不可靠。
- `project.apis()` 只给出约 **28 条**描述域 API——`REGISTRATION_EXPORTER` 遍历它拿不到完整 API 面。
- `decodeXMakeApisCatalogPayload` 要求 JSON keys **精确等于** 7 个（fail-closed），
  任何上游新增 key 都整批拒绝（`XMakeRuntimeCatalogRefresh.kt:63`）——前向兼容被焊死。

结论：**"双函数"形式必须升级为"单一综合 dump 脚本"**（见下节方案），decode 侧同时
改为容忍超集 keys（保留必需 key 校验），两处合起来才能支撑"更加可靠"。

## 二、xmake 内部机制（实测 + DeepWiki，v3.1.2）

### 2.1 API 注册机制

- 唯一注册入口：`core/base/interpreter.lua` 的 `interpreter:api_define()`。
  `core/project/project.lua` 的 `project.interpreter()` 逐组调用
  `api_define(target.apis()/option.apis()/package.apis()/rule.apis()/language.apis()/toolchain.apis()/project.apis())`。
- 条目是 `"scope.api_name"` 字符串或 `{name, func}` 自定义对，按
  `set_/add_/del_/remove_/on_/before_/after_` 前缀分发，**category（values/paths/
  keyvalues/custom/dictionary/groups/script）决定参数语义**——category 是无文档时
  推断参数形态的直接依据（paths=路径、keyvalues=键值对、values=值列表）。
- **不在任何 `.apis()` 里的内置 API**：`includes()`/`set_xmakever()` 等在
  `core/base/interpreter.lua`（约 756-768 行）硬编码 `api_register(nil, ...)`。
- 运行时动态扩展：`interp_add_scopeapis` 允许规则/语言加载期注册新 API——
  **API 面必须每次现场读取，不可硬编码清单**。

### 2.2 实例对象模型

- 实例方法定义在模块局部表 `_instance`（如 `core/project/target.lua` 的
  `_instance.name/_instance.kind`），`new()` 用 `table.inherit(_instance)` 复制构造。
- **DSL scope API 与实例方法是两套体系**：描述域 `set_kind()` ↔ 实例侧 `set("kind",...)`。
- 实例方法枚举有**官方先例**：`xmake/plugins/show/lists/apis.lua` 的
  `script_instance_apis()` 就是"构造实例 + 遍历非下划线函数键"——运行时枚举可行且正统。

### 2.3 API 面实测分布（v3.1.2）

| 来源模块 | 描述域 | 实例方法 |
|---|---|---|
| project（core.project.project）| 28 | — |
| target（core.project.target）| 133 | 140 |
| option（core.project.option）| 16 | 26 |
| rule（core.project.rule）| 78 | 15 |
| package（**core.package.package**，非 core.project.*）| 38 | 174 |
| language（core.language.language）| 161 | — |
| toolchain（core.tool.toolchain）| 14 | 38 |
| **合计** | **≈468** | **≈393** |

`_G` 遍历补不了 DSL API（脚本沙箱 env 里 `target()` 不存在，真实 `_G` 需
`debug.global()`，实测 89 个全局）。

### 2.4 推荐导出方案（v2：单脚本多源合并）

插件随包带 `dump.lua`，`xmake lua dump.lua` 执行，输出走 `print`：

1. 逐模块 `import` + 调 `.apis()`（上表 7 模块）→ 描述域全名 + **category**；
   每条 import/调用 `pcall` 降级（模块路径随版本漂移：package/language/toolchain
   已迁出 `core.project.*`）。
2. 实例方法：构造实例（`target.new()`/`option.new()`/`rule.new()`/`package.new()`/
   `toolchain.load("clang")`）后遍历函数键（对齐官方 `script_instance_apis`）。
3. 解释器硬编码 API（includes/set_xmakever）：离线 grep 安装目录
   `core/base/interpreter.lua`（运行时无公开枚举器）。
4. 脚本域 API：枚举 `core/sandbox/modules/*.lua`（os/io/path/is_* 等）→
   覆盖 on_* 脚本体补全。
5. **参数数据（关键新增）**：Lua 5.4 下 `debug.getinfo(f,"u").nparams` 给参数个数、
   `debug.getlocal(f, n)` 给**形参名**（实测可用：返回 nparams=2、local1="a"）——
   以 `_LUAJIT` 守卫（LuaJIT 下不可用）。

输出 JSON 加 `schema_version` 字段；插件 decode 改为"必需 keys 校验 + 超集容忍"。

## 三、参数补全设计（数据源排序）

| 优先级 | 数据源 | 提供什么 | 评估 |
|---|---|---|---|
| 1 | **运行时 debug 库**（dump v2 集成）| 参数**个数 + 形参名** | 实测可用（Lua 5.4）；无语义/类型；LuaJIT 需守卫 |
| 2 | **xmake-docs 解析**（`docs/api/description/*.md`）| 参数语义、取值枚举（set_kind=binary/static/shared…）、描述文本 | 语义最全；md 解析按 API 名 join 运行时名字表，名字不一致时降级 |
| 3 | 安装目录源码解析 | 名字集兜底 | 权威、随用户版本；无参数文档 |
| 4 | 人工精修 Top N | add_files 模式串、set_kind/set_policy 枚举等高频项 | 成本可控、体验最好 |

落地形态：
1. **catalog JSON 扩展** `api_signatures: { "<name>": { params: ["..."], arity: n, source: "runtime|docs|manual" } }`；
   decode 超集容忍 + schema_version。
2. **补全呈现**：`ApiCompletionEntry` 增加签名 tailText（如 `set_policy(name, value)`）；
   插入 handler 用占位符（`PsiBuilder`-style `Placeholder`/`NamedInsertHandler`）。
3. **参数信息（Ctrl+P）**：基于签名表注册 `ParameterInfoHandler`；无签名数据时静默。
4. **值枚举补全**：从 docs 提取 set_kind/set_values/set_languages 等枚举 → 字符串参数位置专用补全源。

## 四、Python（PyCharm）合成声明对比——官方现役机制与借鉴

PyCharm 对"无法静态分析的 API"采用**三层设计**：外置生成器（Java 侧 `PySkeletonGenerator`
把 `generator3` 助手作为子进程在目标解释器中跑，按行读 JSON 进度）+ 声明文件（
`ModuleRedeclarator` 反射出函数/类写成 .py 树）+ **最低优先级回退**（解析时
`PyResolveImportUtil` 分级：手写/社区 stub > 生成骨架；骨架"always as fallback"）。

### 4.1 Python 做对了的 5 件事（含对 xmake 的映射）

| Python 做法 | 对 xmake 的映射 |
|---|---|
| 生成器独立子进程 + JSON 流式进度（绝不进 EDT）| catalog 导出放后台进程，IDE 只消费流式结果 |
| 签名三档降级：反射 → 文档解析 → `(...)` 宽容签名，**符号永不静默丢失** | runtime debug 参数 → docs 解析 → `(...)` 宽容，2400 个 API 全部可补全 |
| 失败隔离：每模块独立子进程 + 版本化失败戳（旧 `.blacklist`：路径+生成器版本+mtime），失败跳过、汇总警告、不无限重试 | 按模块分文件生成，单模块导出失败打戳跳过 |
| 缓存按内容哈希键控（二进制 SHA-256）+ `required_gen_version` 版本下限 | 缓存键 = xmake 版本/catalog 哈希；文件头写生成器版本戳 |
| **预打包快照 + 运行时生成双轨**（`DefaultPregeneratedSkeletonsProvider` 加速首启）| 插件内置按 xmake release 预生成快照，首启即用，后台按本机版本刷新 |

### 4.2 不适用于 xmake 的做法

- **运行时 import 反射做 API 发现**（Python 扫 sys.path 导入活模块）——Lua 无反射，
  必须以 CLI 显式导出 catalog 为唯一发现源（核心差异点）。
- typeshed 社区分发生态——xmake 无第三方 stub 生态，需全量自维护。
- 导入路径镜像文件树（`a.b` → `a/b.py`）不完全适用，但"**一逻辑模块一文件**"原则保留。

### 4.3 对合成声明方案的具体建议（吸收 Python 后的定稿）

1. **文件组织修正（推翻此前"单文件分组"倾向）**：按逻辑模块拆分多文件
   （`target.lua`/`os.lua`/`utils.lua`…），每文件头注释写 catalog 哈希 + 生成器版本戳；
   2400 个 API 不进单一 `__xmake_api_declarations__.lua`（diff/缓存/按需生成全部受益）。
   这同时回答"类化 vs 扁平"：Python 的答案是**按模块结构的声明树**，既非纯扁平
   也非伪类——用模块表 + 函数声明的自然组织，不发明运行时不存在的伪实例类。
2. **生成时机**：StartupActivity 级调度（对齐 I-11 修复的 Activity），检测 xmake
   路径/版本变化才触发；同刷新进行中则合并请求；Task.Backgroundable，完成后
   invokeLater 重启 daemon 分析。
3. **可靠性**：进程崩溃/超时 → 保留上一份好快照 + 用户通知；失败模块打戳跳过。
4. **解析优先级**：项目内用户符号 > 手写参数覆盖 stub > 内置预生成快照 > 本机新生成。
5. **按需补洞**：未解析的 xmake 符号若在 catalog 中存在 → "生成该模块声明" quick fix。
6. **覆盖层**：catalog 缺参数名时合并插件资源里的手写"参数名覆盖表"（等价
   generator3 的文档档位）——无反射运行时下恢复参数名的补充手段（与三、2 的
   docs 解析互为表里）。
7. **清理语义**：每轮刷新删除 catalog 中已消失的 API 声明，不累积僵尸。

## 五、Test UI（Starter + Driver）动态测试路线

- `testUi` 任务 = `TestIdeUiTask`（继承 Gradle `Test`，JUnit 5），依赖
  `TestFrameworkType.Starter`（ide-starter-junit5 / ide-starter-driver / ide-starter-squashed）。
- IDE 在独立进程启动（测试与 IDE 运行时隔离）；Driver 用 **XPath 组件搜索 + JMX** 驱动 UI。
- 官方现役（`intellij-ui-test-robot` 已无长期支持）；docs:
  https://plugins.jetbrains.com/docs/intellij/ide-starter.html
- 计划用例：①I-11 实机关闭验证（toolkit 检测日志 + catalog 加载断言）；
  ②goto/includes/policy 弹窗存在性；③I-12 冒号空 prefix（driver 键入，无焦点问题）；
  ④I-13 hover 定级。

## 六、综合研判（多轨道研究工作流，2026-11-21）

> 工作流：轨道1（代理实验评测导出全方案）+ 轨道2（代理评测合成声明锚定方式）+
> 轨道3（本地：参数数据源实证）→ 决策矩阵 → 最终推荐。

### 6.1 轨道3 证据：参数数据源（已实证）

- **xmake-docs md 格式高度可解析**（`docs/api/description/project-target.md` 实测）：
  每个函数 = `## <api>` 标题 + `#### Function Prototype` 内 Lua 代码块（**类型化签名**：
  `set_kind(kind: <string>)`、`add_defines(defines: <string|array>, ..., {public|interface|private = <boolean>})`）
  + `#### Parameter Description` 两列表 + **取值枚举表**（set_kind/set_strip/set_symbols/
  set_optimize/set_warnings/set_languages）。陷阱：`::: tip` 容器、版本注记（"2.5.5 起"）、
  弃用别名（del_files→remove_files）、个别 API 缺 prototype 段——解析器需逐项容错，
  且解析结果按 API 名与运行时名字表 join，名字缺失时降级。
- **运行时 debug 库**（轨道1 代理实验中，待数字回填）。
- **呈现管线已就绪**：`ApiCompletionEntry(name, typeText, kind, insertKind)` 加
  `signature: String?` 字段 + `withTailText` 即可出签名提示；插入 handler 分支已存在
  （`XMakeCompletionInsertHandlers.handlerFor`）；Ctrl+P 需新增 `ParameterInfoHandler` 贡献。
- **触发与缓存现状**：refresh 已有 debounce（Channel.CONFLATED）+ 按读触发
  （`ensureRefreshScheduled`）；`XMakeCatalogRefreshSuccess` 已带 toolkitId/runtimeVersion
  ——Python 式"版本变化才刷新"直接映射为缓存键 `(toolkitId, runtimeVersion, catalog哈希)`；
  合成声明侧已按 modificationCount 代际缓存。改动集中在键的选取而非机制。

### 6.2 轨道1：导出机制方案矩阵（真机实验实证，v3.1.2）

**决定性修正**：官方枚举口一直存在——列表名是 **`apis`**（前轮误试 `api`）。
`xmake show -l apis` 实测 2.26s/82KB/exit 0，7 keys 与 fixture 完全同构；更优的
结构化通道：`import("apis", {rootdir = os.programdir().."/plugins/show/lists"}).apis()`。

| 方案 | 完整性（实测） | 速度 | 失败降级 | 实现成本 | 风险 |
|---|---|---|---|---|---|
| **A 单综合 dump v2** | **2266 条 + 574 参数签名**；fixture 覆盖 **100%**（2220/2220，新增 44=版本漂移）| **0.67~0.72s**，exit 0，stderr 0B，stdout 100.9KB | 5 源各自 pcall+计时+错误收集 | 中（已写出跑通，188 行）| 沙箱 pairs 死循环坑（见下）；json.encode 失败是 raise 需 pcall |
| B 分域 4 脚本 | 同 A | 4 次共 1.158s（固定开销 ×4）| 实证：单模块坏其余仍导出（355 条 + errors 标注）| 高（×4 脚本+解析）| 输出分散；同样踩 pairs 坑 |
| C 离线源码解析 | 实例方法 **140/140 与运行时一致**；scope 仅 62.8%（language.apis() 动态生成）；builtin/extension 面完全无法静态提取 | 0 运行时 | 不适用 | 高（1701 个 .lua）| **无法精确判版**；动态 API 永久缺失 |
| D 快照+运行时双轨 | 快照=CI 跑 A；运行时=A | 快照 0s / 运行时 0.7s | 互为兜底 | 低（仅合并逻辑）| 合并策略：运行时按 key 整体覆盖，快照只补缺失 key |
| E 其它 CLI 通道 | `show -l apis` 全量（官方真源）；show 无参无 API 面；内联 `xmake lua "expr"` 不可用 | 2.26s（比 A 慢 3 倍）| 列表名错误即退出 | 低 | ANSI 色码+表格解析脆弱 → 仅作诊断通道 |

**推荐排序**：**A 第一**（唯一同时做到 100% 覆盖/0.7s/零噪音/随安装版本自适配/
五源降级；参数签名 739 条是独有价值）；**D 与 A 组合**（A 失败/超时回退 CI 快照，
按 `xmake_version` 键控）；C 仅作 CI fixture 生成；E 诊断用；B 不推荐。

**关键工程事实（写 dump 脚本必读）**：
- **沙箱 pairs 死循环**：`xmake lua` 沙箱 `pairs` 遍历 `sandbox.builtin_modules()`
  返回表会无限自调用（`core/sandbox/modules/pairs.lua` 的 `t:pairs()` 自指）——
  官方 apis.lua 也先 clone 后 `pairs/ipairs=nil`。**一律用 `debug.global().pairs`**。
- **输出协议**：xmake lua 所有诊断（含 error banner）走 stdout、stderr 恒 0B——
  解析必须用长度前缀行（`DUMP_V2_LEN n`）校验截断；print 1.2MB 单行实测无截断。
- **参数数据三档的实证边界**：实例方法（os.cp=[srcpath,dstpath,opt] 等，574 条）与
  builtin 模块（53 模块）参数名运行时可取；**scope API（set_kind 等）是解释器动态
  注册、运行时无函数实体——参数名只能来自 docs 解析**。
- `xmake.version()` 返回对象需 `tostring()`；toolchain.load 实测 0.015s 无副作用。

证据文件曾在 `C:/Users/windc/AppData/Local/Temp/xmake-export-eval/`（dump_v2.lua 终版脚本与全部实验输出）。该临时目录已于 2026-12-12 清理：脚本的终版以仓库内的 `src/main/resources/scripts/xmake-api-dump-v2.lua` 为准，实验结论以本节文字为准。

### 6.3 轨道2：合成声明锚定方式方案矩阵（平台 API 事实核查）

| 维度 | A 单内存文件（现状）| B 按模块多文件 | C 现代 Symbol API | A′ 微投影 | E 无锚点 |
|---|---|---|---|---|---|
| Ctrl+B | 可用（FakePsiElement→backingIdentifier；平台先例 `MavenPsiElementWrapper`/`GoToSymbolProvider.BaseNavigationItem`）| 等价 | `PsiReference.resolve()` **不能返回 Symbol**（确认）→ 须改 `PsiSymbolReference.resolveReference()` 双 API 重写；无锚目标需自实现 NavigatableSymbol | 同 A（文件只剩一个条目）| 失去（"nowhere to go"）|
| find usages | fullName+generation 身份判定可用 | 同 A | 需 `SymbolSearchTargetFactory`+SearchService 全新面 | 同 A | 失去身份判定 |
| quick doc/hover | **全仓未注册任何 DocumentationProvider**（grep 确认）| 同 A | `documentation.targetProvider` EP 可产出 catalog 元数据 target | D 叠加即得（最低成本）| 与导航脱钩 |
| structure view 噪声 | 导航落地看到 ~2266 条 function（噪声大）| 分散到 ~50 文件 | 无 | **微投影仅 1 条，噪声消失** | 无 |
| I-05 成本 | 每次查找全量解析 ~90KB/~1.5-2万节点，估 15-60ms/次 **EDT 读锁内**；`isSoft()=true` 使高亮 pass 不触发 | 每文件 <1-2ms；总文本不变 | 无解析但链路重写 | **亚毫秒（~40B 投影）** | 零 |
| 契约测试破坏 | — | 2-3 个文件名/全文断言破 | **~12-18 个测试重写** | **零破坏**（10 个 reload 测试天然通过）| 4 个 resolve 用例失效 |
| 实现量 | — | ~150 行+键控 | ~400-600 行 | **~20-40 行**（单文件改动）| 删码但 UX 倒退 |

**平台事实**（deepwiki 确认）：FakePsiElement **未弃用**、Maven 同构先例活跃使用；
`PsiFileFactoryImpl` 建 `LightVirtualFile` 不入 VFS → 合成文件**对用户不可见**
（不进 Go to File/Recent/Project view）→ Python"多文件可浏览"的理由在此不成立；
Symbol 默认不可重命名但需显式 RenameTarget；空导航目标集合法（PolySymbol 默认 emptyList）。

### 6.4 最终研判（全部决策点定案）

**研究对先前判断的两处推翻**（诚实记录）：①导出端——官方 `apis` 列表口存在，
"CLI 已坏"结论修正为"参数错误"；②合成声明端——**多文件按模块方案被否**（Python
的文件组织理由依赖"骨架对用户可浏览"，而我们的合成文件经确认对用户不可见），
微投影 A′ 以零测试破坏 + 亚毫秒成本胜出。这正是"先探索后断言"的价值。

**决策矩阵汇总**：

| 决策点 | 定案 | 关键依据 |
|---|---|---|
| 函数表导出 | **dump.lua v2 单综合脚本**（官方 apis() 主源 + 实例遍历 + debug.global + 5 源 pcall 降级 + 长度前缀协议）| 100% fixture 覆盖、0.7s、2266+574 条实测 |
| 快照兜底 | **CI 预生成快照 + 运行时刷新**，运行时按 key 整体覆盖、快照补缺失 | A 失败/超时/旧版无 lists 时兜底 |
| 合成声明 | **A′ 微投影**（每次查找只拼 ~40B 单条目投影），I-05 就此关闭 | 亚毫秒/零测试破坏/噪声消失；多文件被证据否决 |
| 参数数据 | **三档**：scope API→docs 解析（运行时无函数实体，实证）；实例方法+builtin→运行时 debug.getlocal（574 条实测）；Top N→人工精修 | 各档边界均有实测证据 |
| catalog schema | `schema_version` + 必需 keys 校验 + **超集容忍**；缓存键 `(toolkitId, runtimeVersion, catalog哈希)` | 现有精确 7-keys 校验焊死前向兼容 |
| 参数呈现 | `ApiCompletionEntry.signature` + `withTailText` + 占位符插入 + Ctrl+P ParameterInfoHandler（无数据静默）| 管线槽位现成 |
| hover/quick doc | A′ 之上叠加 `DocumentationTargetsProvider`（catalog 元数据 target）| 当前全仓无 DocumentationProvider，叠加成本最低 |
| 动态测试 | Starter + Driver（`testUi`/JUnit5），电脑操作仅探索 | 焦点/确定性/CI 三重优势 |
| Symbol API 切换 | **不做**（列为长期方向）| 双 API 重写 400-600 行 + 12-18 测试重写，收益不抵 |

**实施路线（顺序即依赖）**：
1. dump.lua v2 落地为插件资源 + `LuaScriptDumpExporter`（替换双函数；长度前缀解析）
2. decode 超集容忍 + schema_version + 版本键缓存
3. A′ 微投影改造 `SyntheticApiDeclarationIndex.syntheticDeclaration`（I-05 关闭）
4. catalog `api_signatures` 接入 `ApiCompletionEntry.signature`/tailText/占位符
5. docs 解析器（构建期离线 → 随插件资源；scope API 档）
6. DocumentationTargetsProvider（hover 元数据）
7. Starter UI 测试第一批（I-11/三管线/I-12/I-13）
8. Top N 人工精修签名（add_files/set_kind/set_policy…）

---

## 七、行动清单

> 已被 §6.4 综合研判的"实施路线"取代——保留本节作为对照（Python 借鉴初版），
> 以实施路线为准：其中"多文件化"被微投影 A′ 否决，"按需补洞 quick fix"并入长期方向。

---

## 八、参数位语义补全落地与复审（2026-11-23）

§6.4 实施路线第 4/5 步的代码落地记录。核心：**字符串内补全从"逐 API 启发式"重构为
"PSI 取光标前原文 + 数据驱动语义注册表"**。本节在首版落地后被整体复审过一次，
§8.3 记录了对首版结论的推翻。

### 8.1 架构

```
CompletionContextDetector.detect()
  └─ resolveStringArgumentContext(parameters)
       ├─ StringLiteralAtCaret.resolve(originalFile, offset)
       │    读未插入补全占位符的那份文件
       │    prefix = 字符串内容起点到光标的原文
       │    内容范围由 LuaStaticStringLiterals.contentRange 给出
       │      （已闭合 / 未闭合 token、长括号及其首换行）
       ├─ argumentPositionAt(stringNode) → (call, calleeName, ordinal)
       └─ ArgumentSemanticRegistry   ← 单一事实源
XMakeCompletionProvider
  └─ 候选以 withTypedText(prefix) 加入：每个候选的 matcher 前缀 = 光标前原文
XMakeCompletionInsertHandlers.replacesStringContent(value)
  └─ 选中后用取值替换整个字符串内容
```

- import / add_imports 保留各自的调用资格判定，其余 API 用 plain-call 三态观察
  （证实被遮蔽或成员调用才静默，解析器恢复态放行）。
- 已删除的启发式链：`CompletionSyntaxContext` 里的文本扫描式前缀探测
  （`detectImportPrefix`、`detectSetPolicyPrefix`、`findImportPathString`、
  `extractQuotedPrefix`）及其下层 `LuaCallStringTextRecovery`、`LuaQuotedStringPrefix`。
- 后续演进见 §九（scope 门、实例形态、按属性建表）与 §十（类型骨架、路径参数、Ctrl+P）。

### 8.2 平台契约：matcher 前缀就是"将被替换的已输入文本"

同版本平台源码（263.7307.200）读到的四条事实：

1. **替换范围**：选中候选时平台替换 `[光标 − pattern 长度, 标识符末尾)`，
   pattern 长度取自该候选自己的 matcher 前缀
   （`LookupImpl.insertLookupString`、`LookupOffsets.getPrefixLength`）。
2. **边输入边收窄**：lookup 用 `matcher.cloneWithPrefix(前缀 + 新输入)` 重新过滤每个候选
   （`LookupArranger.prefixMatches`）。
3. **唯一匹配直接插入**：显式触发时，只有一个候选且 pattern 非空，平台直接插入而不弹窗
   （`DefaultCompletionContributor.handleAutoCompletionPossibility`，
   由 `CodeCompletionHandlerBase.shouldAutoComplete` 调用）。
4. **平台先例**：`FilePathCompletionContributor` 对字符串内的路径补全，同样以
   "内容起点到补全点的原文"作 matcher 前缀（路径取最后一段）。

结论：字符串内候选的 matcher 前缀必须恰好等于光标前的已输入原文。前缀为空的 matcher
会让平台认为没有文本需要替换。

### 8.3 复审纠正（首版本节的结论作废）

首版在此处记录的"平台 matcher 在渲染前丢弃字符串内候选"是**误判**，
对应的修法（字符串内候选统一用 `PlainPrefixMatcher.ALWAYS_TRUE`）是**误修**。

- **现象真相**：`set_kind("st⎮")` 只有 `static` 一个候选，被平台按 §8.2 第 3 条直接插入，
  lookup 随之关闭。测试看到空列表不是候选丢失，而是候选已经进了文档。
- **误修后果**（在首版提交上用探针实测的文档结果）：
  `set_kind("ststatic")`、`set_kind("STstatic")`、`set_kind("statstaticic")`、
  `set_languages("cc11")`、`set_policy("build.cbuild.c++.clang.fallbackscanner")`、
  `includes("sesecond.lua")`。
- **回归的证明**：在误修之前的提交 `0f2b63ef` 上用同一探针实测，policy 与 include 的
  插入结果是正确的，所以这两条是回归而不是原有缺陷。
- **漏检原因**：当时的测试只断言候选列表里有什么，没有断言选中后文档是什么；
  让测试变绿的恰恰是关掉了平台的唯一匹配插入。
- **同类**：`goto` 标签补全更早就用了同一种空 matcher 写法，`goto do⎮` 选中得到
  `goto dodone`，对应的旧测试还把"不管输入什么都列出全部标签"写成了预期。一并改正。

### 8.4 测试

`XMakeArgumentValueCompletionTest` 断言分三类：提供什么（弹窗）、选中后文档是什么、
继续输入怎么收窄。同类断言：`testIncludePathTypedPrefixInsertsTheSibling`、
`testGotoTypedPrefixInsertsTheMatchingLabel`、`testGotoWithNonMatchingPrefixStaysQuiet`；
`LuaStaticStringLiteralsTest` 的两个 `contentRange` 用例。

hook 接收者按 scope：`XMakeCompletionEditorInsertionTest` 覆盖 target / rule / option /
toolchain / task / package。依据为 xmake-docs（`custom-rule.md` 中 rule 的全部 hook 接收
`target`；`custom-toolchain.md` 为 `toolchain`；`configuration-option.md` 为 `option`；
`plugin-and-task.md` 的 `on_run` 无参数），xmake 自带规则文件中的写法与之一致。

### 8.5 复审时的遗留与去向

| 当时遗留 | 去向 |
|---|---|
| 注册表缺 scope 维度 | §九 已做（运行时门） |
| 脚本域实例 API `target:set("kind", v)` 未覆盖 | §九 已做 |
| shadowing 守卫只覆盖 import / set_policy | §九 已做（三态观察） |
| import 路径用空 matcher | §九 已做（按段 matcher，删掉自写插入处理器） |
| 取值数据是文档的子集 | §九 对齐本机 `gcc.lua`（`set_languages` 补 15 个、`set_kind` 补 `moduleonly`）；§十 起由解析器生成 |
| 快照无法机械再生 | §十 推翻：能解析 4 种原型形态的解析器已可再生 |

---

## 九、xmake 核心研究与 scope 语义落地（2026-11-23 第二轮）

用户要求研究 xmake 自身源码、把该 dump 的都 dump 出来、讲清架构并证明无问题。
本章是研究结论、管线定案与证明。

### 9.1 xmake 自身源码的关键事实（本机 v3.1.2+HEAD.5d21e9daf 实证）

1. **描述域 DSL 的解释器就是 Lua**（`core/base/interpreter.lua`），API 面完全声明式：
   八个 scope 模块各自提供 `.apis()` 表（values / keyvalues / paths / script / custom /
   groups / dictionary 七种类型），经 `interp:api_define(...)` 注册，同时记入
   `interp:api_definitions()`。
2. 实测 `project.interpreter():api_definitions()` 返回 **466 条带类型定义**
   （values 236 / script 157 / paths 33 / keyvalues 16 / custom 15 / groups 5 /
   dictionary 4）；按 scope：target 179 / rule 78 / package 65 / option 61 /
   toolchain 51 / root 29 / task 3。
3. **scope 合法性是 xmake 的运行时语义**：在 option 里调用 target 的 API 会直接
   raise "cannot be called in option()"；scope API 在 root 也可用
   （`rootscope_set("target")`，root 调用落入根 scope）。
4. **三种调用形态是同一机制**：`set_kind(v)` ≡ `target:set("kind", v)`
   （`_instance:set` = `info:apival_set`）；内联表 `target("foo", {kind="static"})`
   的键也按 `set_/add_/on_` 前缀解析到同一批 API。
5. **取值枚举没有中心表**：`set_languages`/`set_warnings`/`set_optimize` 等的合法值
   是每个编译器工具文件（`modules/core/tools/gcc.lua` 等）内 `nf_<name>` 函数的局部
   映射，调用时才构造；builder 经 `tool["nf_" .. apiname]` 调用。
6. 本机 `luajit=false`：任何字节码内省路线不可用（dump 脚本已验证 `jit.util` 缺失）。
7. 官方 lists 插件（`plugins/show/lists/apis.lua`）把类型压平成纯名字；dump v2 采用
   它的枚举加 `project.apis()` 的类型注册，即官方口径。

### 9.2 数据管线定案

| 事实 | 来源 | 已有管线 |
|---|---|---|
| scope API 名面（含 scope 维度） | 运行时 `apis()` 的 `description_scope_apis`（每条 `scope.api`） | dump v2 已导出，catalog 已消费 ✓ |
| root/builtin/script/模块 API 面 | 运行时 `apis()` 其余键 | 同上 ✓ |
| instance 方法 + 参数签名 | 运行时 debug.getinfo/getlocal | dump v2 已导出 ✓ |
| policies（84 条） | 运行时 `policy.policies()` | catalog 已导出 ✓ |
| 字符串取值枚举 | docs（§十起由解析器生成快照，仅文档没列的值保留人工核实） | 快照 ✓ |

结论：**不需要 v3 schema**（§十 补充：类型骨架走已有的 `runtime_api_registrations`，同样不需要新 schema）。v2 dump 已经携带本轮需要的全部数据（scope 维度本来就在
`target.set_kind` 这样的名字里），缺的是补全层从未使用它。 §8.5 第 5 条的数据子集
问题按本机源码对齐：`set_languages` 补 15 个运行时已支持的取值（`c23 gnu11 gnu17
gnu23 gnulatest cxx1z gnuxx1z cxx2a gnuxx2a cxx2b gnuxx2b cxx2c gnuxx2c cxx26
gnuxx26`），`set_kind` 补 `moduleonly`（运行时 `is_moduleonly` 谓词实证，文档漏收）。

未来扩展（当 NAME 语义接入时再 dump，来源已探明并实测）：platforms 17、
archs 按平台、modes 13（`mode.*` 规则名）、toolchains 77（`platform.toolchains()`）、
builtin rules 181（`rule.rules()`）、target kinds 8（实例 `is_*` 谓词）。

### 9.3 补全架构（终态）

```
StringLiteralAtCaret ── 字符串节点 + 光标前原文（LuaStaticStringLiterals.contentRange）
  ├─ plain call → 资格判定（import/add_imports 专用守卫；其余 proven-shadow 三态）
  │     └─ ArgumentSemanticRegistry.semanticsFor(callee, ordinal)   ← 属性语义表
  ├─ method call (receiver:method) → MemberReceiverTypeInference → XMakeType.Instance(scope)
  │     ├─ ordinal 0 → INSTANCE_PROPERTIES：catalog 的 scope API 面派生属性名
  │     └─ ordinal n → property = 第一参数内容 → semanticsFor("set_prop", n-1)
  └─ runtime 门（XMakeArgumentCatalog）：knows(callee) ∧ acceptsAt(callee, scope)
        与 xmake 一致：root 接受任意 scope API；scope 内只接受本 scope 的
XMakeCompletionProvider → withTypedText(prefix)（§8.2 平台契约）
XMakeCompletionInsertHandlers.replacesStringContent(value)（整值替换）
```

语义表按**属性**建（kind/deps/policy/...），因为 xmake 的 `set_/add_/on_` 前缀
就是属性读写的形式变换；root API（includes/import/inherit）单独一表。
docs 快照的 enums 键（参数名）即属性名，两种调用形态共用同一份取值。

### 9.4 证明

行为矩阵（全部有测试断言，括号内为用例名）：

| 工况 | 断言 |
|---|---|
| `set_kind("st⎮")` 唯一匹配自动插入 static | testUniqueMatchIsInsertedWithoutAPopup |
| `"ST⎮"` 得到文档写法 static / 中部光标 / 长括号 / 未闭合 | testChosenValueReplaces... 四例 |
| 继续输入收窄弹窗 | testTypingNarrowsThePopup |
| option 里 set_kind 静默（对齐 xmake raise） | testValueApiInForeignScopeStaysQuietLikeXmake |
| local shadow / `.` 成员调用静默 | testShadowedValueApiStaysQuiet / testMemberValueApiStaysQuiet |
| `target:set("⎮")` 弹窗列属性 | testInstancePropertyPopupListsMultipleMatches |
| `target:set("ba⎮")` 选 basename 落盘 | testInstancePropertyInsertionLeavesTheCallWellFormed |
| `target:set("kind","st⎮")` → static | testInstanceValueArgumentCompletesThePropertyValues |
| 未知接收者 `thing:set` 静默 | testUnknownInstanceReceiverStaysQuiet |
| import：root 段弹窗 / core. 段弹窗 / 唯一段自动插入 | 四个 import 测试 |
| set_policy / includes typed prefix | 既有用例保持 |

数据对照：快照取值 vs 本机 `gcc.lua`（§9.2 清单）；scope 门行为 vs fixture 的
`description_scope_apis`（同一 dump 管线产物，v3.0.9 fixture：scope 面 439 条、
policies 82 条；本机 v3.1.2 实测 scope 定义 466 条、policies 84 条，两条流水线
各自内部一致）。全量 2263 tests，0 failures。平台契约证据链见 §8.2。

### 9.5 遗留

1. TARGET/OPTION/RULE/PACKAGE_NAME 四个 NAME 语义未接项目模型（数据源见 §9.2）。
2. 实例形态只覆盖 set/add；get/del/remove 未覆盖。
3. `api_definitions` 的类型维度（values vs paths vs keyvalues）未进 dump schema；
   语义表目前手工标注，接入后可由类型校验语义表完整性。（§十 已做：类型进 dump，
   用于签名推导与 paths 参数补全；语义表本身仍为手工标注。）
4. dump enums 扩展按 §9.2 清单在 NAME 语义落地时一并做。

---

## 十、运行时类型骨架与文档覆盖层（2026-11-23 第三轮）

本节回答两个质疑：`show -l apis` 出来的 API 面来自 `api_define`，与官方文档漂移；
API 列表里没有参数定义，无法做参数补全。

### 10.1 漂移实测

对象：xmake-docs master@1be02635（2026-11-22）对本机 xmake v3.1.2+HEAD.5d21e9daf。
命令：`./gradlew :tools:xmake-docs-snapshot:run --args="--docs=<checkout> --runtime=<dump 输出>"`。

| 指标 | 数值 |
|---|---|
| 运行时 API 名字（含 builtin 与 scope 入口/结束） | 281 |
| 文档写了的 API（项目 DSL 各页） | 213 |
| 运行时有、文档没写 | 59（script 26、values 19、paths 7、keyvalues 3、custom 2、groups 1、scope 1） |
| 文档写了、本机运行时没有 | 1（`is_subarch`） |
| 版本差 v3.0.9 → v3.1.2（scope API） | 新增 4、移除 4 |

结论：漂移是单向的，文档是运行时的子集。所以运行时必须当主干（决定"有什么"），
文档只能当覆盖层（提供"参数叫什么"）。

### 10.2 运行时到底能给什么

| 事实 | 运行时是否提供 | 实测 |
|---|---|---|
| 每个 API 的类型（values / keyvalues / paths / script / dictionary / groups / custom） | 提供，466 条 scope 限定定义，100% | `interp:api_definitions()` |
| 类型决定的参数形状 | 可推导：`values`→`value...`、`paths`→`path...`、`keyvalues`→`key, value...`、`script`→回调 | `interpreter.lua` 的注册函数族 |
| 参数名字 | 仅实例方法与 builtin 模块（debug.getlocal）；custom API 只有 `(interp, ...)` | 已有 dump 的 `params` |
| 字符串取值枚举 | 无中心表，在各编译器工具的 `nf_*` 函数里 | §9.1 |

### 10.3 定案

| 用途 | 来源 |
|---|---|
| API 是否存在、在哪个 scope 合法、参数形状 | 运行时 dump（按安装的 xmake 版本，不可能漂移） |
| 参数名字、回调参数名字、取值枚举 | xmake-docs，经解析器生成快照；只贴在运行时认识的 API 上 |
| 漂移本身 | 解析器每次运行都输出报告，是可复算的数字 |

### 10.4 落地

1. **dump 带类型**：`runtime_api_registrations` 增加 `interpreter.api_definitions`
   来源的 466 条（与 `project.apis` 去重后共 466），本机实测 0.7 秒、五个数据源全部成功。
   旧版 xmake 没有这个来源时该项静默为空，其余不变。
2. **文档解析器** `tools/xmake-docs-snapshot`：解析 4 种原型形态（带类型参数、变参、
   回调、无参）与 `Value` 表，按 scope 生成 `scope.hook` 条目。合并规则保证文档没有的
   事实不丢：参数以文档为准替换，枚举取并集并报告"仅快照有的值"，页面没覆盖的条目保留
   并报告为手工。
   自检（对 158 条人工快照）：152 条参数完全一致；6 条按文档纠正，其中 5 条是人工快照
   把参数名写错了（`add_requires` 的参数是 `packages` 不是 `requires`）；13 个描述 target
   的 hook 改挂到 `target.*`。快照 158 → 243 条。
   解析器自身在自检中修掉 4 个缺陷：分隔行正则漏了可选冒号、`namespace(name, script)`
   被当成脚本 API、按 scope 逐页对比把"文档只写一次"误算成漂移、`--out` 指向新文件时
   把"上一版"读成空文件造成假绿。
3. **参数签名** `XMakeApiSignatures`：文档名字优先，否则由类型推导
   （`add_cleanfiles(path...)`、`after_load(script)`）。用于补全条目尾注、悬停文档、Ctrl+P。
4. **路径参数补全**：运行时类型为 `paths` 的 API（`add_files`、`set_targetdir` 等，
   含实例形态 `target:add("includedirs", ...)`）按"已输入的目录"列出下一层文件与目录。
5. **Ctrl+P** `XMakeParameterInfoHandler`：每个参数一行，高亮光标所在参数；自定义函数、
   未知 API 不弹。

### 10.5 验证

| 层面 | 证据 |
|---|---|
| 真机 dump | 本机 466 条带类型注册，`target.set_kind → values`、`target.add_files → paths` |
| 解析器 | 幂等（再生成与已提交快照逐字节一致）；对人工快照 152/158 一致 |
| 签名 | `testDocumentedParameterNamesWinOverTheRuntimeType`、`testUndocumentedApiGetsTheSignatureOfItsRuntimeType` |
| 路径补全 | 5 个用例（列出、唯一匹配插入、实例形态、非 paths 类型静默、异 scope 静默） |
| Ctrl+P | 平台 Mock 上下文 7 个用例（文档名、类型形状、回调参数、实例形态、自定义函数、光标在括号外） |
| 全量 | 2279 tests，0 failures |

未验证：Ctrl+P 弹窗与悬停在真实 IDE 里的渲染（只有平台 Mock 级）；CLion/IDEA 的 MCP
服务本轮连接失败，IDE lint 未跑，只做了未用 import 的文本级扫描。

### 10.6 遗留

1. `keyvalues` 的键域只接了 policy；`set_toolset` 的键（工具种类）与值（工具名）未接运行时枚举。
2. TARGET/OPTION/RULE/PACKAGE 四个 NAME 语义未接项目模型。
3. 路径补全不支持绝对路径与 `$(macro)` 开头的路径。
4. xpack DSL（`set_title` 等）不在项目解释器里，解析器已跳过。
5. 文档先于本机运行时的 `is_subarch`：由运行时门拦截，不会出现在补全里。

---

## 十一、真实 IDE 验证与两处光标边界（2026-11-23 第四轮）

前几轮的验证止于平台 Mock 与单元夹具。本轮用 `gradle runIde` 把插件装进沙箱 CLion 2026.3
（263.7307.209），在真实工程 `p7-completion` 上按用户的操作走一遍。本机 xmake
v3.1.2+HEAD.5d21e9daf。

### 11.1 §10.6 遗留的去向

| 遗留 | 去向 |
|---|---|
| 1. `keyvalues` 只接了 policy | `set_toolset` 的键取文档枚举、值取运行时 tools 枚举；`set_policy` 的值不做补全 |
| 2. 四个 NAME 语义未接项目模型 | `XMakeDeclaredNames`：根目录按 xmake `_find_root`（从脚本目录向上，取最高的含 `xmake.lua` 的目录）；沿 `includes` 闭包收集 `target`、`option`、`rule`、`package` 的首个字符串参数；RULE 另并入 dump 的 `builtin_rules` |
| 3. 路径不支持绝对路径与宏 | 绝对目录按字面解析；`$(projectdir)`、`$(scriptdir)` 分别落到工程根与脚本目录；其余宏不解析，静默 |
| 语义表靠手工标注 | `ArgumentSemanticRegistryTest` 对本机 dump 的 466 条真实注册逐条核对：表里每个属性都有写它的 xmake API 且类型与表的假设一致，根 API 都在导出清单里 |
| 实例方法只有 set / add | get 读 `set_` 与 `add_` 写过的属性；del、remove 读 `add_` 列表 |

### 11.2 真实 IDE 上走过的场景

| 场景 | 操作 | 结果 |
|---|---|---|
| 枚举值 | `set_kind("")` 触发补全，输入 `st`，回车 | 弹出 7 种；收窄到 `static`；文档变为 `set_kind("static")`（磁盘确认） |
| 唯一匹配 | `set_plat("win` 触发 | 不弹窗，直接插入 `windows`（来自真实运行时枚举） |
| Ctrl+Q | 光标在 `set_kind` 上 | `set_kind(kind)`、7 个取值、来源 `xmake-docs · target` |
| 回调 | `on_lo` 触发并选中 | 插入 `on_load(function (target)`、空行、`end)` |
| 路径 | `add_files("")`，输入 `src/` | 弹出下一层；插入 `src/main.c` |
| 宏路径 | `add_files("$(projectdir)/` 触发 | 弹出根目录各项 |
| 声明名 | `add_deps("li`；`add_deps("` | 直接插入 `libfoo`（声明在 `sub/xmake.lua`）；空参数弹出 `libfoo`、`app`、`fromlua` |
| 内建规则 | `add_rules("` | 弹出 `android.native_app`、`ascendc`、`asm`、`c`、`c++` 等 |
| 实例形态 | `on_load(function (target)` 内 `target:set("ki`；`target:set("kind", "st` | 直接插入 `kind`；`static` |
| scope 门 | `option()` 块内 `set_kind("st`；对照 `set_warnings("al` | 前者 No suggestions；后者弹出 `all`、`allextra` |
| Ctrl+P | 未闭合参数的行尾；函数名上 | 都显示 `warnings` 并保持，无 IDE 错误 |

### 11.3 真实 IDE 抓到、单元测试没抓到的三个缺陷

1. **Ctrl+P 报 IDE 错误 `Incorrect offsets: start=-1`**。`showHint` 传的是
   `context.getParameterListStart()`，真实控制器里它是 -1。平台 Mock 同样返回 -1，但没有测试去看
   锚点。改为锚定在参数列表的 `(`，测试断言锚点处的字符。
2. **未闭合字符串的行尾没有补全**（No suggestions）。根因：`findElementAt(offset)` 返回从该偏移
   **开始**的叶子；字符串在行尾结束时，光标落在换行空白上，于是判定为不在字符串里。此前的用例光标都在
   仍在延续的 token 内部（`"src/<caret>"` 有闭引号），文件末尾的情况又有兜底，所以只有"行尾且后面
   还有内容"这一格漏了。途中有两次误诊（"同一行前面还有别的调用"、"裸宏的空相对路径"），都被二分
   对照推翻。单元夹具其实一直能复现，是我把 `items=[]` 读成了"唯一匹配已自动插入"而没有去看文档。
   教训：唯一匹配的场景必须断言文档，空列表本身不证明任何事。
   修法：`LuaPsiVisibleLeaves.atOffset`（光标在空白上时取它前面的可见叶子），是否在字符串内仍由
   内容区间判断，已闭合的字符串不受影响。同一条规则用到 Ctrl+P 上，顺带暴露并修掉三处：未闭合参数
   列表的行尾、光标在函数名上时提示在第一次更新就被移除、嵌套调用的名字被算给外层调用。
3. **回调里未闭合的实例调用没有补全**。在 `on_load(function (target)` 里输入 `target:set("ki` 时，
   ANTLR 的错误恢复把参数列表挂到了 `on_load(...)` 上（`functioncall` 允许任意 `prefixexp` 做 `:` 的
   接收者），`target:set(` 不再是独立的调用节点。修法：参数上下文以光标字符串所在的**参数列表**为
   锚点，调用形态从该列表前面的 token 读出，不再依赖调用节点。

### 11.4 验证

| 层面 | 证据 |
|---|---|
| 真实 IDE | 11.2 的 11 行，逐项截图；插入结果以磁盘文件复核 |
| 单元 | 三个缺陷各自的用例先红后绿；Ctrl+P 的更新上下文改为记录 `removeHint`，否则"提示被移除"在平台 Mock 上不可见 |
| 全量 | clean 构建，2316 tests，0 failures，0 skipped |

### 11.5 遗留与观察

1. `includes {"a"}`（表直传）：xmake 接受这种写法（实测 `xmake show -l targets` 能列出子文件里的
   target），但插件的 include 解析按"参数序号 + 子路径"建模，不跟随它；影响 `includes` 的导航与
   声明名收集。原有缺口，本轮未动。
2. 经 Find Action 触发 Quick Documentation 时平台抛 `Access from EDT is not allowed`，栈里没有
   插件的帧；Ctrl+Q 正常。
3. 每次 `xmake.lua` 落盘变更都会触发一次 compile_commands 同步与一次运行时 dump（约 1.5 秒）。
   在 `lang` 目录之外，本轮未动。
4. 沙箱 IDE 每次启动报 `OCCompilerKind.getId() is not implemented`，来自 clion 模块注册的编译器
   种类。在 `lang` 目录之外，本轮未动。
5. 本机输入法截获 Ctrl+Space，自动化经 Find Action 触发补全。
6. IDE 级检查（Inspect Code）没有完成。无头 inspect 在沙箱 IDE 的内部模式下保存结果时，因若干
   内置检查缺描述文件而中断，没有产出报告。它的日志暴露了插件的同类问题，已修：`XMakeUnresolvedSymbol`
   的描述文件按类名命名，而 IDE 按 shortName 查找；已改名，并加了一条 plugin.xml 边界测试。
7. 在带插件的 IDE 里打开一个非 xmake 工程时观察到：插件写入了 `XMakeBuildProfiles` 的 Default
   配置，并弹出 "Compile commands were not updated: The XMake configuration for profile
   'Default' is invalid"。在 `lang` 目录之外，本轮未动。
8. 强制全量重编译后，本分支改动过的文件有编译警告：主代码 6 条（icons 1、clion 模块 5），测试代码
   27 条（平台 API 弃用，`lang` 下 10 个文件）。`lang` 主代码 0 条。未处理。

---

## 十二、对照 Kotlin 补全原理的审视与对齐（2026-11-24）

前一节之后用户提出：不能凭想法打补丁，要看 Kotlin 怎么做 scope 函数与 DSL 的补全，把体验做到同一水平。本节先弄清原理，再判断整体方案，再动手。

### 12.1 Kotlin 插件怎么做（本机实证）

本机 CLion 2026.3 没有 Kotlin 插件；下列事实取自同机安装的 IntelliJ IDEA 2026.3 的 Kotlin 插件，标注了验证级别。

| 事实 | 级别 | 出处 |
|---|---|---|
| 注册：`KotlinCompletionContributor` 排在最前，另有置信度 4 个、`lookup.charFilter` 1 个 | 文本级 | `kotlin-plugin.jar!/META-INF/plugin.xml` |
| 补全按"光标位置的种类"分派：`K2CompletionContributor<P : KotlinRawPositionContext>`，子类有 Callable、Classifier、NamedArgument、Keyword、Package、SuperMember 等 | 语义级（字节码） | `impl-k2` 模块 |
| 相关度是一张排序器表，期望类型排在统计与前缀之前：`weighBefore("stats", [TrailingLambdaParameterName, CompletionContributorGroup, PreferNamedArgumentCompletion, ExpectedType, Deprecated, Priority, ...])` | 语义级 | `Weighers.applyWeighers` |
| 期望类型的档位：`MATCHES_PREFERRED, MATCHES, MATCHES_WITHOUT_NULLABILITY, MATCHES_IGNORING_TYPE_ARGUMENTS, NON_TYPABLE, NOT_MATCHES` | 语义级 | `ExpectedTypeWeigher$MatchesExpectedType` |
| 命名参数：收集未传的参数，渲染成 `name =`，带类型尾注；命名参数的排序权重在期望类型之前 | 文本级（源码） | `K2NamedArgumentCompletionContributor` 等 |
| DSL 接收者是分析层的一等概念：`KaScopeContext(implicitValues, scopes, possibleSmartCasts)`，补全代码只按种类取成员 | 语义级 | 分析 API |
| 字符规则：空格、`!`、`(`、`,`、`.`、`=`、`{` 在弹窗里会"选中并结束"（字符串里除外）；`{` 用于尾随 lambda | 语义级 | `KotlinCompletionCharFilter` |
| 字符串模板里允许自动弹出：注册一个排在 `SkipAutopopupInStrings` 前面的置信度，回答 NO | 语义级 | `EnableAutopopupInStringTemplate` |

平台一侧（CLion 2026.3 的字节码）：`SkipAutopopupInStrings` 是 Java、Kotlin 各自按语言注册的，不是全局；键入 `(` 或 `,` 时平台自动弹参数提示（`TypedAutoPopupImpl`）；置信度逐个询问，第一个不是 UNSURE 的回答生效；弹窗有焦点时才把"选中并结束"的答复当真（`LookupTypedHandler`）。

### 12.2 对现有方案的判断

骨架是对的，参数这一层是错的。

| 部分 | 判断 | 依据 |
|---|---|---|
| 运行时导出当主干（有什么 API、在哪个 scope 合法、参数形状） | 正解 | §十 |
| scope 按"位置所在的域状态"过滤 | 正解，对应 Kotlin 的隐式接收者栈 | `ApiLookupView` |
| 取值来自文档快照 | 错：文档与 xmake 自带的检查器在 9 项里有 6 项不一致 | §12.3 |
| 取值的来源写在 Kotlin 代码的手写表里 | 错：手写表漏了 `vectorexts`，自己不知道 | 校验测试 `testEveryPropertyXmakeChecksForItsValuesCompletesAsAnEnumeration` |
| 参数只能在字符串里补全 | 错：用户必须先打引号 | 真实 IDE 基线 |
| API 条目没有参数名尾注 | 错：`withTailText` 的返回值被丢弃 | `XMakeLookupElementFactory` |
| 敲 `(` 不选中 API、选中后不出参数提示 | 缺：没有字符过滤器，插入器是平台通用的 | 真实 IDE 基线 |

### 12.3 三个问题

**xmake 文档是怎么来的，拿什么对比。** 文档在另一个仓库 `xmake-io/xmake-docs`，手写 Markdown，作者在代码合入后分批补：抽样的 4 次改动里 3 次晚 5 到 78 天，1 次至今没写。文档自述"实现与示例不一致时以源码为准"。xmake 没有官方的 LuaLS 存根生成器（`xmake luals` 不存在）。

更可靠的事实源是 xmake 自带的 API 检查器（`modules/private/check/checkers/api/`，就是 `xmake check api` 背后的代码）：30 个检查器里 10 个是取值表，另有路径、编译器标志、版本号等检查函数。本机实测：

| 属性 | xmake 检查器 | 文档快照 |
|---|---|---|
| kind、warnings、optimize | 一致 | 一致 |
| languages | 54 | 41（缺 `c++17` 这类写法与 `cxx26` 等新标准） |
| strip、exceptions、fpmodels | 各多出 `none` 等 | 缺 |
| encodings | 6 | 2，还多一个 xmake 拒绝的 `gb2312` |
| symbols | 4，另有 2 个仅 Windows 加 cl 合法 | 解析错位 |

**参数补全怎么做。** 与 Kotlin 同一条路：解析调用，找到光标所在的参数，得到它的类型，再为这个类型收集候选并排序。文档只留给人读的描述；取值由 xmake 自己裁决。取值表之外的类型：路径、对声明的引用（target 等）、策略名，仍按 §十一 的来源。

**类型信息怎么处理。** 现有类型系统没有值类型，`ApiModel` 没有参数表，这是"逐个 API 打补丁"的根。本轮没有重做类型系统，只把最要紧的两处接对：取值的来源，和参数位置的识别（`ArgumentTokenAtCaret`：字符串内容、裸名字、空的参数位）。带类型参数表的模型是下一步。

### 12.4 本轮落地

1. **取值来自 xmake 自己的检查器**（`cf639dfa`）。导出脚本新增 `api_value_checks`：检查器源码里的每个字符串都是候选，逐个交给检查器裁决；全部接受的检查器不是取值表，不产出。校验测试对照真实导出：kind 7、languages 54、symbols 另有 `edit`、`embed`，并固定了"文档列了但 xmake 拒绝"的清单。
2. **不带引号的参数位直接补全**（`09b66b5b`）。`set_kind(bin` 的候选是 `"binary"`，排在最前；变量与函数名照常出现。
3. **API 条目带参数名尾注**（`c653d823`）。`withTailText` 的返回值此前被丢弃，尾注从未显示；现在只显示参数列表，`set_languages (languages)`。
4. **`(` 选中 API**（`5fe0bc8b`）。新增 `XMakeCompletionCharFilter`，对函数与回调条目答复"选中并结束"；插入器把这个 `(` 当作左括号，不再多出一对。
5. **选中后弹参数提示**（`ac04fce7`）。`set_lan` 回车得 `set_languages()`，光标在括号内，上方出现 `languages`。

| 验证 | 结果 |
|---|---|
| 真实 IDE | `set_languages("c++1` 弹出 `c++1z`、`c++11`、`c++14`、`c++17`；`set_encodings("s` 弹出 `source:gb2312`、`source:utf-8`；`add_vectorexts("av` 弹出 `avx`、`avx2`、`avx512`；`set_kind(bin` 首项 `"binary"`，回车得 `set_kind("binary")`；`set_lan` 弹出 `set_languages (languages)`，回车后出现参数提示 `languages` |
| 单元 | 每一项先红后绿；撤掉补全器的改动，5 个取值测试变红 |
| 全量 | clean 构建，2340 tests，0 failures |

未能验证：真实键入 `(` 选中 API 的完整路径。探针证实过滤器被调用并答复"选中"（运行时级），但自动化发键时弹窗没有焦点，平台因此改走"取消并照常键入"；单元测试覆盖了有焦点时的插入结果。

### 12.5 下一步

1. 弹窗条目的文档预览：注册 `lookupElementTargetProvider`，复用悬停文档的构造。
2. 带类型参数表的 API 模型：取值、引用、路径、回调统一成类型，补全按类型分派，取代手写语义表。
3. 选项表的键名补全（`add_files("x", {defines = ...})`），对应 Kotlin 的命名参数。
4. `add_deps("x")` 这类字符串可跳转。
5. 按期望类型与已用取值排序（Kotlin 的 `ExpectedTypeWeigher`）。

## 十三、作用域按调用处、带类型的参数表与文档页（2026-11-24）

§十二 之后用户要求两件事：把"作用域/接收者"机制按最正确的方式做完整；少直接操作沙箱 IDE 的界面，能在测试夹具里验证的都在夹具里验证。本节记录此后的 23 个代码提交。除 13.10 表里注明的一处外，本轮的验证全部在夹具里完成，级别逐项标出。

### 13.1 xmake 解释器的事实

作用域是 xmake 自己的概念，先读它的解释器（本机 v3.1.2）。

| 事实 | 出处 |
|---|---|
| 名字查找先问当前作用域，再退到根：`_api_within_scope(current_kind or _ROOTSCOPE, key)`，然后 `_ROOTAPIS[key]` | `core/base/interpreter.lua:725-747` |
| `api_register_scope` 进入时记下作用域种类；函数体执行完回到根，不回到外层作用域 | `interpreter.lua:1066-1165` |
| 同一个入口既接受函数体也接受字典体；字典的每个键按 `set_x`、`add_x`、`on_x`、`x` 找作用域 API，找不到就报 `unknown <键> for <作用域>("<名字>")` | `interpreter.lua:1133` |
| 根作用域的种类是 `target` | `core/project/project.lua:863` |
| 根生成的 API 在作用域里调用会抛 `cannot be called in X(), please move it to the root scope!` | `interpreter.lua:293-295` |
| `includes` 强制回到根作用域 | `interpreter.lua:1929-1932` |
| `api_define` 把 `on_`、`before_`、`after_` 前缀的 API 注册为脚本 | `interpreter.lua` 的 `api_define` |
| 实例方法 `_instance:set(name, ...)`：第一个参数是属性名，后面是值 | `core/project/target.lua:725` |

所以 xmake 的作用域由调用处决定，是动态的；Kotlin 的接收者由词法位置决定。插件如果按"函数写在哪"判断它里面的 API 合不合法，在"函数在别处定义、在作用域里调用"这种常见写法上就会报假错。

### 13.2 函数按调用处定域

`5af2e7b2`。`XMakePsiDomainInterpreter` 给每个既不是作用域回调也不是脚本回调的函数体记一条区域，再按不动点求它的调用者：

- 被直接调用：取调用处的作用域；
- 作为第 2 个实参传给作用域入口（`target("x", helper)`）：取该作用域；
- 传给脚本注册（`on_load(helper)`）：脚本域；
- 调用者未知，或都不是：不报作用域错误，补全退回词法位置。

`044c1d4e` 把结果与解释器对照。探针脚本 `src/test/resources/scripts/xmake-api-scope-probe.lua` 在真实的 `xmake l` 里逐个作用域调用全部 API，记下被拒绝的名字，结果存为 `xmake_api_scope_visibility_v3_1_2.json`。测试断言两件事：每个作用域里"插件提供的"减去"xmake 接受的"为空；根专属 API 的清单等于解释器的拒绝清单。根作用域 253 个名字。

`eedd2be5` 把补全的作用域统一为"光标所在文件、光标所在位置"的域状态，去掉了"更具体的域优先"这条取舍。

### 13.3 作用域体的字典形式

`de95279c`、`3b542405`。`target("demo", {kind = "binary"})` 这种写法此前既没有补全也没有诊断。现在：

- 键位补全给出该作用域的 API（`set_showmenu` 给出 `showmenu`）。`set_x` 与 `add_x` 并存时只给一次，按 xmake 的尝试顺序 `set_`、`add_`、`on_`。已经写过的键不再出现，选中后补 ` = `。
- 值位按这个键代表的 API 补全：`{kind = "s` 给出 `static`、`shared`。
- 没有 API 应答的键报错，消息与 xmake 的一致：`unknown <键> for option("fast")`。运行时目录为空时不报，避免离线时误报。

### 13.4 参数的读取与显示

| 提交 | 做了什么 |
|---|---|
| `4bfd3002` | 一个调用的参数只在 `XMakeCallParameters` 读一次；`target:set("kind", v)` 按 `set_kind` 读；Ctrl+P 的参数提示用它 |
| `5f1aeff2` | 参数名内嵌标注：`set_kind(kind: "binary")`。回调与已经写成参数名的实参不标 |
| `0c99bd97` | 键入 `.` 或 `:` 后自动弹出成员补全（`AutoPopupController.autoPopupMemberLookup`） |
| `87a8d882` | 补全弹窗里选中条目时显示该 API 的文档（平台的 `lookupElementTargetProvider`） |

### 13.5 带类型的参数表

**快照**（`400d0a6e`）。`tools/xmake-docs-snapshot` 从 xmake-docs（修订 `974a1c1e`）读每个 API 的原型与参数表。快照里的条目带上：参数的名字、类型、说明，回调型参数的回调参数名；尾表的键及其类型与说明；`###` 标题的摘要；返回类型。共 243 个条目，其中 216 个带类型参数，175 个带摘要，61 个带选项键（共 183 个键，137 个是布尔），1 个带返回类型。

生成器的语法是封闭的：读不懂的原型文本让运行失败并点名。三张合成页面各验证了一个停机分支（无类型的实参、无类型的选项、没有尖括号的返回类型）。两处记法按 xmake-docs 的约定处理：`$flags` 表示"其余任意键都是选项"，不是键；`{$flags}` 是一张选项表，记为 `table`。从 HEAD 的事实库和从工作区的事实库各生成一遍，输出逐字节相同。

**签名**（`de7f6075`）。补全尾注、参数提示、文档页共用同一份带类型的签名：`set_kind(kind: string)`。脚本类 API 显示它真正接收的东西，`on_load(script: function (target))`；此前显示成 `on_load(target)`。

**实例调用**（`86f8e9b4`）。`target:set("kind", "static")` 的参数表是 `name, kind: string`。此前只列 `kind`，光标落在值上时没有高亮。

**作用域专属条目**（`9e44782c`）。快照里有 77 个条目带作用域前缀（`toolchain.on_load`、`package.add_configs` 等），其中 21 个名字同时有不带前缀的条目。查找一律按裸名，于是这 21 个永远读不到作用域专属的那一条：`toolchain.on_load` 的签名、参数提示、文档页显示的都是 target 的。现在先找 `<作用域>.<名字>`，再退到裸名。

**按期望类型排序**（`8411820a`）。参数或选项的类型是 `boolean` 时，通用候选里的 `true`、`false` 排到最前，例如 `set_showmenu(` 与 `add_requires("x", {optional = `。在字符串里不补全布尔。

### 13.6 文档页

`67021b27`。悬停与弹窗的文档页从一行签名扩成：定义块、摘要、参数表（名字、类型、说明、文档列出的取值）、选项表、返回类型。HTML 由 `XMakeApiDocumentationHtml` 生成，逐字断言。布局沿用平台自己的约定：`.definition` 配 `<pre>`、`.sections` 表，这两个选择器取自 2026.3 分发包里 `QuickDocHighlightingHelper` 与 `DocumentationHtmlUtil` 的类常量。说明文字里的 Markdown 记法只有两种（反引号代码、`[文字](#锚点)` 链接），链接显示为文字。全部文字经平台的 `XmlStringUtil.escapeString` 转义。

### 13.7 尾表的键补全，以及途中修掉的两个缺陷

`0e24a16d`。`add_requires("tbox", {opt` 给出 `optional` 等键，`add_files("x", {def` 给出 `defines` 等，按调用所在的作用域读条目。做这一项时，测试暴露出两个既有缺陷：

1. **键值表的槽位被当成调用的实参**（`1a5fb17f`）。只要调用本身的那个实参位置带有语义，光标落在尾表的键上也会被算成实参：`set_warnings("all", {p` 出告警级别，`{public = ` 这个布尔值位也出告警级别。现在，已经有 `key = value` 字段的表是键值表，它的槽位是键；字段的键与值属于该字段。
2. **被局部变量遮蔽的调用被当成声明**（`deb1ca5b`）。`local target = function () end` 之后的 `target("x")` 不再被算作工程声明的 target。

尾表里还没有字段时，空槽位有两种读法（选项键，或外层实参数组形式的值），所以两种都给：`set_warnings("all", {p` 同时出 `public`、`private` 与 `pedantic`。字符串里只给值，有了字段之后只给键。

`1dd1b50a` 把"表的 `key = value` 字段、光标在键位还是值位、表是调用的第几个实参"从 `ScopeTable` 里提出来成为 `TableFields`，作用域表与尾表共用。

### 13.8 声明类名字可跳转

`ede7477a`。`add_deps("core")` 的字符串是一个引用，跳到声明它的 `target("core")`。

- 哪些参数指向声明，只有一张表（`XMakeDeclaredNames.entryKeywordOf`），补全与跳转共用：`add_deps` 指向当前作用域声明的那种实体（根上是 target），`add_options` 与 `set_options` 指向 option，`add_rules` 与 `set_rules` 指向 rule，`add_packages`、`add_requires`、`add_requireconfs` 指向 package。差分测试确认这 8 个 API 都在运行时目录里。
- 补全随之变化：在 option 作用域里，`add_deps("f` 给出 option 的名字，此前给出 target 的名字。
- 未声明的名字是未解析的软引用。被遮蔽的调用、脚本回调里的调用、不指向声明的参数（`set_kind("binary")`）没有引用。
- 声明在被 `includes` 的文件里时，跳到那个文件。
- `e0f28746` 把"工程声明了什么"从补全包移到引用包。它本来就依赖 include 的解析，而补全与跳转都是它的消费者；移完之后引用包不依赖补全包，补全包依赖引用包，没有环。

### 13.9 §12.5 的去向

| §12.5 | 去向 |
|---|---|
| 1 弹窗条目的文档预览 | 完成：`87a8d882`；文档页在 `67021b27` 扩成完整的一页 |
| 2 带类型参数表的 API 模型，取代手写语义表 | 部分：带类型的参数表有了（13.5），签名、文档页、布尔位由它驱动。取值仍按 §12.3 来自 xmake 自己的检查器；平台、架构、工具链等词表与路径仍由手写语义表给出，没有被取代 |
| 3 选项表的键名补全 | 完成：`0e24a16d` |
| 4 `add_deps("x")` 可跳转 | 完成：`ede7477a` |
| 5 按期望类型与已用取值排序 | 部分：期望类型只做了布尔（`8411820a`）；"已用取值"的排序没有做 |

### 13.10 验证

| 项 | 级别 | 证据 |
|---|---|---|
| 作用域定址 | 运行时级 | 真实 xmake 3.1.2 与沙箱 IDE 各实测一次，在用户要求少用界面操作之前；`XMakeDiagnosticAnnotatorTest` 新增 10 条，`ApiContextualAvailabilityTest` 新增 3 条 |
| 与解释器的差分 | 运行时级 | `XMakeScopeVisibilityRegistryTest`：逐作用域差集为空，根 253 个名字 |
| 快照生成器 | 运行时级 | 两个事实库的输出逐字节相同；三张合成页面各自停机并点名 |
| 平台约定（文档页的 class、自动弹成员、参数提示） | 语义级 | 2026.3 分发包的 `javap` 与类常量池 |
| 布尔位与选项键的补全 | 运行时级，夹具内的真实补全 | 弹窗顺序断言 `items.take(2)`，插入结果的文档文本 |
| 文档页 | 语义级 | `XMakeApiDocumentationHtmlTest` 10 条逐字断言；视觉效果没有做人眼验证 |
| 引用 | 运行时级，夹具内的 PSI | `XMakeDeclaredNameReferenceTest` 9 条 |
| 包的依赖方向 | 文本级 | `git grep`：引用包没有对补全包的导入 |
| 每一项 | 先红后绿 | 见各提交对应的测试 |
| 全量 | clean 构建 | 2440 tests，0 failures |

### 13.11 遗留

1. 手写语义表没有被取代（见 13.9 第 2 项）。带类型的参数表只让布尔位有了类型驱动的候选；`string`、`array`、`table`、`function` 类型的参数没有。
2. "已用取值"的排序没有做。
3. 文档页与弹窗文档的视觉效果没有人眼验证。平台的弹窗文档自动显示开关在全新的沙箱里是关的，本轮按用户要求没有操作界面。
4. IDE 的 lint 没有跑：本轮 IDE 的 MCP 服务没有连上。改动过的文件里的导入由人工核对，顺手删了一个 HEAD 就有的死导入。
5. 尾表的未知键不报错。选项键的事实来源是文档，可能与 xmake 不一致；在 xmake 源码里确认了读取位置的只有 `system`、`private`、`configs`、`sourcekind` 四个。
6. 实例形式的尾表（`target:add("files", "x", {...})`）不补全选项键。
7. 引用只在描述域与配置域里建立，按词法位置判断：在别处定义、被作用域调用的辅助函数里，`add_deps("x")` 没有引用。
8. 声明所在的被 include 文件不是 xmake 文件类型时，引用落到该文件里名字所在的位置；IDE 把该文件读成一整块文本时，落到文件本身。
9. 重命名不支持（`add_deps("x")` 与 `target("x")` 一起改）。
10. lang 测试的 27 条弃用警告没有处理。
11. 分支没有推送。

## 十四、取值的事实源、实例形式、重命名与已用取值排序（2026-11-25）

§十三 之后用户要求把 §13.11 里没做完的做完。本节记录此后的 20 个代码提交。验证在夹具、编译器和分发包的字节码里完成，级别逐项标出；没有做到的写在 14.10。

### 14.1 §13.11 的去向

| §13.11 | 去向 |
|---|---|
| 1 手写语义表没有被取代 | 部分：手写表里 11 行取值删了 10 行，取值改由 xmake 自己的检查器和文档取值给出（14.2，`4bbf6cce`、`3f5a7418`）。"哪个参数是哪一类名字"的对应表还在，原因见 14.2 |
| 2 "已用取值"的排序没有做 | 完成：`22020244`、`a61a7b22`（14.4） |
| 3 文档页与弹窗文档的视觉效果没有人眼验证 | 未做（14.10） |
| 4 IDE 的 lint 没有跑 | 完成：IDEA 里整工程检查的分组读到（1,594 条警告）；逐条细目改用命令行的无头检查补上，整工程 824 条，本轮 41 个文件里的 72 条逐条读过，该修的修了；整棵树的存量列在 14.7。文本核对导入共删 7 个死导入（`828f6329`、`67e474a6`、`43ee221f`），IDE 又查出从本包导入的 3 处（`b1e8f3d0`），剩 1 个被边界测试钉住（14.7、14.10） |
| 5 尾表的未知键不报错 | 不做：xmake 把尾表原样保存，不校验键，报错会报出合法的键（14.6） |
| 6 实例形式的尾表不补全选项键 | 完成：`e2e244c9`（14.3） |
| 7 辅助函数里的引用没有 | 同文件里已经可用，补了测试（`312df829`）。辅助函数在被 include 的文件里时仍按根作用域读（14.10） |
| 8 声明所在的被 include 文件不是 xmake 文件类型 | 导航已有测试（`XMakeDeclaredNameReferenceTest`）；重命名不碰这类文件（14.5） |
| 9 重命名不支持 | 完成：`9497338b`、`99fca14d`（14.3） |
| 10 lang 测试的弃用警告 | 测得 35 条，清掉 31 条，剩 4 条：`9811998e`。终态 clean 构建又报出 3 条同类的（本分支自己引入的弃用调用），一并修掉：`303275e4`（14.8） |
| 11 分支没有推送 | 由用户决定 |

### 14.2 取值的事实源

`set_kind`、`set_languages` 这类取值的来源改成三段，写在 `XMakeCompletionProvider` 的取值分支里：

1. xmake 自己的检查器。运行时的检查器快照里有这个属性的值集时，用它的值（`XMakeArgumentCatalog.Surface.checkedValues`，按作用域取，作用域没有检查器时取各作用域的并集）。3.1.2 里检查器覆盖的 target 属性：asflags、cflags、configfiles、cxflags、cxxflags、encodings、exceptions、files、fpmodels、frameworkdirs、headerfiles、includedirs、installfiles、kind、languages、ldflags、license、linkdirs、optimize、packages、shflags、strip、symbols、toolset、vectorexts、version、warnings；package：kind、versionfiles。
2. xmake-docs 为参数列出的取值（`XMakeApiSignatures.documentedValues`，先找自己的条目，再找 `set_` 与 `add_` 的条目，所以 `add_languages` 与 `set_languages` 共用一份，`3f5a7418`）。文档里列了取值的条目只有 11 个：set_encodings、set_exceptions、set_fpmodels、set_kind、set_languages、set_optimize、set_runtimes、set_strip、set_symbols、set_toolset、set_warnings。
3. 两处都没有时不给取值。

带类型的参数表（13.5）在这里多出两个事实：`takesTheRest`（参数名以 `...` 结尾，或类型含 `array`）和 `isCallback`（类型以 `function` 开头）。

手写表留下两类行。`warnings` 保留取值行，因为 xmake 接受多个警告级别（`modules/core/tools/cl.lua` 的 `nf_warnings` 按级别建集合），而文档把它写成 `string`，带类型的参数表会读不出它的取值。平台、架构、模式、工具链等对应行也保留：取值本身来自运行时记录的枚举（`XMakeValueEnumerations`），手写的只是"这个参数是这一类名字"，文档把这些参数都写成 string，检查器也不覆盖它们，没有事实可以取代这张对应表。

证据：`ArgumentSemanticRegistryTest` 对 3.1.2 检查器覆盖的每个属性与文档列出取值的每个条目做了差分；`XMakeArgumentValueCompletionTest` 新增 5 条。

### 14.3 期望类型、实例形式与重命名

回调排前（`91ec95f8`）。参数或选项的类型是回调时，`function` 排在候选最前，`XMakeArgumentValueCompletionTest` 新增 4 条。途中发现并修掉一个回归：回调体里的代码被读成回调这个实参，`argumentPositionAt` 现在在记号与实参表之间隔着 `LuaFunctionBody` 时返回 null。

数组参数的参数提示（`2dcb786d`）。`set_languages("c11", "c++17")` 的第二个实参原来丢失高亮，`updateParameterInfo` 改为按 `parameterAt` 归到接收余下实参的那个参数。

实例形式的尾表（`e2e244c9`）。`target:add("files", "x", {...})` 现在补全选项键与选项值。途中的事实：回调里一个没写完的实例调用（`{public = ` 之后换行）被语法分析器重新挂成 `functioncall <on_load(...) : add(...)>`，含着尾表的实参表才是可靠的锚点，`TableFields.callArgument()` 改为按含着表的 `LuaArgs` 定位。

重命名（`9497338b`、`99fca14d`）。`target("core")` 与每一处指向它的 `add_deps("core")` 一起改，引号与长括号原样保留。做法贴着平台的约定，以下五条是 2026.3 分发包的字节码事实（`javap`，语义级）：

1. `TargetElementUtilBase.getNamedElement` 从光标处的叶子往上逐个问 `PomDeclarationSearcher`；交出去的 target 不是 `PsiElement` 时，平台把它包成 `PomTargetPsiElementImpl`；实现了 `PsiDeclaredTarget` 的 target 只在光标落在它的名字范围里时才算数。
2. `PomTargetPsiElementImpl.isWritable()` 只对 `PomRenameableTarget` 为真。不满足时 `RenameProcessor.preprocessUsages` 末尾的 `PsiElementRenameHandler.canRename` 以 "This element cannot be renamed" 拒绝。第一版自定义的 target 就倒在这里，夹具的直通路径与真实动作路径都能复现。
3. 平台自带的 `ManipulatableTarget` 就是这件事的实现：名字范围取元素操纵器的值范围，可写性取元素的，改名走操纵器。
4. `PsiTarget` 是带导航元素的 `PomTarget`，不是 `PsiElement`，它的 `getParent()` 为 null，所以 `PsiTreeUtil.getParentOfType` 从包装元素看不到声明字符串，处理器要拆开 `PomTargetPsiElement.target`。
5. 平台的默认处理器认领一切元素；只靠加入顺序排不了弹窗（第一次尝试顺序纹丝不动），要排前的候选得给更高的优先级。

落地的四个部件：

- `LuaStringManipulator`（`lang.elementManipulator`）。字符串的值是能原样读回的内容：不带反斜杠的短字符串，或闭合的长括号。只替换整个内容；含着所在字符串的引号、反斜杠或换行的内容被拒绝；`getRangeInElement` 不抛异常，需要转义的字符串与没闭合的字符串的值范围为空。
- `XMakeDeclaredNameDeclarationSearcher`（`pom.declarationSearcher`）。`target`、`option`、`rule`、`package` 调用的第一个字符串，且内容不需要转义。
- `XMakeDeclaredNameRenameProcessor`（`renamePsiElementProcessor`）。认领声明字符串或平台的 target；引用取自工程描述文件里 IDE 按 xmake 读的那些；新名字与同一种类的已有声明重名时，在改动之前作为冲突报告；新名字写不进每一处字符串（声明加各处引用）时，在改动之前拒绝。
- 测试 DSL 的 `renameAtCaret` 改走 Rename 动作本身（`renameElementAtCaretUsingHandler`），它先检查光标处的元素能不能改名，再交给重构。

`XMakeDeclaredNameRenameTest` 10 条，全部走真实动作路径：从声明处改名、同文件与被 include 的 `xmake.lua` 里的引用都改；从引用处改名；从根文件的引用改到被 include 文件里的声明；同名 option 不动；单引号与长括号保留；改成已声明的名字报冲突；IDE 不按 xmake 读的文件里的名字不动；带引号的名字在任何改动之前被拒绝；需要转义的名字不可改名。

### 14.4 已用取值排序

`22020244`。取值补全里，工程已经为同一个 API 的同一个参数写过的值排在最前（给它显式更高的弹窗优先级）。来源是 `XMakeArgumentCatalog.usedValues`：遍历工程的描述文件，找出调用同一个 API 的调用（普通形式与实例形式都算），取该序号上的字符串实参；参数接收余下实参时（`set_languages("cxx17", "c99")`），从该序号起的每个字符串都算。声明类名字、路径、模块不参与，它们的候选本来就是工程自己的内容。`XMakeArgumentValueCompletionTest` 新增 4 条，含"另一个参数写过的值不排前"的对照。

### 14.5 按需解析的副本

14.3 的重命名只改 IDE 按 xmake 读的文件。IDE 不按 xmake 读的被 include `.lua` 文件由 `XMakeDeclaredNames.visitDescriptionFiles` 按需解析成副本，副本建在 `LightVirtualFile` 上。按字节码，`LightVirtualFileBase.getParent()` 恒为 null、`getPath()` 是 `/<name>`，而 include 的解析要求当前文件的目录有效，所以副本里的 `includes` 解析不了，副本里的名字也解析不到别的文件里的声明。这一段是读代码得出的，没有单独实测；夹具里实测到的只有它的后果一。后果两条：经过普通 `.lua` 文件的 include 链在这里断开；这类文件里的引用既不参与重命名，也报不出来。两条都是既有行为，本轮没有改。

### 14.6 尾表的未知键为什么不报

xmake v3.1.2+HEAD.5d21e9daf，`core/base/scopeinfo.lua` 的 `_instance:_api_set_values`：最后一个参数是字典时取作 `extra_config`，随后 "save extra config" 把它原样挂到 `__extra_<name>` 下每个值上，不看键是什么。同样的保存共十处（140、181、214、250、286、323、348、372、411、451 行）。读取方按名字取（`target.lua` 里 `self:extraconf("files", sourcefile, "sourcekind")`），工程自己的规则也可以取自己的键。所以"未知键"在 xmake 里不是错误，报出来就是误报。

### 14.7 IDE lint

在用户的 IDEA Ultimate 里对整个工程跑了 Inspect Code（Project Default 档案，含测试源）：1,594 条警告。缩小的截图里能辨认的分组有 HTML 2、JSON 2、Java languages 19、Kotlin 9，另有拼写检查一组，其余分组没有读到。逐条细目没有读到：结果窗口在 3440×1380 的窗口里只有约 160 像素高，截图被缩到 1280 像素宽，随后输入层以 "independent surface requires association" 拒绝了后续动作，按规程停手。

改做的核对：主源码的编译器警告共 9 条，落在本轮改过的文件里的 1 条是 `TableFields` 私有构造器的 data class（本轮之前就有，未动）；对 34 个改过的文件做了文本级的导入核对（标识符在文件里除 import 外没有出现），删掉 4 个死导入，都在本轮之前的提交里。

随后把同一类核对扩到本轮没改过的文件（文本级：导入的简单名在文件里除 import 行外不再出现）。lang 主源的 476 个文件扫出 3 处：`XMakeMemberCallResolver.kt` 与 `QualifiedApiSelectorResolution.kt` 的 `XMakeApi` 删了（`67e474a6`，守卫、边界与相关测试 403 条通过）；`LocalModuleExportsAssembler.kt` 的 `ModuleExportSurface` 没有删，因为 `LocalModuleExportsAssemblerBoundaryTest` 断言的正是这个文件的整张导入表，删它要同时改这条断言，留给用户决定。再扫整个主源码的 612 个文件，lang 之外只剩 `project/profile/XMakeBuildProfileXml.kt` 的 `logger`，没有测试钉它，删了（`43ee221f`；主源码编译通过，边界与守卫测试 404 条通过）。测试树里没有任何测试文件提到 build profile 的持久化（`XMakeBuildProfileXml`、`XMakeBuildProfileManager`），这是本轮之前就有的状态。

逐条细目最后改用命令行补上：把提交导出到临时目录，用 IDEA Ultimate 自带的 `inspect.bat` 以默认档案跑一遍，IDE 的配置、系统、插件、日志目录都指到临时目录，不碰打开着的那个 IDEA。

第一次（`303275e4`）整工程 824 条：警告 590、弱警告 116、语法 77、文风建议 38、错误 3，Kotlin 文件里 638 条。本轮改过的 41 个文件里 72 条，逐条读过，分三类：

- 修了，5 个提交（`c90e3d62`、`61cb2e1a`、`b1e8f3d0`、`91c4138d`、`bc3bbbea`）：从本包导入的 import 3 处，这一种文本扫描查不到，因为名字在文件里确实被用到；没有任何调用方的 `ArgumentSemanticRegistry.isPropertyApi`；`XMakeDeclaredNames.declared` 没用到的 `project` 参数；两处 KDoc 断链，`[token]` 与 `[args]` 指向的是另一个函数的参数；两处措辞；测试替身上 `@Deprecated` 缺的 `replaceWith`，以及对"计划移除"那一个覆盖的抑制；`PsiDomainFileModelIncludeSelectionTest` 里一个被忽略的参数。
- 不修：弱警告（属性访问写法、可转成 Sequence、多美元字符串等），以及语法检查对反引号里代码的误报，比如注释里的 `(`。
- 误报：`IdeScenarioDsl` 里 11 条"参数 `assertions` 未使用"，每一处的函数体下一行就调用了它。

抑制那一条走过一次弯路：`@Suppress` 认的是检查的 ID，`MarkedForRemovalInspection.getID()` 返回的是 `removal`（字节码），短名 `MarkedForRemoval` 不起作用；换成 `removal` 后对 `ide/typing` 目录做定向检查，该文件只剩 3 条 `UnstableApiUsage`（替身实现的是平台标为内部的抽象类）。

修后用全新的目录再跑一遍（`56305930`）：整工程 809 条，本轮文件 57 条，上面修掉的不再出现。中间复跑过一次，沿用了原来的目录，报告的是缓存的旧结果（副本里已经没有 `isPropertyApi`，报告里仍在原行号上），所以换成新目录重跑：这个工具会复用上一次的结果。

整棵树还剩的，按类（`56305930` 那一次）：

| 检查 | 条数 | 在哪 |
|---|---|---|
| KotlinUnusedImport | 136 | 50 个文件，其中 123 处是从本包导入；lang 主源 74、lang 测试 61、其余 1。含 14.10 那个被钉住的 `ModuleExportSurface` |
| UnstableApiUsage | 97 | 平台标为内部或实验的 API：clion 模块 56、lang 主源 28、测试 13；其中 1 条是错误级（`XMakeWorkspace.kt:538`，计划移除，编译器也报） |
| unused（未用的参数） | 62 | lang 之外的主源 31、lang 主源 15、测试 16（含上面 11 条误报） |
| UnusedSymbol | 36 | lang 主源 16、lang 之外的主源 3、测试 17（多数是 DSL 里没人调用的断言助手） |
| KDocUnresolvedReference | 6 | lang 主源 2、lang 之外的主源 2、测试 2 |
| 错误级 3 条 | | `p5-garbage/xmake.lua` 的编码（故意做的坏样本），`XMakeWorkspace.kt:538`，替身那一处（已抑制） |

lang 主源里没人用的 16 个声明：`XMakeProjectSemantics.configurationItems`、`LuaFormattingBlock.commonSettings`、`ProjectApiIndex.scriptApis`、`PsiDomainContextQuery.regionsAt`、`PsiDomainFileModel.scriptContextRegionAt` 与 `regionAt`、`ImportLookupView.hasIssues`、`LocalModuleExportExtractor.extractTopLevelPublicFunctionSurface`、`DeclarationOrigin.GENERATED`、`DeclarationTarget.StableId`、`XMakeSymbolKind.DOMAIN`、`ConfigurationDomainTypeKeywords.descriptionKeywords` 与 `toDisplayName`、`XMakeDescriptionDomainRules.isConfigurationDomainEnd` 与 `isStructuralKeyword`、`XMakeFileType.isFileOfType`。

这些存量本轮没有动：它们在本轮之前就在，同包导入与未用声明各有几十个文件。导入表至少有一处被边界测试钉住（14.10）；那 16 个声明在测试里大多没有被提到（文本级检索），是不是有意保留的词表，要由维护者判断。`SameParameterValue`（49 条）、`KotlinConstantConditions`（11 条）等其余各类没有逐条读。

IDE 留下的状态：窗口从最小化恢复，工程树的滚动位置变了，Inspection Results 工具窗口被收起（结果仍在，可从工具窗口栏打开）。没有残留的对话框。

### 14.8 弃用警告

三类换掉，替换方式都对着字节码：

| 原来 | 现在 | 处数 |
|---|---|---|
| `ReadAction.compute` | `ReadAction.computeBlocking`，同签名 | 8 |
| `CodeStyleSettings()` | `CodeStyleSettingsManager.createTestSettings(null)` | 7 |
| `OpenProjectTask.build().asNewProject()` | `OpenProjectTask { isNewProject = true; useDefaultProjectAsTemplate = true }`，两个标志读自 `asNewProject` 的字节码 | 4 |

剩下 `LuaBlockSpacingTest` 里的 4 处 `CodeStyleSettingsManager.getSettings(project)`。它转发到 `getInstance(project).currentSettings`，后者同样被标为弃用，替代入口在分发包里没有查到，保持原样。

终态的 clean 构建又报出 3 条，是本分支 `0c99bd97` 自己带进来的：主源 `LuaTypedHandler.kt` 调了弃用的 `AutoPopupController.autoPopupMemberLookup(editor, null)`；测试替身覆盖这个弃用成员的两处各报一条 "overrides a deprecated member"，这两条此前没有数进 35 条里。字节码（2026.3，`intellij.platform.analysis.impl.jar` 与 `intellij.platform.lang.impl.jar`）：`AutoPopupControllerImpl.autoPopupMemberLookup(Editor, Condition)` 的方法体只有一句，转调 `scheduleAutoPopup(editor, condition)`；基类里 final 的 `scheduleAutoPopup(Editor)` 再转调 `scheduleAutoPopup(editor, CompletionType.BASIC, null)`。`scheduleAutoPopup(editor)` 与原来的调用走到同一个终点。替身实现的是抽象类，两个弃用的抽象方法仍要实现，标上 `@Deprecated("Deprecated in Java")` 后不再报警。修在 `303275e4`。

查这条调用时顺带查清了键入 `.` 时发出几次弹窗请求。事实来自字节码和一次性探针测试（夹具里记录每次请求的调用栈，用完已删）：

- 平台自己的 `TypedHandler.doExecutePerCaret` 在委托的 `charTyped` 之前先调 `TypedAutoPopupImpl.autoPopupCompletion`；它对 `.` 不设条件，直接 `AutoPopupController.getInstance(project).scheduleAutoPopup(editor)`。别的字符要有某个 `CompletionContributor.invokeAutoPopup(element, charTyped)` 返回真才请求。
- 实测（探针的调用栈与测试的计数）：`name.` 两次（平台一次、处理器一次，平台在前）；字符串里的 `core.` 两次；`3.` 一次（平台）；`name:` 一次（处理器）；`::` 零次。

所以处理器对 `.` 的请求是重复的，对 `:` 的请求才是它独有的。原测试 `testTypingDotInsideAStringLeavesTheLookupClosed` 是空转的：文本里光标前已经有一个点，再键入一个成了 `core..`，断言的 0 来自双点而不是字符串。字符串里不出成员列表是补全贡献者的行为（`XMakeCompletionProvider` 在字符串里且不是实参取值时直接返回）。

`303275e4`：处理器只对 `:` 请求，改调 `scheduleAutoPopup(editor)`；`.` 交给平台。测试替身改数 `scheduleAutoPopup`。`testTypingDotAfterANameAsksForTheLookupOnce` 断言 `name.` 恰好请求一次，把处理器的 `.` 请求加回去时变红（expected 1 but was 2）。空转的那条删掉，换成补全层的 `testAStringThatIsNoArgumentOffersNothing`（`local s = "core.` 处补全为空）；数字接收者的那条改成冒号。真实 IDE 里的弹窗没有看（14.10）。

### 14.9 验证

| 项 | 级别 | 证据 |
|---|---|---|
| 取值来自检查器与文档 | 运行时级，夹具内的真实补全 | `XMakeArgumentValueCompletionTest` 新增 5 条，`ArgumentSemanticRegistryTest` 的差分断言 |
| 回调排前、数组参数高亮、实例形式尾表 | 运行时级，夹具 | `XMakeArgumentValueCompletionTest`、`XMakeParameterInfoHandlerTest`、`XMakeOptionTableCompletionTest` |
| 重命名的平台约定 | 语义级 | 2026.3 分发包的 `javap`，见 14.3 五条 |
| 重命名的行为 | 运行时级，夹具内的 Rename 动作 | `XMakeDeclaredNameRenameTest` 10 条；两条保护各自做过撤掉后变红的对照 |
| 已用取值排序 | 运行时级，夹具 | 4 条，其中 2 条与余下实参的 1 条先红后绿 |
| 尾表不报未知键 | 文本级 | xmake 源码一处函数与十处保存位置 |
| 弃用调用 | 运行时级 | 9 个测试类重跑通过 |
| 弃用的自动弹窗调用是转发别名 | 语义级 | 2026.3 分发包的 `javap`，见 14.8 |
| 键入 `.` 只请求一次弹窗，`:` 仍由处理器请求 | 运行时级，夹具 | 探针的调用栈；`XMakeLuaTypingBehaviorTest`；把处理器的 `.` 请求加回去后 `testTypingDotAfterANameAsksForTheLookupOnce` 变红 |
| 字符串里补全为空 | 运行时级，夹具 | `XMakeCompletionContextIntegrationTest.testAStringThatIsNoArgumentOffersNothing` |
| 描述文件的类名 | 字节级 | 构建产物 `xmake-idea.zip` 内各 jar 的类路径：三份描述文件 66 个类名全部存在；1107 个 Kotlin 文件的 package 行与目录一致 |
| IDE lint | 运行时级，IDE 自己的检查经命令行无头运行 | 见 14.7：整工程 809 条，本轮文件 57 条；修掉的条目在全新目录里复跑后不再出现 |
| 全量 | clean 构建与终态全量 | `22020244` 上 clean 构建 2474 tests，0 failures；终态 `bc3bbbea` 上 clean 构建 456 个测试类、2475 tests，0 failures，0 errors。该次构建的编译器警告：主源码与 clion 模块 8 条（lang 里只剩 `TableFields.kt` 的 1 条，不是弃用），lang 测试 4 条 |

### 14.10 遗留

1. 文档页与弹窗文档的视觉效果没有人眼验证。用户的 IDEA Ultimate（2026.3）里没有装 xmake 插件（插件目录 51 个，没有 xmake 或 Lua 的）；装着 `io.xmake` 1.4.25 的是 CLion 2026.3，那是旧版本，不是本分支的构建。要在真实 IDE 里看，得把本分支的构建装进 CLion（会替换 1.4.25），或者另起一个沙箱 IDE，两件事都没有擅自做。
2. 重命名没有在真实 IDE 里走一遍，就地改名与对话框两种形态各走哪条没有验证（原因同上）。名字类 API 的实例形式（`target:add("deps", "core")`）没有引用，也就不参与重命名。14.5 的两条限制都在。
3. 已用取值排序每次补全都遍历工程的描述文件，大工程上的耗时没有实测。
4. `getSettings` 的 4 条弃用警告。
5. 整棵树的存量检查结果没有处理，见 14.7 的表：从本包导入的 import 123 处、没人用的声明 36 处、未用的参数 62 处、平台标为内部或实验的 API 97 处；`SameParameterValue` 等其余各类没有逐条读。
6. 既有的三处观察没有处理：脚本回调里作用域解析为 null，只有作用域条目的文档会被漏掉（如 `option.set_showmenu`）；实例形式尾表的取值槽里输入标识符，会拿到接收者的成员列表；数组参数之后的实参在参数名内嵌提示里没有标签。
7. 键入 `.` 与 `:` 之后的弹窗在真实 IDE 里没有看，包括去掉重复请求之后的表现；`:` 的请求也可以交给平台的 `CompletionContributor.invokeAutoPopup`，那样处理器里就不用留自动弹窗代码，这个取舍没有动（见 14.8）。
8. `LocalModuleExportsAssembler.kt` 有一个未使用的导入 `ModuleExportSurface`，被它的边界测试钉在导入表里；删导入与改断言要一起做。
9. 分支没有推送。

## 十五、include 与 import 的事实对照与缺口修复（2026-11-25）

用户要求"include、import 这些东西一定要确保没有问题"。本节先把 xmake 自己的行为定成规则表（源码级 + 运行时级），再用探针在 p1-p7 与合成实验项目上逐条比对，最后修掉比对出来的缺口。

### 15.1 `includes` 的规则（源码 + CLI 实测）

| 规则 | 级别 | 证据 |
|---|---|---|
| 只有 `includes`、`add_subdirs`、`add_subfiles` 三个名字会加载文件；后两个是 `includes` 的弃用包装，加载完追加一条弃用警告 | 源码级 + 运行时级 | `core/base/interpreter.lua` 756-761、1972-1984；CLI 输出 `add_subdirs(sd) is deprecated, please uses includes(sd) instead of it` |
| 描述作用域没有 `import`；根作用域的 `import()` 报 `unknown interface: import()` | 运行时级 | `core/sandbox/modules/interpreter/` 无 import；p4 探针与 CLI 一致 |
| 位置参数按 `table.join` 展开：表参数里的**位置**项被摊平，字符串键不进入 `ipairs` | 源码级 + 运行时级 | `core/base/table.lua` 97-110；CLI 实验 `includes("a.lua", {"b.lua", [1] = "c.lua"})` 只加载 a、b |
| 带数字键的表参数不可静态判定：`table.join` 用 `pairs` 插入数字键（顺序 Lua 手册不保证），`[1] = ...` 与位置项重复键（手册明言结果未定义） | 语义级 + 运行时级 | 同上实验；Lua 5.4 手册 |
| `@builtin/<p>` 指向 `<programdir>/includes/<p>`，避开 `core/` 前缀 | 源码级 | `core/base/interpreter.lua` `_find_builtin_includes` |
| 无通配符：以 `.lua` 结尾就是该文件，否则取该目录的 `xmake.lua` | 源码级 | `api_builtin_includes` |
| `*` 匹配一个名字内的任意字符，不跨分隔符；`**` 跨任意层；`/` 是分隔符 | 源码级 | `core/base/path.lua` `path.pattern`；`core/base/os.lua` `os.match` |
| `**/` 至少需要一层目录：`sub/**/xmake.lua` 加载 `sub/deep/xmake.lua`，不加载 `sub/xmake.lua` | 运行时级 | 实测（先说 `**/` 可匹配零层，CLI 否证） |
| `*.lua` 在根目录会匹配 `xmake.lua` 自身，xmake 无环检测 | 运行时级 | C stack overflow 实测 |
| 每个文件以 `setfenv(script, self._PUBLIC)` 加载，所有描述文件共用一个环境；嵌套 include 相对该文件所在目录 | 源码级 | `core/base/interpreter.lua` `load` |
| 文件缺失只警告并继续 | 源码级 | `api_builtin_includes` |

**不跟随**（IDE 无法判定，判为"未知"而不是猜）：`?`、`[`、`]`、`|` 的语义；绝对路径；`{rootdir}`；`@` 开头的非 `@builtin`（附加组件解析）；非静态的 `rootdir`。

### 15.2 `import` 的规则（源码 + CLI 实测）

| 规则 | 级别 | 证据 |
|---|---|---|
| 搜索根 = `[rootdir]` + `directories()`，`nolocal` 去掉前者 | 源码级 | `core/sandbox/modules/import/core/sandbox/module.lua` `import` |
| `rootdir` 缺省是定义回调的那个文件的目录 | 源码级 | 同上；`instance:rootdir()` |
| `directories()` = `$XMAKE_MODULES_DIR`（若是目录）、`~/.xmake/modules`、`<programdir>/modules`、`<programdir>/core/sandbox/modules/import` | 源码级 | `core_sandbox_module.directories()` |
| `add_moduledirs(dir)` 相对 `interp:scriptdir()` 展开，插到**最前**（后加的在前），`table.unique` | 源码级 | 同上 `add_directories`；`core/project/project.lua` |
| `add_toolchaindirs(dir)` 加入每个已存在 `<dir>/*/modules` | 源码级 | 同上 |
| 工程自己的 `modules/` 目录**默认不搜** | 源码级 + 运行时级 | 需先 `add_moduledirs("modules")`；p4 探针 |
| 首个匹配胜出；目录形式模块由后续目录**合并** | 源码级 | `_find_and_load` |
| `.m` 是一层上级（`../m`），`..m` 是两层 | 源码级 | `core_sandbox_module.name` |
| 找不到且非 `try` 时 `raise("cannot import module: %s, not found!")` | 源码级 + 运行时级 | CLI 实测 |
| 非 `anonymous` 时把模块绑到**调用者作用域**（`scope_parent[imported_name] = module`） | 源码级 + 运行时级 | `module.lua` `import` 末段；CLI 实验 `config accessible -> table has arch` |
| 每个回调有独立的 `_PUBLIC` 作用域：一个 hook 里的 import 不会跨到兄弟 hook，描述文件里的全局也不会进 hook | 源码级 + 运行时级 | CLI 实验：`after_build import visible in on_load -> nil`；`helper_plain=nil` |

### 15.3 比对出的缺口与修复

| 缺口 | 修法 | 证明 |
|---|---|---|
| 通配符 include 不导航、不参与声明名 | `IncludeFilePattern`（根 = 首个 `*` 前的目录，深度 = 首个 `*` 之后的分隔符数，`**` 无限；`path.pattern` 直译；10 万条读取上限） | `testWildcardIncludeStringResolvesToEveryMatchedFile`、`testRecursiveWildcardIncludeStringReachesEveryDepth` |
| 表参数项、`add_subdirs`/`add_subfiles` 别名、链式 include 不导航 | `DescriptionIncludesCallObserver` 认识三个名字，`TableLiteral` 带 `strings`；`DescriptionFiles` 深度优先跟随 | `testTableArgumentItemsResolveLikeIncludes`、`testAddSubdirsAndAddSubfilesStringsResolveLikeIncludes`、`testANameDeclaredBehindAPlainLuaIncludeChainRefersThere` |
| `@builtin/` include 不导航 | `IncludeFilePattern` 把 `@builtin/` 重定向到 `<xmake>/includes` | `testBuiltinIncludeStringResolvesIntoTheXmakeInstallation` |
| 被 include 文件里的全局（含 `@builtin/check` 的 `check_cflags`）在根作用域误报未解析 | `DescriptionFiles` 按 xmake 加载序给出"此处之前已加载的全局"；`XMakeVisibleOverlaySymbolResolver`、`XMakeIdentifierResolver`、`XMakeApiCallValidation`、`IdentifierClassificationAnalyzer`、`IdentifierReferenceDeclarationResolver` 接入 | `testAGlobalAnIncludedFileDeclaresIsNotUnresolvedInTheDescription`、`testABuiltinIncludeDeclaresTheFunctionsItIsLoadedFor` |
| `add_moduledirs`/`add_toolchaindirs` 的目录不参与 import 解析与路径补全 | `DescriptionFiles.moduleDirectories`；`LocalModuleSearchStrategy`、`ImportModuleFileResolver`、`ImportModuleExportsResolver`、缓存与补全链全部接入 | 5 条 `ImportModuleFileLookupTest`、`testImportPathSearchesTheDirectoriesTheRootAdds` |
| 补全位置拿到的是平台拷贝文件（`virtualFile` 为 null），模块目录全丢 | `PsiElement.storedFileOrNull` 回退到 `originalFile` | 探针 `[completion]` 从缺 `pack`/`hello6` 变为齐备 |
| `add_subdirs`/`add_subfiles` 被报未解析 | 官方清单 `plugins/show/lists/apis.lua` 只从 `interpreter.builtin_modules()` + `project.apis()` 拼 `description_builtin_apis`，从不读 `_PRIVATE._ROOTAPIS`；新增 `DescriptionApi.DeprecatedRootInterface`，由源码验证的补充模型提供，**调用可解析但补全不列** | CLI 读出 `_ROOTAPIS` 52 项含这两个；`testTheDeprecatedIncludeAliasesAreRootApis`、`testTheDeprecatedIncludeAliasesAreComposedFromSourceAndStayOutOfTheLookup`，`XMakeScopeVisibilityRegistryTest` 的"故意不提供"白名单继续成立 |

### 15.4 探针对照实测（探针已删）

p1-p7 与合成实验项目上的报告逐条对照 xmake CLI：

| 探针报告 | CLI 结论 | 判定 |
|---|---|---|
| p4 `import(".localhelper")` 未解析 | `cannot import module: .localhelper, not found!` | 真错误，插件正确 |
| p6/fw1 `config` 未解析（import 在 `after_build`，用在 `on_load`） | 兄弟 hook 的 import 不可见（`nil`） | 真错误，插件正确 |
| p6/fw2 `set_rdc` 未解析 | `unknown interface: set_rdc()` | 真错误，插件正确 |
| lab `helper_plain`/`check_cflags` 在 hook 内未解析 | 描述文件全局不进 hook（`nil`）；`check_cflags` 同理 | 真错误，插件正确 |
| lab 通配符、`@builtin`、表参数、别名、链式 include、`add_moduledirs`/`add_toolchaindirs` 的 import 全部解析 | 与 xmake 一致 | 修复生效 |

### 15.5 验证

| 项 | 级别 | 证据 |
|---|---|---|
| include 的名字集、表参数摊平、数字键未定义 | 运行时级 | `DescriptionIncludesCallObservationTest`、CLI 实验 |
| 通配符语义（含 `**/` 需一层、`*.lua` 自匹配） | 运行时级 | CLI 实验 + `XMakeIncludeReferenceTest` 三类通配符测试 |
| 模块目录搜索顺序与相对基准 | 源码级 | `module.lua` `add_directories`；5 条 `ImportModuleFileLookupTest` |
| 补全不丢模块目录 | 运行时级，夹具 | `testImportPathSearchesTheDirectoriesTheRootAdds` |
| 弃用别名可解析、不进补全 | 运行时级 + 源码级 | 两条 inspection/composition 测试 + `XMakeScopeVisibilityRegistryTest` |
| 边界与依赖守卫 | 文本级 | `*BoundaryTest*`、`*DependencyGuard*` 全绿 |
| 全量 | 运行时级 | clean 构建 456 个测试类、2500 tests、0 failures、0 errors（本轮新增 25 条） |

### 15.6 遗留

1. 真实 `.lua` 文件在 IDE 里不是 xmake 类型（为了与官方 Lua 插件共存），所以 `xmake.lua` 里对普通 `.lua` 文件中全局的导航不提供；重命名也不碰这类文件（14.5 的两条限制仍在）。
2. 绝对路径、`?`/`|`/`{rootdir}`、附加组件 `@` 引用不跟随；循环 include 跳过（xmake 会无限递归）。
3. 非静态 `rootdir`（如 `os.programdir()`）不支持。
4. import 字符串上不报"找不到模块"的诊断（与 xmake 的 `raise` 行为不对齐，是有意保守）。
5. `add_packages` 与 `add_requires` 的名字不互相链接，属另一块（先前已记为范围外）。
6. 真实 IDE 里 include/import 的导航与补全没走一遍（14.10 第 1、2 条的原因相同）。
7. 分支没有推送。

### 15.7 存量清理（2026-11-25 续）

14.7 列出的整棵树存量按类处理：

| 类 | 原数 | 处理 |
|---|---|---|
| KotlinUnusedImport | 136（其中 123 处从本包导入） | 全部处理：123 处同包导入按包行比对删除（40 个文件）；`LocalModuleExportsAssembler.kt` 那个被钉住的 `ModuleExportSurface` 连导入带断言一起删（`a811dc0b`）；其余 12 处是先前已清的死导入 |
| UnusedSymbol | 36 | lang 主源 16 个逐个核对引用计数后删掉 11 个：`PsiDomainFileModel.scriptContextRegionAt`、`ImportLookupView.hasIssues`、`DeclarationOrigin.GENERATED`、`DeclarationTarget.StableId`、`XMakeSymbolKind.DOMAIN`、`ConfigurationDomainTypeKeywords.descriptionKeywords` 与 `toDisplayName`、`XMakeDescriptionDomainRules.isConfigurationDomainEnd` 与 `isStructuralKeyword` 及其唯一使用者 `structuralKeywords`（`d87cd3a0`）。测试树里的 DSL 断言助手与 `XMakeFileType.isFileOfType`（`FileType` 契约的展示面）保留；`LocalModuleExportExtractor.extractTopLevelPublicFunctionSurface` 有测试调用，不是死代码 |
| 未用的参数 62 | 62 | 未做：14.7 里 11 条是 `IdeScenarioDsl` 的误报（函数体下一行就调用了），其余不是本分支引入的 |
| UnstableApiUsage 97 | 97 | 未做：平台标为内部或实验的 API，替换要按平台迁移指引逐个改，与本次目标无关 |
| KDocUnresolvedReference 6 | 6 | 未做：`91c4138d` 修过两处，剩下的是本次未触碰的文件 |

同包导入删除连带改了 4 条靠导入行证明"某符号只被某文件使用"的边界断言。同包消费本来不写导入，这类断言比看上去弱（它证明的是"没有多余的导入"，不是"只有这个消费者"）；改成按引用计数证明同一件事，覆盖面更宽：`ImportBindingDestinationIndexBoundaryTest`、`ImportLookupAssemblyMappingsBoundaryTest`、`ResolvedImportBindingsBoundaryTest`、`ApiLookupContextBoundaryTest`。

删除后复跑：`*BoundaryTest*`、`*DependencyGuard*` 400 条通过；受影响的 5 个包全绿；全量见 15.8。

### 15.8 终态

| 项 | 级别 | 证据 |
|---|---|---|
| 全量 | 运行时级 | `e4a0a133` 上 clean 构建：456 个测试类、2501 tests、0 failures、0 errors、0 skipped。相对 `bc3bbbea` 的 2475 条净增 26 条 |
| 边界与依赖守卫 | 文本级 | 400 条全绿，含 4 条从"按导入行"改成"按引用计"的断言 |
| `p1-minimal/xmake.lua` | 字节级 | sha256 `5d342b7502ebe9523437841a7bd341ee824081110ad8dcf7c74acd0be0955cd3`，与开工前一致 |
| 提交 | | 8 个本地提交，按关注点拆分：include 遍历、模块目录、弃用别名、include/import 文档、同包导入、死导入、死声明、文档 provider 注册断言 |

真实 IDE 的那一项（14.10 第 1、2 条）这一轮仍未做：CLion 2026.3 里装着 `io.xmake` 1.4.25，本分支要装进去会替换它；仓库里 `runIde` 已指向 `p1-minimal`，但那会另起一个完整的 IDE 窗口。两件事都要用户点头，见 15.6 第 6 条。

## 十六、真实 IDE 验证（2026-11-25，runIde 窗口）

用户选择另起一个 IDE 窗口而不是替换 CLion 里装着的 1.4.25。`./gradlew runIde --args=<项目>` 起 CLion 2026.3，插件以本分支的构建装进 `.intellijPlatform/sandbox/xmake-idea/CL-2026.3/plugins_runIde/`（`xmake-idea-1.4.25.jar`，构建时间与启动一致）。

验证项目在 `%TEMP%\lua-official-research\ide-verify\proj`，先确认它本身在 xmake CLI 下构建通过，免得在 IDE 里看的是自己写错的样本：

- `set_project`、`includes("helpers.lua")`、`includes("rules/*.lua")`、`includes("sub")`、`includes("wild/**/xmake.lua")`、`add_moduledirs("modules")`
- 根作用域调用 include 进来的 `helper_from_include()`
- `on_load` 里 `import("verifymods.helper")` 与 `helper.setup(target)`
- `rules/myrule.lua` 里声明 `rule("verify.rule")`，根 `add_rules("verify.rule")` 引用

### 16.1 走通的场景

| 场景 | 操作 | 结果 |
|---|---|---|
| 文件类型 | 打开项目 | `xmake.lua` 是 xmake 类型（绿色图标、xmake 高亮、参数名内嵌提示 `name:` / `paths:` / `kind:`）；`helpers.lua`、`myrule.lua` 是普通 Lua，IDE 提示 "Plugins supporting *.lua files found" |
| include 导航（单文件） | `includes("helpers.lua")` 上 Ctrl+B | 跳到 `helpers.lua` 第 1 行 `function helper_from_include()` |
| include 导航（`*` 通配符） | `includes("rules/*.lua")` 上 Ctrl+B | 跳到 `rules/myrule.lua` |
| include 导航（`**` 递归） | `includes("wild/**/xmake.lua")` 上 Ctrl+B | 跳到 `wild/deep/inner/xmake.lua` |
| 名字引用（跨 include） | `add_rules("verify.rule")` 上 Ctrl+B | 跳到 `myrule.lua` 里的 `rule("verify.rule")` |
| import 补全（模块目录） | `import("` 处执行 Code > Code Completion > Basic | 弹出 `verifymods`，类型标 `module`——这是 `add_moduledirs("modules")` 接入后 `modules/verifymods/` 出现在候选里 |
| 合成 API 声明 | `set_project` 上 Ctrl+B | 跳到 `__xmake_api_declarations__.lua` 的 `function set_project() end` |
| 快速文档 | `set_kind` 上 Ctrl+Q | 弹出 `set_kind(kind: string)`、summary、Parameters 表、取值 `phony \| binary \| static \| shared \| object \| headeronly \| moduleonly`，页脚 `source: xmake-docs · target` |

**这些是从夹具走到真实 IDE 后仍然成立的**：include 的三类路径（单文件、`*`、`**`）、`add_moduledirs` 的模块目录、跨 include 的名字引用，都是本轮修的。

### 16.2 真实 IDE 抓到、夹具没抓到的一个缺陷

快速文档页的表格在窄弹窗里被挤成一字一列：`Parameters` 渲染成 `Para / mete / rs`，`kind` 渲染成 `k / in / d`，`string` 渲染成 `st / rin / g`。

原因：`XMakeApiDocumentationHtml` 的 `<table class='sections'>` 与内层参数表都没有宽度，平台文档弹窗宽度有限时按内容收缩，`<td>` 就退化成一字符宽。夹具断言的是 HTML 字符串，本身没有错，但它证明了"标签在"，证明不了"排得开"。

修法：外层 `width='100%'`、名称列 `width='120'`，内层参数表 `width='100%'`、名称与类型列各 `width='90'`，并给每个 `<td>` 补 `valign='top'`。夹具里加了一条 `testEveryTableStatesItsWidthSoThePopupCannotCollapseIt` 把宽度本身钉住，精确 HTML 断言的 6 处同步更新。

### 16.3 验证与遗留

| 项 | 级别 | 证据 |
|---|---|---|
| 文件类型、三类 include 导航、跨 include 名字引用、模块目录补全、快速文档内容 | 运行时级，真实 IDE | 本节 16.1 的八行，逐项截图确认 |
| 排版修复 | 夹具级 | `XMakeApiDocumentationHtmlTest` 全绿，含新增的宽度断言 |
| 边界与依赖守卫 | 文本级 | 全绿 |

遗留：

1. **排版修复没有在真实 IDE 里复核**。修完后重启 `runIde` 时，上一个 IDE 实例仍持有插件 jar（`antlr4-4.13.2.jar` 的映射无法覆盖），关掉旧实例重装成功（jar 时间 17:49），但界面控制会话在上一轮已按规程 `stop()`，同一会话无法恢复，所以新窗口里的排版没有看。
2. 重叠标签页与光标落点让两次验证多绕了几步（`ctrl+1` 在编辑器里不是切标签、坐标点击在 AWT 上被忽略），回归里没有影响，但下次走 GUI 应直接用 `alt+Left` 与键盘定位。
3. 重命名在真实 IDE 里仍未走（14.10 第 2 条）。

### 16.4 重命名跨通配符 include（2026-11-25 续）

§16.3 遗留第 3 条点名的重命名，补了两条测试把真实语义钉住，不是改行为：

| 场景 | 结果 | 为什么 |
|---|---|---|
| `includes("rules/*/xmake.lua")`（通配符匹配到的都是 xmake 文件） | 根文件改名，`rules/one/xmake.lua` 的声明与 `rules/two/xmake.lua` 的 `add_deps` 一起改 | 这三个文件都读作 xmake，平台能把字符串当成跨文件引用 |
| `includes("rules/*.lua")`（匹配到普通 `.lua`） | 根文件改名，两个 `.lua` 保持原样 | 与单文件 include 的限制同源：普通 `.lua` 由官方 Lua 插件读，`XMakeDeclaredNames.declaration` 只能返回整文件或按需解析出的那份 PSI，平台无法据此改字面量。14.5、15.6 记的就是这条 |

写第一条时先写成了"通配符 include 的 `.lua` 也参与重命名"，测试变红，核对后发现期望本身错了（`testANameInAFileTheIdeDoesNotReadAsXmakeStaysAsItIs` 立的正是相反的约定），改成钉住现有语义并补了一条 xmake 文件的正向用例。

### 16.5 收尾

- `build.gradle.kts` 里临时让 `runIde` 指向 `p1-minimal` 的 6 行删掉了（代码里写着 "Revert after verification"）。
- 终态全量 `clean test --no-build-cache`：456 个测试类、2504 tests、0 failures、0 errors。
- 工作区干净。

### 16.6 排版修复的二次更正（2026-11-25 续）

16.2 的修法是把宽度钉住：外层 `width='100%'`、名称列 `width='120'`、内层参数表 `width='100%'`、名称与类型列各 `width='90'`。这一版**没有通过视觉复核**，复核方式是把生产代码产出的真实 HTML 放到弹窗宽度（440px）里渲染：

第一版（钉宽度）：`Parameters`、`kind`、`string` 都不再拆成一字一列，但三列并排把描述列挤到页面之外，`Target type string,` 那一段被截断。等于把"塌陷"换成了"溢出"。

第二版（终版）：页面里不再有表格。每个参数是一段，`<code>名称</code> <code>类型</code>` 后接 `<br>描述`，有取值时再接 `<br>Values: ...`；每个 section 标题是 `<p><b>Parameters</b></p>`，内容跟在后面。单列布局在窄弹窗里既不会塌也不会溢出。

复核证据（渲染级，不是真实 IDE）：把 `XMakeApiDocumentationHtml.of` 对一个真实 API 产出的 HTML 交给 Chrome 无头渲染，窗口 440×320：

- `target.set_kind`：`Parameters` 独占一行，`kind string` 一行，描述与取值列表各一行，全部在 440px 内。
- `add_requires`：一段 `Parameters` 加七段 `Options`，每段"名称+类型 / 描述"，全部在宽度内。

夹具里 `testThePageCarriesNoTableSoTheNarrowPopupCannotBreakIt` 对三个 API 断言页面里既没有 `<table` 也没有 `<td`，把"不回到表格"这件事钉住；其余 6 处精确 HTML 断言按段落结构重写。

**级别说明**：这一条是渲染级，不是真实 IDE 级。真实 IDE 的弹窗宽度与字体和这里的 440px 不完全一致，但两种布局缺陷（塌陷、溢出）都由"表格在窄容器里的行为"引起，去掉表格后两者都不再可能。真实 IDE 的最终确认仍需要一轮能用的界面会话，见 16.7。

### 16.7 界面会话的状态

本轮试图重新连接界面控制复核时，宿主返回 `{stopped: true, stop_reason: "verification pass complete"}`：16.1 那次验证结束时按规程调用了 `agent.computerUse.stop()`，而 `stop` 是杀开关，本轮内没有恢复入口（API 只有 `getState` / `getApp` / `listApps` / `computer` / `requestAccess` / `stop`，没有 start 或 resume）。权限与 helper 本身正常（`connected: true`，无障碍与截屏均 granted）。

因此 16.6 改用渲染级复核，没有绕过这个状态去换另一套 UI 自动化技术。

### 16.8 终态

| 项 | 值 |
|---|---|
| 全量 | 456 个测试类、2504 tests、0 failures、0 errors |
| 工作区 | 干净 |
| `p1-minimal/xmake.lua` | sha256 `5d342b7502ebe9523437841a7bd341ee824081110ad8dcf7c74acd0be0955cd3` |
| 分支 | 未推送 |

## 十七、快速文档排版：在 IDE 自己的渲染器里量（2026-11-25）

§16.6 的复核用 Chrome 渲染，结论不成立：真实 IDE 的快速文档不是浏览器。

### 17.1 渲染器是哪一个（字节级）

`javap` 读 2026.3 分发包：

- `com.intellij.codeInsight.documentation.DocumentationComponent` 的字段是 `DocumentationHintEditorPane myEditorPane`。
- `DocumentationHintEditorPane extends DocumentationEditorPane`。
- `DocumentationEditorPane extends com.intellij.ui.components.JBHtmlPane`，`JBHtmlPane` 是 `JEditorPane` 的包装。

所以快速文档走 Swing 的 `JEditorPane` + `HTMLEditorKit`（Java 内置 HTML），不是 Chromium。用 Chrome 量宽度、判换行，测的不是同一个引擎；§16.6 的"段落版在 440px 下正常、表格版溢出"不能作为结论。

### 17.2 在 JEditorPane 里量到的（运行时级，headless 布局）

同一份页面 HTML 放进 `JEditorPane(HTMLEditorKit)`，字体 SansSerif 12px，测 `preferredSize`：

| 页面 | 布局 | preferred 宽度 |
|---|---|---|
| `target.set_kind` | 原始表格（无宽度属性） | 694px |
| `target.set_kind` | 钉宽度的表格 | 819px |
| `target.set_kind` | 段落 | 493px（后来加了 `<code>` 定义块，量得 394px） |
| `add_requires` | 段落 | 402px |
| `get_config` | 段落 | 345px |
| `target.add_files` | 段落 | 563px |

弹窗按 `preferredSize` 自适应，所以这个数字就是用户看到的弹窗宽度。

### 17.3 两次判断错误，记下来

1. **§16.2 判"表格在窄弹窗里塌成一字一列"**：在 JEditorPane 里没复现。原始表格 694px、钉宽度表格 819px，在 455px 下都正常换行，没有一字一列。IE 里看到的那次折叠，成因没有确认，不能归给"表格缺宽度"。
2. **§16.6 判"钉宽度表格溢出、段落版修好了"**：用 Chrome 量的。换到 JEditorPane 后，钉宽度的表格在 455px 下确实把描述列挤得很窄（819px 的 preferred 宽度），但没有把文字画到页面外。

真正站得住的差别只有一个：**preferred 宽度**。表格版 694–819px，段落版 345–563px。弹窗按页面宽度自适应，页面越宽弹窗越宽，这才是用户能感知的。

### 17.4 定稿与守卫

页面里不再有表格：每个参数一段（`<code>名称</code> <code>类型</code>` + `<br>描述` + `<br>Values: ...`），每个 section 标题一段；定义块从 `<pre>` 改成 `<div class='definition'><p><code>`，因为 `<pre>` 不换行。

`XMakeApiDocumentationLayoutTest`（新，2 条）在 `JEditorPane` 里量：

- `testEveryPageAsksForLessWidthThanThePopupGivesIt`：四个页面的 preferred 宽度都不超过 620px。
- `testEveryPageAsksForALongestParagraphNotForAllItsText`：页面宽度必须小于同文本单行排列宽度的一半（实测页面 345–563px，单行 1063–3666px，比值都在 3 倍以上）。

第二条是本轮唯一有区分力的判据，它会在页面重新按列对齐时变红。

**走过的弯路**：先想用"画出来的像素是否触到右边界"判定溢出，写出来发现这个判据恒真——headless 布局下 `JEditorPane` 从不绘制超出给定宽度的内容，不合适的文本是被丢弃而不是画在外面。把修复前的 `<pre>` 版本放回去跑，测试照样通过，才确认这个信号是空的。判据改成量 preferred 宽度。

### 17.5 终态

| 项 | 值 |
|---|---|
| 全量 | 457 个测试类、2506 tests、0 failures、0 errors |
| 工作区 | 干净 |
| `p1-minimal/xmake.lua` | sha256 `5d342b7502ebe9523437841a7bd341ee824081110ad8dcf7c74acd0be0955cd3` |
| 分支 | 未推送 |

### 17.6 审计自查（三轮）

交付前按仓库审计规范走了三轮，六处修正都在本轮改动自身：

**第一轮，正确性**（逐行读 diff）：

- `table()` 已不产出表格，名字误导，改名 `paragraph()`。
- 数据字段注释里的 `493px` 是加 `<code>` 之前的旧测量，实际 394px，改掉数字、只留事实。
- 布局测试的 `MAX_POPUP_WIDTH` 注释写"弹窗实测宽度"，实际它是页面宽度上限，与常量的用途不符，重写。
- `XMakeApiDocumentationHtmlTest` 里"表格会塌陷或溢出"这句已被 `JEditorPane` 实测证伪，改为陈述"表格要求的宽度超过文字所需"。

**第二轮，行为矩阵**（每个入口 × 状态）：

- `paragraph()` 在 `parameter.type == null` 时跳过了整个 `<code>` 标签，旧代码会输出空 `<code></code>`。这是改善，没有测试依赖空标签。
- `MAX_POPUP_WIDTH` 原本还兼作测量时的 `setSize` 参数，但 `JEditorPane.preferredSize` 由文档内容决定、与设定尺寸无关，该参数是多余的，删掉；连带失去使用者的 `POPUP_HEIGHT` 一并删。

**第三轮，自身引入的问题**（专问"我的改动带来了什么"）：

- 循环上方那条"为什么不用表格"的注释，与本文件类 KDoc 说的是同一件事，属于同一事实的第二遍。删掉，只留 KDoc 里那一处。
- 概念词 `table` 全树复查：剩下的命中都是 HTML 表格、xmake 的参数类型名 `table`、以及 `presentableText` 这个无关词，没有幽灵引用。

### 17.7 `XMakeDocsParameter.callback` 的处置（2026-11-26）

17.6 记下的这条遗留已处理（`7c879260`）。

先修正一条判断错误：17.6 写"该字段无任何读者"，实际 `ApiCompletionEntryTest` 有三处断言它。当时的 grep 用了 `grep -v "Callback"`，把大写开头的命中一起滤掉了，是搜索写错，不是事实。

真实情况：**生产代码零消费**（`.callback` 在 `src/main/kotlin` 下无命中），只有测试验证它能从 JSON 读出来。

处置依据：`type` 已经完整表达同一信息。`on_build_file` 的 `script` 参数 `type` 是 `function (target, sourcefile, opt)`，`callback` 是 `["target", "sourcefile", "opt"]` 的结构化副本。一份事实存两遍，读者要判断哪个是权威。删掉副本，`type` 留作唯一来源。

改动：`XMakeDocsParameter` 去掉 `callback` 字段；快照去掉 52 个 `callback` 键（每条只少这个键，`type` 等字段逐字保留，已用 JSON 比对确认 243 条键集与其余字段完全一致）；`tools/xmake-docs-snapshot` 不再输出该键（生成器内部仍用 `callback` 算 `script` 与 `params`，那部分不变）；`ApiCompletionEntryTest` 三条断言改为直接断言 `type`。

全量 457 个测试类、2506 tests 通过。

### 17.8 真实弹窗里的最终确认（2026-11-26）

新开一轮界面会话后完成：`runIde` 把当前构建装进沙箱（`xmake-idea-1.4.25.jar`，18:12），CLion 2026.3 打开验证项目，`View > Quick Documentation` 看两页。

| 页面 | 弹窗宽度 | 结果 |
|---|---|---|
| `set_kind` | 417px | 定义块 `set_kind(kind: string)` 一行；summary 一行；`Parameters` 独立成行；`kind string` 一行；描述两行完整换行；`Values: phony \| binary \| static \| shared \| object \| headeronly \| moduleonly` 两行完整；页脚 `source: xmake-docs · target` |
| `add_files` | 564px | 定义块一行；`Parameters` 一段；`Options` 七段，每段"名称+类型"一行、描述换行；全部在宽度内 |

两页都没有一字一列，也没有截断。**弹窗实际只有 417px，比 17.2 测量的 455px 更窄，段落布局仍然成立**。

这一条把 17.7 的遗留清空。此前三轮的判断（表格塌陷、Chrome 测量的溢出、preferred 宽度）都不如这一次直接：真实弹窗里看，问题在不在、修没修好，一眼可见。

### 17.9 收尾

- 界面会话结束后关闭了验证用的 IDE 实例。
- 分支未推送。

## 十八、include 单引擎重构（2026-11-28）

§15/§17 架构评审认定的唯一结构性重复已收敛（`dc8ffcde`）。

### 18.1 重构前的两套引擎

| 引擎 | 问题 | 语义 | 消费者 |
|---|---|---|---|
| `StaticDescriptionIncludeSelectionProducer` | 这一次调用加载哪些文件 | 按**已证明前缀**：遇到一个跟不了的参数就停，只保留之前的 | 引用解析、域解释器 |
| `DescriptionFiles.walk` | 工程加载哪些文件、什么序 | 按**逐参数**：跟不了的参数跳过，其余继续 | 声明名、全局可见性、模块目录 |

共享原语（参数观察 `DescriptionIncludesCallObserver`、路径解析 `IncludeFilePattern`）已经收敛，分叉在遍历循环本身。本轮早些时候加通配符时两边都要改，就是重复的实测代价。

### 18.2 关键事实（推翻了保留 lineage 参数的理由）

读消费者时发现：两个消费者传给 producer 的 lineage 都只是**当前文件自己**（`IncludeLineage.of(FileIdentity(fileIdentity))`），没有任何调用点传多元素链。lineage 参数的全部防环价值退化为"别选到自己"。`IncludeLineage` 本身保留（实体/策略子系统的身份骨架），死的只是它在 producer 里作为遍历参数的角色。

另一事实：`PsiDomainFileModel.includeSelections` 生产侧只写不读（只有测试读）。

### 18.3 单引擎形态

`DescriptionIncludesLoads.of(call, caller)` 是唯一回答"这次调用加载什么"的遍历：参数观察 + `IncludeFilePattern` 路径解析 + 逐参数展开 + 自排除，一次实现。三个消费者全部改为查它：

- `DescriptionFiles.walk` 驱动访问（visited-set 管防环，删掉自己的参数展开）
- `XMakeIncludeReferenceResolver.resolveAll` 按 (参数序， 子路径) 查记录，直接拿文件，不再二次过滤
- 域解释器把每次调用记成脱散事实 `DescriptionIncludeSelectionFacts`（路径+偏移，无 PSI），模型缓存不钉文件

删除：`StaticDescriptionIncludeSelectionProducer` 与其两个 Knowledge 类型、`SelectedFile`、lineage 参数、旧测试两文件。`DescriptionIncludeSelectionFacts` 不含任何 PSI/VirtualFile 字段，边界测试用反射钉住。

### 18.4 语义统一与一处行为修复

两套引擎语义本来就不一致（前缀停 vs 逐参数跳），统一必然选一边。选**逐参数**，即 xmake 自己的语义：它逐个求值参数、加载得到的文件、缺文件警告后继续（`api_builtin_includes`）。producer 旧 KDoc 自己写着"xmake goes on"，但实现是前缀停。

用户可感知的变化：`includes(dynamic, "foo.lua")` 里 `"foo.lua"` 现在能解析（旧实现因第一个参数跟不了而整体停止，引用缺失）。旧测试里钉前缀停的三条随 producer 一起删除，新语义由 `DescriptionIncludesLoadsTest.testAnArgumentThatNamesNothingHidesOnlyItself` 钉住。

### 18.5 验证

| 项 | 级别 | 证据 |
|---|---|---|
| 单引擎、旧类型零残留 | 文本级 | `StaticDescriptionIncludeSelection` 全树 grep 0 命中 |
| 行为等价（walk 侧）与改进（resolver 侧） | 运行时级 | 全量 457 类、2498 tests、0 失败；include 引用/声明名/检查全部原有测试通过 |
| 事实脱散 | 语义级（反射） | `DescriptionIncludesLoadsBoundaryTest.testTheRecordedFactsCarryNoPsi` |
| 死 import 清理 | 文本级 | `DescriptionFiles` 的 `FileIdentity`、四个 Knowledge 导入已删 |

## 十九、include/import 架构审计：从 xmake 源码与运行时重建语义再逐边对照（2026-11-29）

§18 之后做的一次设计质疑层审计。方法：不引用任何先前结论，先从本机 xmake（v3.1.2+HEAD.5d21e9daf，`C:\Program Files\xmake\core\`）的 Lua 源码重建 `includes` 与 `import` 的语义，能用 CLI 定案的都用实验定案（实验室在 `%TEMP%\lua-official-research\xmake-lab\arch-audit\e*`），再拿 IDE 的每条数据流去对。

### 19.1 xmake 侧事实

| 事实 | 出处 | 级别 |
|---|---|---|
| 加载描述文件的入口只有四个：根 `xmake.lua`、`includes(...)`、`add_subdirs`/`add_subfiles`（弃用，转 `includes`）、`add_plugindirs(...)`（对每个目录调 `api_builtin_includes(dir .. "/*")`，即每个子目录的 `xmake.lua`） | `core/base/interpreter.lua:1817/1973/1980`、`core/project/project.lua:197`；全 core 树 `api_builtin_includes(` 调用点穷举；E3 | 文本级 + 运行时级 |
| `includes` 逐参数：`@builtin/` → `@` 解析器（插件）→ `os.files(subpath)`（不以 `.lua` 结尾则拼 `xmake.lua`）→ `check_*`/`qt_*` 弃用回退；缺文件只警告后继续 | `interpreter.lua:1817-1891` | 文本级 |
| 被包含文件在根作用域执行，cwd 切到它自己的目录，之后恢复；所有描述文件共用一个环境 `_PUBLIC` | `interpreter.lua:1917-1958`；E3（插件文件里的 `includes` 相对插件目录） | 文本级 + 运行时级 |
| `includes("*.lua")` 会把所在文件自己加载，递归到 `C stack overflow`，退出码 127 | E4（`xmake config`，根文件加载 393 次） | 运行时级 |
| `**/xmake.lua` 不匹配当前目录自己的 `xmake.lua` | E5 | 运行时级 |
| `|` 是排除分隔符（`os.match` 把它后面的部分拆成 excludes） | `core/base/os.lua:439-451`；E6 | 文本级 + 运行时级 |
| 描述域没有 `import` 也没有 `include`：`import()` 报 `unknown interface: import(), please check the api name or its scope`，退出码 127 | E10、E1c、E23；`interpreter.new` 只注册 `includes/add_subdirs/add_subfiles/set_xmakever/namespace*` | 运行时级 |
| 脚本域 `import` 的本地搜索根是 hook 所在文件的目录；`nolocal` 跳过它；`sub/relmod` 与 `sub.relmod` 等价；`alias`、`anonymous` 照常 | E11、E18 | 运行时级 |
| 沙盒模块只导出"脚本里新定义的全局函数"：`return {...}` 被丢弃，`local` 表的成员与全局表的成员都是 nil | `core/sandbox/sandbox.lua:166`（`sandbox:module`）；E19、E20 | 文本级 + 运行时级 |
| 核心目录（`core/sandbox/modules/import/`）的模块不加沙盒，返回值就是模块；该目录的文件全用 `local X = X or {}` 约定 | `core/sandbox/modules/import/core/sandbox/module.lua:390` | 文本级 |
| `import("a.b")` 找不到 `a/b` 时回退到模块 `a` 的接口 `b` | 同文件 `:582-605`；E20（`api.helper`） | 文本级 + 运行时级 |
| `add_imports` 的模块在"取 hook 时正在运行的脚本"的目录里找：`xmake config/build/run` 下都找不到描述目录里的模块，`xmake l`（脚本在工程根）能找到，`add_moduledirs` 的目录能找到 | `core/project/target.lua:2562`（`_instance:script`）；E15、E15B、E21 | 文本级 + 运行时级 |
| 根目录规则：从 cwd 一路向上取最上层有 `xmake.lua` 的目录 | `core/main.lua:84`（`main._find_root`） | 文本级 |
| `XMAKE_PROGRAM_DIR` 被 xmake 读取（设为不存在的目录则启动失败）；`XMAKE_DIR` 无任何效果 | 环境实验 | 运行时级 |
| 全局目录 = `XMAKE_GLOBALDIR/.xmake`；未设置时 Windows 下先用旧的 `%APPDATA%/.xmake`（存在才用），否则 `~/.xmake`，而 xmake 的 `path.translate("~")` 是 `%LOCALAPPDATA%` | `core/base/global.lua:102`；环境实验（本机 globaldir 为 `AppData\Local\.xmake`） | 文本级 + 运行时级 |

### 19.2 对照 IDE 发现的分歧与修复

| # | IDE 原行为 | xmake 行为 | 修复 | 提交 |
|---|---|---|---|---|
| A | 根级 `import(...)` 被标注器报错，却仍是活的导入声明：target hook 里的名字能解析到它（探针：`json` 解析到根级 `import` 调用；补全把它藏起来；标注器报错。三个机制三个答案） | 描述域没有 `import` | 模块导入只在声明自身处于脚本域时可见 | `d7c8cf2c` |
| C | 所有模块都把"全局函数 + `local X = {}` 表成员"合并成导出 | 表成员只对核心目录模块成立；沙盒模块里 `m.member` 运行时是 nil | 扫描器分两张表；只有搜索根是核心目录时才用表成员 | `a9394f4f` |
| F | `add_imports("rootmod")` 在描述目录里找模块 | 标准命令下不找 | `add_imports` 绑定 `noLocal` | `17a541d5` |
| B | `add_plugindirs` 不跟随 | 它是真实的描述文件加载入口 | 成为第四个 include 调用名，每个目录读作一级通配 | `07800220` |
| D | 表里重复的子路径 `includes({"a.lua", "a.lua"})` 两个字符串都不解析 | 照常加载 | `singleOrNull` 改 `firstOrNull` | `3d181880` |
| E | KDoc 写"所在文件从不加载自己"并当作 xmake 规则 | xmake 加载并递归到栈溢出 | 注释改为 IDE 自身的选择及原因，测试名随之改 | `7637a7a1` |
| H | 读 `XMAKE_DIR`（xmake 不存在）；`XMAKE_GLOBALDIR` 少拼 `.xmake`；Windows 的 `~` 当成用户主目录（本机上旧规则的两个候选目录都不存在，找不到全局目录） | 见 19.1 末两行 | 按源码三条规则重写，规则用注入 env 的函数做表驱动测试 | `042f7d77` |

每项都先写红测试再改（探针或 `git stash` 对照旧生产代码确认红）。

### 19.3 查过、判定不改的

| 项 | 结论 | 依据 |
|---|---|---|
| `|` 排除 | 不实现，保持不跟随，只把"xmake 不读 `|`"这句假话改掉 | 原生 `os.find` 不是 Lua，本地读不到；黑盒结果自相矛盾：`src/**/xmake.lua\|k` 排除 `k/xmake.lua`，`src/**.lua\|k` 不排除 `k/direct.lua`；`\|c/**` 排除 `c/d`，`\|c/d/**` 不排除。规则没钉死就不写 |
| 自包含文件排除 | 保留 | 是 IDE 让 walk 有限的选择；对能跑的工程没有差别 |
| `?`、`[`、`]` | 保留不跟随 | `path.pattern` 只把 `*` 当通配，其余按字面 |
| `@addon/…`、`@self/…` | 不跟随 | `core/package/addon.lua` `resolve_reference`：指向已安装插件目录或插件自身，都在工程之外 |
| `includes` 写在 `target()` 块内 | 支持 | xmake 在根作用域执行被包含文件（`interpreter.lua:1929-1932`） |
| `include(...)` | 不支持 | E23：unknown interface |

### 19.4 数据流逐边状态

Include 链：

```
LuaFunctionCall
  │ 调用名 ∈ {includes, add_subdirs, add_subfiles, add_plugindirs}，未被词法遮蔽
  ▼
DescriptionIncludesCallObserver ──▶ 参数观察（ExactString / TableLiteral / Dynamic）
  ▼
DescriptionIncludesLoads.of(call, caller)            唯一遍历
  ├ IncludeFilePattern.filesIn(caller.parent, subpath)
  └ 逐参数展开，缺文件跳过
  ├─▶ DescriptionFiles.walk                 根 = 最上层含 xmake.lua 的目录，DFS，visited-set 防环
  ├─▶ XMakeIncludeReferenceResolver         按参数序 + 子路径查记录
  └─▶ PsiDomainFileModel.includeSelections  脱散事实（路径 + 偏移）
```

| 边 | IDE | xmake | 结论 |
|---|---|---|---|
| 根目录选择 | 从当前文件目录向上取最上层含 `xmake.lua` 的目录 | 从 cwd 向上，同规则 | 一致。起点不同（IDE 是当前文件，xmake 是 cwd），嵌套独立子工程在两者下都归到最上层根 |
| 调用识别 | 调用名集合 + 未被词法遮蔽 | `_PUBLIC.__index` 查到注册的 builtin | 一致 |
| 参数展开 | 逐参数；表里出现非字符串键则整体不跟随 | `table.join` 后 `ipairs` | 一致，保守处是 Lua 未定义行为 |
| 路径解析 | `*`、`**`、`.lua` 后缀、`@builtin/`、`./`、重复分隔符 | `os.files` + `path.pattern` | 一致（E5 对照 `**/`） |
| 加载顺序 | DFS 前序，每个 `includes` 调用点跑完再走下一条 | `interpreter.lua:1893-1966` | 一致 |
| 作用域 | 所有描述文件共享全局；祖先文件只算 `includes` 之前的全局 | `setfenv(script, self._PUBLIC)` | 一致；条件分支内的 `includes` 是静态过近似（19.5 L6） |
| 失效 | `MODIFICATION_COUNT` + `VFS_STRUCTURE_MODIFICATIONS` | 无对应 | 不依赖 xmake 安装目录变化（19.5 L9） |

Import 链：

| 边 | IDE | xmake | 结论 |
|---|---|---|---|
| 调用解析 | `import`/`inherit` + 模块路径 + 选项 | `module.lua` `import` | 选项集此前已对照（早期审计 XMK-05） |
| 可见性 | 模块导入只在声明处于脚本域、同一脚本区、声明之前可见；`add_imports` 同 scope 可见，根级到所有 target | `scope_parent[imported_name]`；`target:script` 注入 imports | 一致（本轮修正 A） |
| 搜索根顺序 | hook 目录或 `rootdir`，模块目录（后加先搜），`XMAKE_MODULES_DIR`，全局 `/modules`，`programdir/modules`，核心目录 | `table.join(rootdir, directories())` + `add_directories` 前插 | 一致（E11、E18、E15）；`add_imports` 不搜描述目录（本轮修正 F） |
| 模块定位 | `<name>.lua`，目录（含声明 `module.binary`/`module.shared` 的 `xmake.lua` 则为原生模块），目录模块 | `_find` | 一致 |
| 导出 | 沙盒：新全局函数；核心目录：返回表成员；接口回退 | `sandbox:module`、`_find_and_load` | 一致（本轮修正 C） |
| 安装目录 | `XMAKE_PROGRAM_DIR`，否则 PATH；全局目录三条规则 | `os.programdir()`、`global.directory()` | 一致（本轮修正 H）；非 Windows 的 `~` 待验 |

### 19.5 残留与未覆盖

| # | 项 | 性质 |
|---|---|---|
| L1 | 文件类型只按文件名 `xmake.lua` 绑定（`plugin.xml`，无 detector；2026-11-30 时写的是 `fileNames="xmake.lua"`，2026-12-06 起只写 `fileNamesCaseInsensitive="xmake.lua"`，见 25.5）：被 `includes` 的普通 `.lua`（如 `common.lua`）与项目模块文件在编辑器里没有 xmake 语言支持，只在 walk 里按需解析 | 范围边界，不是错误行为；要支持需另立文件类型判定（按 include 关系或目录约定），取舍见 25.9 |
| L2 | `@addon/…`、`@self/…` 的 includes 不跟随 | 工程外资源，保守 |
| L3 | 路径里的 `$(...)` 变量不展开（`includes`、`add_moduledirs`、`add_plugindirs`）；xmake 对后两者会经 filter 展开 | 保守 |
| L4 | 弃用回退 `check_*`/`qt_*`（`includes("check_cflags.lua")` 读 `<xmake>/includes/check/`）不跟随 | 弃用路径 |
| L5 | 目录模块跨搜索根合并（`_find_and_load` 的 `loadnext`）不建模，只取第一个命中的根 | 少给成员，不给错成员 |
| L6 | 条件分支里的 `includes`（`if is_plat("windows") then includes(...) end`）静态全量跟随 | 过近似，导航与全局可见性偏宽 |
| L7 | `DescriptionFiles` 的缓存依赖全工程 PSI 修改计数：任意文件一次编辑都让下一次查询重走整条 walk，非 `xmake.lua` 的包含文件按需重解析 | 大工程性能未量 |
| L8 | 描述域的 `import("core.ba<caret>")` 仍给模块路径补全，标注器同时报错 | 低危不一致，未改 |
| L9 | 缓存不依赖 xmake 安装目录变化 | 改了安装位置要等一次 PSI 变更 |
| L10 | `|` 排除不跟随 | 见 19.3 |
| L11 | 只对 v3.1.2 验证；2.x 的全局目录布局与导出模型未测 | 待验 |
| L12 | 非 Windows 主机：`~` 规则、分隔符、大小写敏感文件系统只做了代码对源码的对照 | 待验 |

### 19.6 验证

| 项 | 级别 | 证据 |
|---|---|---|
| 七项修复各自红先绿 | 运行时级 | 每条新测试先在旧生产代码上失败（探针，或 `git stash` 暂存生产文件后对照），修复后通过 |
| `042f7d77` 全量 | 运行时级 | `clean test --no-build-cache`：457 类、2513 tests、0 失败 0 错误（审计前 2498，净增 15） |
| 代码终态 `337a11ff` 全量 | 运行时级 | `clean test --no-build-cache`：457 类、2513 tests、0 失败 0 错误 |
| 边界钉子 | 文本级 | 5 个边界测试的签名/导入集/计数钉随结构变化更新：`ImportModuleExportSourcesBoundaryTest`（接口参数从文件改为 `ResolvedModuleFile`）、`ImportModuleExportsResolverBoundaryTest`、`LocalModuleExportExtractorBoundaryTest`（facts 调用点 2 变 4，全在装配器）、`LocalModulePsiExportCacheBoundaryTest`（缓存访问 4 变 5，仍全走同一个缓存）、`LocalModuleExportRulesBoundaryTest`（名字过滤调用 3 变 1，顺手消掉早前审计 OPT-04 记的 O(n²) 重算） |
| 受保护文件 | 文本级 | `p1-minimal/xmake.lua` sha256 未变 |

## 二十、架构审计：文件类型边界、存活模型与死模型、分层与知识来源（2026-11-30）

§19 的 L1 把"只有 `xmake.lua` 得到语言支持"记为范围边界。本轮从这个边界出发，不从任何先前结论出发，回答三件事：这条边界是怎么形成的、合不合理；真正在跑的架构是什么样；架构里还有哪些结构性问题。行数口径统一为 `wc -l`。

### 20.1 方法

| 手段 | 做法 | 能回答什么 | 级别 |
|---|---|---|---|
| 文本级可达性 | 按顶层声明名在源码文本里的出现建图 | 入口能否到达某文件 | 文本级；同名会误判为引用，结果偏乐观 |
| 类级字节码可达性 | 解析 `build/classes/kotlin/main` 全部 1911 个 class 的常量池，按真实类引用建图 | 同上，无同名误判 | 语义级 |
| 方法级字节码可达性 | 再解析每个方法的指令，边按真实的 invoke、字段读写、`new`、`instanceof`、catch 类型与 lambda 实现方法建立，虚调用分派到全部子类覆写 | 存活文件里哪些成员只被死代码调用 | 语义级 |
| 包依赖图 | 只用 import 语句建包图，求强连通分量 | 有没有分层，环在哪 | 文本级；import 是精确的 |
| 对照 xmake 源码 | v3.1.2 `core/base/interpreter.lua` 等 | 手写规则是否忠实于 xmake | 文本级 |

可达性的根：plugin.xml 列出的类、`@Service` 标注的轻量服务、全部非语言包的类。两个解析器各自带整文件消费断言（class 文件读到最后一字节，方法代码读到最后一字节），1911 个 class 全部通过。方法级结果经抽查修正了三处会造成假死的建模缺口（嵌类访问私有成员、经本仓库基类间接实现的平台回调、未在 plugin.xml 列出的轻量服务），修正后对死集合做的文本强校验提出的每一条异议都有解释（20.4）。脚本在 `%TEMP%\lua-official-research\scripts\arch_*.py`，不入库。

### 20.2 文件类型边界：怎么形成的，合不合理

机制链：

1. IntelliJ 的文件类型是应用级的，只按文件名或扩展名匹配。插件注册的是 `<fileType name="xmake.lua" ... fileNames="xmake.lua" fileNamesCaseInsensitive="xmake.lua">`（`plugin.xml:78-80`，2026-11-30 时的写法；2026-12-06 起只留 `fileNamesCaseInsensitive="xmake.lua"`，见 25.5），没有 detector；以 `language="xmake.lua"` 为键的扩展点 16 个。所以只有名为 `xmake.lua` 的文件拿到 XMake 语言。文本级
2. 存活的域模型对每个文件预设"整文件是描述域、全局根"（`XMakePsiDomainInterpreter.kt:44-52`）。`DomainState` 的字段是 domain、configurationType、root、region、issues，没有"这个文件是什么角色"。文本级
3. 仓库里有一个角色模型，但完全没接上：`XMakeFileRole`（`PROJECT_DESCRIPTION / INCLUDED_DESCRIPTION / STANDALONE_SCRIPT_OR_MODULE / UNKNOWN`，8 行）、`ExecutionDomain`（7 行）、`XMakeExecutionContextDerivation`（66 行，生产代码零调用者；测试 `testDescriptionExecutionContextProjectionStaysPureAndHasNoConsumer` 把"没有消费者"钉成了预期）。语义级
4. 把一个模块文件当 XMake 文件解析的探针结果：顶层 `import` 报 `API 'import' is not available in description domain`，`json` 被标，`target("demo")` 不报。运行时级

xmake 这边怎么定角色：xmake 没有按文件名定角色这回事。角色由"文件怎么被加载"决定：根 `xmake.lua`、`includes(...)`、`add_subdirs`/`add_subfiles`、`add_plugindirs(...)` 加载进来的都是描述文件，在同一个全局环境里执行（`interpreter.lua:1817/1973/1980`、`project.lua:197`，见 19.1）；`import` 加载的是沙盒里的脚本模块。按名的规则有两条，都指向"工程描述文件"：工程根文件叫 `xmake.lua`（`main.lua:84`）；原生模块目录用 `xmake.lua` 声明自己的构建，xmake 读它的内容匹配 `add_rules("module.binary")` 或 `module.shared`（`core/sandbox/modules/import/core/sandbox/module.lua:122-130`，IDE 的 `ModuleFileFinder` 用同一条正则）。除此之外文件名不决定角色：`includes("build.lua")` 里的 `build.lua` 与 `xmake.lua` 是同一种东西。

| 视角 | 判定 | 理由 |
|---|---|---|
| 作为当前阶段的范围 | 合理 | 模型假定"文件就是描述文件"；在这个前提下不扩大文件类型是"宁可沉默、不可出错"的正确选择，扩大了会立刻产生假错误（上面第 4 条） |
| 作为长期架构 | 不合理 | 这条不变量只存在于平台注册和解释器的默认区间两处，没有名字、没有文档、没有守卫；它与 xmake 的语义不一致；设计过的角色模型是死的，说明意图存在，落地时走了捷径 |
| 用户看到的后果 | 缺失而非错误 | 被 `includes` 的普通 `.lua` 没有补全、导航、校验；项目模块文件没有导航与成员提示；两者都不会得到假报错 |

"缺失而非错误"是保守的，但它把一个语义问题藏进了一个平台配置里：读代码的人看不到"为什么只有 `xmake.lua`"，只能从 plugin.xml 猜。

### 20.3 架构地图

分层（按目录与 import 方向）：

```
入口   plugin.xml（16 个以 language="xmake.lua" 为键的扩展点，另有 typedHandler、
       enterHandlerDelegate、declarationProvider 等按 PSI 类型工作的扩展）+ 3 个 @Service 轻量服务
  │
  ▼
L3  xmake/ide/**          81 文件  5,768 行   标注器、补全、引用、参数提示、折叠、格式化、结构视图、导航
L2  intellij/**（门面）    3 文件     426 行   XMakeApi(@Service) : XMakeProjectSemantics，把工程绑进分析
L1  xmake/analysis/**    216 文件 14,211 行   域解释器、事实、分类、解析、类型推断、导入查找、模块导出、API 索引
    xmake/catalog/**      11 文件    666 行   目录契约与快照（XMakeCatalogSource、CatalogSnapshot、XMakeApiCatalog）
    xmake/description/**  37 文件  2,522 行   描述域的纯模型（九成死，20.4）
    xmake/script/**       34 文件  1,606 行   脚本环境的纯模型（近九成死，20.4）
    xmake/language/**      9 文件    189 行   语言、文件类型、文件 PSI、位置值类型
    xmake/modules          1 文件     63 行   ModulePath 值类型
L0  lua/**                86 文件  5,426 行   Lua 语言本体：词法、语法、PSI、词法声明、调用链、可见性
```

IDE 集成部分（`io.xmake.project/run/actions/...`，136 个文件约 14,500 行）与语言包之间只有一个接触点：`io.xmake.project.language.XMakeRuntimeCatalogService implements XMakeCatalogSource`。非语言包里只有这一个文件 import 语言包的类型。文本级。这条接缝是干净的。

数据流（标注器处理一个标识符；补全、引用、参数提示走同一套查询）：

```
LuaIdentifier（L0）
  ▼ XMakeAnnotator.annotate
IdentifierDiagnosticQuery.diagnostics
  ├ IdentifierFactsCache.analyze            键：标识符；依赖：全局 PSI 修改计数、XMakeApi.apiModificationTracker
  │   ├ CallableClassificationAnalyzer      是不是调用，是哪种调用
  │   └ IdentifierClassificationAnalyzer    Lua 局部 / 合成声明 / 描述全局 / 模块或实例类型 / 未解析
  ├ IdentifierValidationAnalyzer.validate   进入 XMakeApiCallValidation，"API 不可用"错误的唯一来源
  └ IdentifierDiagnosticProjection          VALIDATION_ERROR 交标注器；UNRESOLVED_* 交检查
域状态   一切经 PsiDomainContextQuery.stateAt → PsiDomainModelCache（依赖文件自身）→ XMakePsiDomainInterpreter.interpret
目录     XMakeCatalogSource.apiCatalog()（XMakeRuntimeCatalogService 跑 xmake 得到的快照）
         → ProjectApiIndex.currentState（按快照身份缓存）→ ProjectApiModelIndex
```

性质：

| 项 | 结论 | 级别 |
|---|---|---|
| 文件内域状态 | 单一事实源成立：标注、补全、引用、格式化、折叠都经 `PsiDomainContextQuery` 读同一个解释器的结果，缓存依赖文件自身 | 文本级 |
| 未知不报错 | `XMakeApiCallValidation.validate`：目录里查不到的名字直接返回 null（`if (apiModels.isEmpty()) return null`）；目录不可用时依赖目录的诊断全部沉默（本轮修正之前"未解析"检查是例外，见 S7） | 文本级 |
| 知识来源 | API 名、注册类型、取值枚举、参数签名来自运行时目录（`resources/scripts/xmake-api-dump-v2.lua`，主来源是 xmake 自带的 `plugins/show/lists/apis.lua`）；结构规则是手写的，见 20.6 | 文本级 |

目录流水线（`io.xmake.project.language.XMakeRuntimeCatalogService`，非语言包）：

| 项 | 事实 | 出处 | 级别 |
|---|---|---|---|
| 生产方式 | 异步。第一次读取时投递一个请求就返回当前快照；请求经 300 毫秒防抖与合流后在后台执行。标注器与补全从不等待 xmake | `XMakeRuntimeCatalogService.kt:76-98`、`:336` | 文本级 |
| 命令 | `xmake l <临时脚本>`（`resources/scripts/xmake-api-dump-v2.lua`）；失败则回退到 `xmake l -c <注册导出>` 加 `xmake show -l apis --json`；策略目录是 `xmake show -l policies --json` | 同文件 `:125-199` | 文本级 |
| 成功之后 | 内容相同则保留修订号；内容变了修订号加一，`apiModificationTracker` 随之变化，并 `DaemonCodeAnalyzer.restart` | 同文件 `:181-185`；`ProjectApiIndex.kt:155-166`；`CatalogSnapshot.kt:65-76` | 文本级 |
| 不可用从哪来 | 没有构建配置或解析不到工具链：直接返回，状态不变，没有日志也没有通知；xmake 启动失败或版本拒绝：只记一个失败类型和一条 info 日志。语言包与目录服务里没有任何通知代码 | 同文件 `:100-119`、`:226-245`；`grep Notification` 为 0 处 | 文本级 |
| 刷新触发 | 首次读取；工具链或工程目录变化；任意 `xmake.lua` 的创建、删除、改名、内容保存。没有定时器，没有版本比对 | `XMakeInfoManager.kt:99-129`、`XMakeProjectFile.kt:26-41` | 文本级 |
| 兜底 | 没有内置的 API 或策略目录。唯一的数据文件是 `xmake-api-docs-signatures.json`（文档签名），不论目录状态都加载 | `src/main/resources` | 文本级 |

状态与缓存：

| 缓存 | 键 | 失效依赖 |
|---|---|---|
| `PsiDomainModelCache`，域模型 | 文件 | 文件自身 |
| `IdentifierFactsCache`，标识符事实 | 标识符 | 全局 PSI 修改计数、`apiModificationTracker` |
| `ImportLookupCache`，导入查找 | 文件 | 文件、全局 PSI 修改计数、`apiModificationTracker`、VFS 结构修改 |
| `DescriptionFiles`，include 图 | 文件 | 全局 PSI 修改计数、VFS 结构修改 |
| `LocalModulePsiExportCache`，模块导出 | 模块文件的 PSI | 全局 PSI 修改计数、`apiModificationTracker` |
| `ProjectApiIndex.cachedState`，API 索引 | 每个实例 | 目录快照的身份或修订号，每次访问时比对 |
| `XMakeApiDeclarationService.cachedState`，合成声明索引 | 工程 | 目录修改计数 |

没有静态缓存持有 `Project` 或 PSI。include 加载本身不缓存：walk、引用解析、域解释器三处各自重算；模块文件定位与导出提取按视图重算，没有跨视图缓存；非 `xmake.lua` 的模块文件每次新建临时 PSI，缓存对它们不生效（19.5 L7）。文本级

### 20.4 死模型有多大

三种量法（`io/xmake/lang` 主代码 478 个文件 30,877 行）：

| 量法 | 死文件 | 死行 | 说明 |
|---|---:|---:|---|
| 文本级 | 83 | 5,715 | 严格子集；`ScriptEnvironmentMutationReducer.kt` 等被同名误判为活 |
| 类级字节码 | 90 | 6,629 | 89 个被标记，其中 `ImportLookupCollectionMaps.kt` 只含一个 inline 函数，是假死；另有 2 个文件只经一个没有存活生产者的变体被触达（下文） |
| 方法级字节码 | 100 | 7,064 | 101 个被标记，扣除同一个 inline 假死文件；另有 209 个存活文件里约 1,031 行成员只被死代码调用 |

方法级口径下语言主代码 9,083 个方法里 4,387 个（48%）从入口可达。按层：

| 层 | 文件 | 死文件 | 行数 | 死行 | 占比 | 存活文件里的死成员行 |
|---|---:|---:|---:|---:|---:|---:|
| `lua` | 86 | 3 | 5,426 | 226 | 4.2% | 130 |
| `xmake/analysis` | 216 | 46 | 14,211 | 3,164 | 22.3% | 747 |
| `xmake/description` | 37 | 30 | 2,522 | 2,273 | 90.1% | 7 |
| `xmake/script` | 34 | 21 | 1,606 | 1,406 | 87.5% | 11 |
| `xmake/ide` | 81 | 0 | 5,768 | 0 | 0% | 18 |
| `xmake/catalog` | 11 | 0 | 666 | 0 | 0% | 34 |
| `xmake/language` | 9 | 1 | 189 | 8 | 4.2% | 6 |
| `intellij`（门面） | 3 | 0 | 426 | 0 | 0% | 78 |

整包死掉的有 12 个包：`analysis/context/description`（4/4）、`analysis/context/diagnostics`（2/2）、`analysis/query/completion`（2/2）、`description/hooks`（2/2）、`description/policy`（2/2）、`description/project`（6/6），另有 6 个单文件包（`lua` 根目录的 `LuaDialectProfile.kt`、`analysis/imports/diagnostics`、`analysis/mapping/member`、`analysis/query/call`、`analysis/query/member`、`script/lifecycle`）。`description/scope` 27 个里死 20 个。

死法分三类，处理难度不同：

| 类 | 例 | 特征 |
|---|---|---|
| 没有生产者 | `XMakeResolutionOutcome.SandboxBinding(binding: ScriptEnvironmentBindingAtPoint.Bound)`、`RuntimeCatalogReference(candidate: RuntimeApiCatalogCandidate)`、`DescriptionEntity(identity: DescriptionEntityIdentity)`、`InstanceMember(slot: InstanceMemberSlotIdentity)` | 存活的密封接口里挂着变体，但全部构造点是死代码；变体携带的类型因此"类级可达、方法级全死" |
| 没有调用者 | `XMakeProjectSemantics` 88 个方法节点里 73 个（`findApisByName`、`apiDeclarationModels`、`importVisibility`、`availableTopLevelCallables` 等）；`ProjectApiModelIndex` 55 个里 22 个；`PsiModuleExport.resolveDeclarationElement` 及其 9 个解析辅助函数 | 门面对外提供、IDE 功能从不调用 |
| 没有任何引用 | `RuntimeApiCatalogCandidateProjection.project`、`VerifiedHookReceiverTypeResolver` 的两个 `*FullNames` 函数 | 连死代码都不引用 |

文本强校验对方法级死集合提出的异议，逐条解释：`ImportLookupCollectionMaps.kt` 是 inline（假死，已扣除）；`CallSemantics.kt` 的 `isStructural` 是文件私有函数，与别处同名成员无关；`RuntimeApiCatalogCandidate`、`ImportedModule`、`ImportVisibility`、`DescriptionEntityIdentity`、`InstanceMemberSlotIdentity`、`ScriptEnvironmentBindingAtPoint` 在存活文件里只作类型出现，属于上表第一类。

测试侧对应：469 个测试文件 64,582 行。只引用死主代码类型的测试 25 个文件 2,797 行；混合的 118 个文件 20,593 行（含 3,084 行的 `PureSemanticModelDependencyGuardTest`）。

### 20.5 结构性发现

| # | 发现 | 证据 | 级别 |
|---|---|---|---|
| S1 | 两套模型并存，一套在跑，守卫在保护不跑的那套 | 20.4；`PureSemanticModelDependencyGuardTest.platformNeutralSemanticRoots()` 把 `description`、`script`、`analysis/context` 的死文件列为"必须平台无关"，而真实生产路径 `analysis/facts`、`inference`、`resolution`、`query`、`symbol`、`typing` 不在其列 | 语义级 + 文本级 |
| S2 | 文件角色不变量是隐式的 | 20.2 | 见 20.2 |
| S3 | 包级没有分层：140 个包里有一个 30 个包的强连通分量 | `xmake.analysis.*` → `intellij.project.facade`/`semantics.facade`：17 条包边、19 个文件（分析层依赖 IDE 门面）；`catalog.api` → `analysis.context`：3 个文件；`description.scope` → `analysis.context`：3 个文件；`analysis.query.highlighting` → `ide.highlighting`：1 个文件。`lua → xmake` 为 0 条边，Lua 层封闭成立 | 文本级 |
| S4 | 守卫测试钉的是文件集合与迁移历史，不是行为 | 141 个测试文件 20,889 行（测试代码的 32%）读源码文本或遍历源码目录；61 个文件用 `assertOwnerPackageShape(rootFiles = setOf(...))` 钉每个包的文件集合；108 个文件用 `Class.forName` 断言类的存在或不存在；`BoundaryPaths.main(...)` 的 428 个目标里 188 个指向不存在的路径，只能承载"旧位置必须为空"；守卫列的 14 个"平台无关"根里 5 个目录不存在（`xmake/api`、`xmake/diagnostics`、`xmake/domain`、`xmake/semantics`、`xmake/symbols`） | 文本级 |
| S5 | 规则与常量各写了两遍以上 | 钩子前缀 `on_/before_/after_`：`XMakeDescriptionDomainRules.kt:44` 与 `VerifiedHookReceiverTypeResolver.kt:86`；`"xmake.lua"` 在语言侧有 4 处独立常量（`XMakeFileType.FILE_NAME`、`DescriptionFiles.ROOT_FILE_NAME`、`IncludeFilePattern.PROJECT_FILE`、`ModuleFileFinder`） | 文本级 |
| S6 | 结构入口关键字不与目录交叉校验 | `ConfigurationDomainType` 是手写枚举（6 种 + UNKNOWN），没有测试把它与目录 `descriptionScopeApis` 的前缀集合比对 | 文本级 |
| S7（已修） | 目录不可用时"未解析"检查不沉默：所有 API 调用报 `Unresolved function`，内建模块名作值使用报 `Unresolved variable` | 探针：把目录换成 `Unavailable` 并启用 `XMakeUnresolvedSymbolInspection` 后，`set_version`、`add_rules`、`set_showmenu`、`add_deps`、`set_kind`、`add_files`、`on_load`、`import`、`os`、`path` 全部是 ERROR；目录就绪时只有真正未知的名字被标。API 校验（`XMakeApiCallValidation.kt:81`）与策略标注（`XMakePolicyAnnotationStage.kt:28`）在同一状态下都沉默，唯独这条路径不看目录。修法：没有目录（或目录里一个 API 都没有）就不下"未解析"的结论，规则落在分类器一处（`IdentifierClassificationAnalyzer.classifyWithCallableInfo`），所有消费者共用。修前红、修后绿，见 20.10 | 运行时级 |
| S8 | 目录刷新绑定在 `xmake.lua` 的内容变化上：每次保存都重跑 dump 与策略列表；失败后的重试也只有这一条路 | `XMakeInfoManager.kt:120-129` 收到 VFS 事件后 `invalidateProjectCaches()` 发 `TOPIC`，目录服务收到后 `refreshRequests`；`XMakeRuntimeCatalogService.kt:92-98` 失败后不再自动请求。这样绑的理由是版本拒绝按工程回答（`XMakeInfoManager.kt:189-190` 的注释） | 文本级；耗时未量 |
| S9 | `ProjectApiIndex` 没有共享：5 个创建点，3 个按次新建 | `XMakeProjectSemantics.kt:249`（门面，共享）、`XMakeApiDeclarationService.kt:15`（共享）、`ImportLookupCache.kt:34`（每个缓存值一个）、`ImportCallReturnTypeResolver.kt:19`（每次类型推断一个）、`LocalModulePsiExportCache.kt:18`（每次重算一个）；每个实例首次使用时各自构建一份 `ProjectApiModelIndex` | 文本级 |
| S10 | 域解释器每次解释都计算无人读取的 `includeSelections`，其中含 VFS 目录匹配 | 写入 `XMakePsiDomainInterpreter.kt:135-153`；主代码里 `includeSelections` 只有声明与写入，没有读者 | 文本级 |

### 20.6 手写规则对照 xmake 源码

存活主代码里的手写 xmake 知识：13 处名字集合（65 个字面量，其中 22 个是 Lua 关键字）加 11 处前缀规则。逐条对照：

| 规则 | IDE 位置 | xmake 源码 | 结论 |
|---|---|---|---|
| 函数前缀 `set_/add_/del_/remove_/on_/before_/after_` | `ArgumentSemantics.kt:128` | `interpreter.lua:1756` 同一组 | 一致 |
| 钩子前缀 `on_/before_/after_` | `ScriptRegistrationNames.kt:5` | 同上，注册函数按前缀选择，脚本类 API 落到 script 注册 | 一致 |
| 作用域表键顺序 `set_` → `add_` → `on_` → 裸名，失败报 `unknown %s for %s("%s")` | `ScopeTableKeys.kt:11/17`、`XMakeApiCallValidation.validateScopeTableKey` | `interpreter.lua:1129-1133` | 一致，连报错文本都一致 |
| 结构入口 `target/option/rule/task/toolchain/package` 加 `namespace` | `ConfigurationDomainType.kt:8`（六种内置作用域）、`DescriptionScopeCallClassifier.kt:7/8`（`namespace`） | 作用域种类不集中声明，"第一个带该前缀的 API 定义时隐式注册"（`interpreter.lua:1773-1777`）；`project._load_scope` 用到 root/task/rule/toolchain/target/option/package（`project.lua:394-752`） | 一致。xmake 的 `language` 作用域不在枚举里：它只在工具链与插件的描述文件里有意义，在工程 `xmake.lua` 里出现时 IDE 当普通调用处理，所在域不变 |

结论：手写的部分不多，抽查到的都有源码依据。风险不在今天对不对，而在 xmake 改规则时没有人会知道要同步（S6）。

### 20.7 四轮深挖各多看到了什么

| 轮 | 问题 | 上一轮看不到的原因 | 新看到 |
|---|---|---|---|
| 一 | 文件类型边界是怎么形成的 | 它不在任何单个类里 | 角色假设 + 死掉的角色模型 + xmake 按加载方式定角色 |
| 二 | 到底有多少代码在跑 | 文本级被同名骗了 | 三种量法；按层；三种死法；没有生产者的变体 |
| 三 | 知识从哪来、层在哪里断 | 要同时读 IDE 与 xmake 源码 | 知识来源分层清楚；手写规则忠实；包级无分层；守卫钉的是形状 |
| 四 | 目录不可用时用户看到什么 | 前三轮的测试夹具里目录总是就绪 | S7，用户可见，已修；S8 到 S10 |

### 20.8 判定与建议

判定：**行为层面发现并修复了一个用户可见缺陷（S7，`57b1b230`）**。存活链路的其余部分是保守的（未知不报错、结构规则有源码依据），§19 的结论不变。**结构层面有九个真问题**，按影响排序与建议：

| 优先 | 问题 | 建议 | 决定权 |
|---|---|---|---|
| 1 | S1 死模型 | 删除：先文件级 100 个（编译即可验证安全），再成员级；同步删 25 个只测死代码的测试文件，瘦身混合测试与守卫。另一种选择是明确排期把它接上；两种都比现状好，现状是两套模型并存而守卫保护着不跑的那套 | 用户 |
| 2 | S2 文件角色 | 扩大文件类型之前，先让角色成为存活概念：由可达性推导（根 `xmake.lua`；经 includes/add_subdirs/add_subfiles/add_plugindirs 到达为描述文件；经 import/inherit 或模块目录到达为模块；其余未知），未知角色只给 Lua 功能、不给 xmake 域诊断。做到这一步 `*.lua` 才能安全映射到 XMake 文件类型 | 用户 |
| 3 | S3 分层 | 分析层需要的只是目录查询，接口下沉到 analysis 或 catalog，实现留在 intellij；先清掉 `catalog.api` 与 `description.scope` 对 `analysis.context` 的反向依赖，让 catalog → context → analysis 成为一个方向。做完这一条才有资格谈"纯模型" | 可分步做 |
| 4 | S4 守卫 | 文件集合钉子换成依赖方向断言；清掉 188 个指向不存在路径的目标；让守卫覆盖真实生产路径 | 随 1 一起做 |
| 5 | S8 目录刷新 | 把目录刷新从 `xmake.lua` 的内容变化上解绑，只留工具链、工程目录变化与首次读取；另给失败一个明确的重试策略（现在是失败后只能靠保存一次 `xmake.lua` 来重试） | 用户 |
| 6 | S9 索引多实例 | 门面持有一份 `ProjectApiIndex` 并注入到三处按次新建的使用点；三处本来就在门面或门面的组件之下 | 可分步做 |
| 7 | S5、S6、S10 | 钩子前缀规则合一；`"xmake.lua"` 常量合一；加一个测试把 `ConfigurationDomainType` 与目录的 `descriptionScopeApis` 前缀集合比对；删掉 `includeSelections`（随 1 一起做） | 小改动 |

### 20.9 未覆盖与待验

| # | 项 | 性质 |
|---|---|---|
| M1 | 方法级可达性按类引用与方法引用建图；反射、服务定位等不走字节码的路径按规则补全，未建模的路径只会让结果偏保守（多算活），不会多算死 | 方法的边界 |
| M2 | 死行数按"声明行到下一个成员声明行"划分，只会少算 | 量的边界 |
| M3 | S1 的删除只做了可行性判断（编译依赖），没有实际删除 | 待决定 |
| M4 | 非 Windows 主机、xmake 2.x 同 19.5 L11、L12 | 待验 |
| M5 | 另一个文件变化后，已打开文件的高亮是否自动重算：语言包内没有任何触发，唯一的 `DaemonCodeAnalyzer.restart` 在目录服务里；夹具的 `doHighlighting()` 每次按需重算，量不出真实 IDE 的行为 | 待验（真实 IDE） |
| M6 | S8 的实际耗时、远程工具链（WSL、SSH）下 dump 临时脚本路径是否可达 | 待验 |
| M7 | 策略标注只判 `Unavailable`，不判"就绪但为空"；空的策略目录现实中不出现，未改 | 判定不改 |

### 20.10 验证

| 项 | 级别 | 证据 |
|---|---|---|
| S7 红先绿 | 运行时级 | 三条新测试在改动前的生产代码上失败，报出的正是 `Unresolved function 'set_version'`、`'set_kind'`、`'on_load'`、`'import'` 与 `Unresolved variable 'os'`；修复后通过 |
| `57b1b230` 全量 | 运行时级 | `clean test --no-build-cache`：457 类、2516 tests、0 失败 0 错误（审计前 2513，新增 3） |
| 边界钉子 | 文本级 | 无需改动 |
| 可达性脚本自检 | 运行时级 | 两个字节码解析器的整文件消费断言在 1911 个 class 上通过；方法级结果对四处文本强校验异议逐条有解释（20.4） |
| 受保护文件 | 文本级 | `p1-minimal/xmake.lua` sha256 未变 |

## 二十一、修正轮：把审计发现逐条修掉，并收敛到一个模型（2026-11-30）

§20 列出了十个结构性问题。本轮把它们逐条处理，标准只有一条：最小、精准，即每个概念只定义一次，每个事实只有一个来源，每个依赖只朝一个方向。收敛的做法是删掉重复的表述，不是再加一层。范围是 `550955d9` 之后的 47 个提交，全部在本地，没有推送。

### 21.1 原则与手段

| 手段 | 做法 | 能回答什么 | 级别 |
|---|---|---|---|
| 每步全量 | 每个提交之前 `cleanCompileTestKotlin test --no-build-cache`，强制重编全部测试 | 这次改动有没有破坏任何已有行为 | 运行时级 |
| 终验 | `clean test --no-build-cache` | 同上，从空构建目录开始 | 运行时级 |
| 方法级字节码可达性 | 同 §20.1 的脚本，另有 GHOST 清单：有存活成员却没有存活构造函数的具体类 | 有没有“有状态而无生产者”的变体 | 语义级 |
| 包依赖图 | 只用 import 建包图，求强连通分量 | 层规则有没有违例 | 文本级 |
| 同类扫描 | 21.3 的四路 | 这一类问题还有没有别处 | 文本级，逐个读 |

### 21.2 §20 各发现的处置

| # | 处置 | 提交 | 级别 |
|---|---|---|---|
| S1 死模型 | 先删整文件，再做成员级定点。语言主代码从 478 个文件 30,877 行降到 355 个文件 21,501 行（21.4）；剩下的死成员逐条有归属（21.6） | `074747c1` 起三十余个，`git log 550955d9..HEAD` | 运行时级 + 语义级 |
| S2 文件角色 | 把不变量写明并钉住：`XMakeFileType` 的 KDoc；`testTheXmakeLanguageIsBoundToItsFileNameAlone`（plugin.xml 里 `fileType` 的六个属性、没有 detector）；`testOnlyTheFileNamedXmakeLuaCarriesTheLanguage`（`build.lua`、`modules/hello.lua` 不进入 XMake 语言） | `e823005a` | 运行时级 |
| S3 分层 | 分两步。先把层规则写成测试（十个层，`io.xmake.lang.intellij.project` 在最上层）；再逐条清掉反向依赖：作用域词表下沉到 `catalog.api` 与 `description.scope`（`83961b16`）、高亮词表删掉（`4a19ce38`）、转发层 `ProjectImportComposition` 删掉（`d3d9cc9b`）、工程契约 `XMakeProjectSemantics` 归分析层而组合根 `XMakeApi` 上移（`236a3853`）。门面不再是例外 | `bb6416fb`、`7cdf1a72` 等 | 文本级 + 运行时级 |
| S4 守卫 | 钉文件集合的守卫换成一个 `LanguageArchitectureTest` | `05a120d4` | 运行时级 |
| S5 常量重复 | 工程文件名与钩子规则各定义一次 | `3afd7ab6` | 文本级 |
| S6 目录交叉校验 | 加测试把配置域与 xmake 的注册比对 | `89cea7f8` | 运行时级 |
| S7 | 已修，见 20.10 | `57b1b230` | 运行时级 |
| S8 目录刷新 | 删掉无人执行的目录转换；只在目录内容变化时才重启分析器（原来等价的回答也会重启）。触发策略本身留待决定（21.7 D1） | `e2879514`、`ffa223cc` | 运行时级 |
| S9 索引多实例 | 每个工程一份 `ProjectApiIndex`，注册为服务 | `8fba515c` | 运行时级 |
| S10 | 删除 `includeSelections` | `b7b5dab8` | 文本级 |

顺带修掉一个用户可见的缺陷：同一个模块被 `import` 多次并各起别名时，导航跳到的是第一次 `import`，继承导入还会认领具名绑定的声明；现在每个绑定持有自己的声明（`73953dec`，两条测试修前红、修后绿，运行时级）。

### 21.3 终验时新发现的一类：有状态而无生产者，或有状态而无读者

**现象。** 第一次终验（`4f3aca77`，1493 条全绿）之后重跑方法级可达性，GHOST 清单里有一个不是值类的类：`ModuleExportSurface.Complete`。读完整条链之后，问题比这一个宽，一共四处，是同一类。

**证据链与处置。**

| 实例 | 证据 | 处置 | 提交 |
|---|---|---|---|
| (1) `ModuleExportSurface`（Complete、Partial、Unknown）推导出 `ModuleMemberSurface`（KNOWN、UNKNOWN），再转写到 `ResolvedImportedModuleExports.memberSurface` 与 `ResolvedImportModuleView.memberSurface`/`hasUnknownMembers` | 主代码只构造 Partial 与 Unknown（文本级，grep；语义级，字节码里 Complete 没有存活构造函数）。两个读者对它们回答相同：`InterfaceModuleExportsStrategy` 都按名字找，`toLegacyMemberSurface` 都答 UNKNOWN。于是 `memberSurface` 在生产里恒为 UNKNOWN，`importedReceiverHasMembers` 恒等于“名字是某个导入模块的接收者” | 事实只留 `XMakeType.Module.hasUnknownMembers` 一处：经 `import` 绑定的模块为真，按名字到达的内建模块为假。删掉 surface、enum、两份转写，以及只喂给它们的 `ModuleExport`、`ModuleExportKind`、`LocalModuleExportFacts`；`importedReceiverHasMembers` 改名 `isImportedReceiver` | `9e1ca2f9` |
| (2) `PsiModuleExport.Kind` | 只有一个值 `FUNCTION`，主代码没有读者 | 删 | `408e7d5a` |
| (3) `XMakeDiagnosticKind` 与 `XMakeDiagnosticSource` | kind 六个值里主代码只生产三个；source 与 kind 在仅有的两个构造点逐项锁步，呈现策略却两个都查；`DiagnosticPresentationOwner.NONE` 没有调用者，`diagnosticsFor(owner, ...)` 只是把两个调用者转发一遍 | kind 只留生产的三个值，source 删掉，标注器与检查各拿一个函数 | `11e7bfef` |
| (4) `DescriptionIncludesCallKnowledge` | 两个读者都只问 `is Observed`；`ProvenNotIncludesOrShadowed` 有三个生产点，没有读者把它和 `Unknown` 分开 | 观察者返回观察，或者 null | `bfbd63a0` |

实例 (1) 的事实依据：内建模块的成员表为什么算“完整”。xmake 自带的 `plugins/show/lists/apis.lua` 里 `script_builtin_module_apis` 与 `description_builtin_module_apis` 枚举每个内建模块的全部公开函数（文本级，本机 v3.1.2）；本机 dump 里描述域的内建模块是 11 个（没有 `io`），脚本域是 15 个（运行时级）。所以按名字到达的内建模块，成员表来自目录，是完整的；经 `import` 绑定的脚本模块，IDE 只读到它声明的公开函数，是开放的。

行为保持的两个钉子（运行时级，修改前后都通过）：`testDirectImportUnknownModuleMemberTypoIsNotUnresolved`（import 绑定的模块，未解析的成员不报）、`testKnownModuleMemberTypoIsUnresolvedFunction`（按名字到达的 `path`，未解析的成员报）。这四个提交是删除，没有行为变化，所以没有红先的测试；保证来自编译器对密封类型的穷尽检查和全量测试。

**同类扫描。**

| 路 | 覆盖 | 结果 |
|---|---|---|
| GHOST 清单 | 有存活成员、没有存活构造函数的具体类 | 0（另有 6 个 `@JvmInline` 值类，构造只在装箱时执行，不计） |
| 没有别的文件命名的变体与枚举常量 | 主代码里每个密封层级的变体、每个枚举常量 | 修复前 5 个，即实例 (3)(4)；修复后剩 `LuaPlainCallObservation.Indeterminate`，读后判定合法：`isProvenNonPlainOrShadowed` 对它答 false、对 `ProvenNonPlainOrShadowed` 答 true，`isPlainUnshadowedNameCall` 把 `PlainUnshadowed` 与另外两个分开，三态两两可分 |
| 只被一起读取的枚举常量 | 每次读取都是 `when` 的标签，并且总是和另一个常量同组 | 命中 `ArgumentSemantic.TARGET_NAME`、`OPTION_NAME`、`PACKAGE_NAME`，读后判定合法：`declaredBy` 分别答 `target`、`option`、`package` |
| 对密封层级的全部 `when` 分支 | 主代码里约 110 行分支，逐个读 | 没有两个状态在所有读者处回答都相同 |

局限：后两路是文本级的。第三路看不到声明文件里不带限定名的用法（`ArgumentSemantic` 那次就是这样被标记的），第四路靠人读。

**教训。** 成员级定点回答的是“这个成员是否死”。`Complete` 的成员经 `when` 的虚分派都是活的，所以上一轮把它当作存活模型放过了。GHOST 清单回答的是另一个问题，要和死成员清单一起看。

### 21.4 数字修正（对照 §20）

| 项 | §20 | 现在 |
|---|---|---|
| 语言主代码 | 478 文件 30,877 行 | 355 文件 21,501 行 |
| 按层（文件 / 行） | lua 86 / 5,426；analysis 216 / 14,211；description 37 / 2,522；script 34 / 1,606；catalog 11 / 666；language 9 / 189；ide 81 / 5,768；门面 3 / 426 | lua 79 / 4,849；analysis 159 / 9,606；description 8 / 261；script 6 / 94；catalog 12 / 588；language 8 / 192；modules 1 / 63；ide 80 / 5,689；组合根 2 / 159 |
| 测试 | 469 文件 64,582 行，2516 条 | 语言测试 219 文件 29,402 行，1475 条 |
| 包图 | 140 个包，一个 30 个包的强连通分量 | 125 个包 479 条边，最大的分量 18 个包，全部在 `xmake.analysis.*` 层内；另有 3 个（`lua.psi`）与 2 个（`ide.completion`）两个层内分量 |
| 字节码 | 1911 个 class，9,083 个方法节点里 4,387 个可达（48%） | 1,273 个 class，5,241 个方法节点里 4,178 个可达（79.7%） |
| 自审计以来的净变化（`57b1b230..HEAD`） | | 主代码 283 个文件，+916 / −10,344；测试 361 个文件，+1,172 / −35,803 |

### 21.5 工具更正与盲点

| # | 项 | 更正 |
|---|---|---|
| T1 | Kotlin 增量编译的盲点，本轮遇到两次 | `test` 报 SUCCESS，而一个没有改动的测试文件，其字节码仍引用已经删除的成员，运行时才报 `NoSuchMethodError`。规则：每批改动后先 `cleanCompileTestKotlin compileTestKotlin`，或与 `test` 连跑 |
| T2 | `arch_packages.py` 自带的层规则表早于 21.2 的层规则 | 它还按旧包名找门面，结果为空。权威是 `LanguageArchitectureTest` 的 `LAYERS`，脚本的那一段只作参考 |
| T3 | GHOST 清单原先把值类也计入 | 现在分开计数 |
| T4 | `unused_imports_check.py` 传已删除的路径会崩 | 只传存在的文件 |
| T5 | 补丁脚本的断言 | 同一锚点出现多次时按次数断言。本轮两次因为次数写错在写入之前中止；一次在写入了前面的步骤之后中止（`.declarations` 的数量阈值是估的），需要另写续跑脚本。规则：全部断言放在任何写入之前 |
| T6 | git 三次失误 | 都已纠正并核对：把已暂存的删除传给 `--pathspec-from-file`，报不匹配；用 `;` 串起来的提交只提交了删除，用 `--amend` 补齐；复现红态之后残留 4 个暂存的新增，用 `git rm` 清掉 |

### 21.6 保留项

方法级可达性在终验的构建上剩 21 条、分布在 13 个文件里，每条都有归属：

| 类 | 项 | 理由 |
|---|---|---|
| 测试访问器 | `PsiDomainModelCache.model`；`ArgumentSemanticRegistry.properties`、`rootApis`；`XMakeDeclaredNames.nameApis`；`VerifiedHookReceiverTypeResolver.currentHookApiFullNames`、`verifiedPrimaryReceiverHookFullNames` | 只被测试调用 |
| 测试观察的模型 | `DeclarationTarget` 的 `location` 与 `Target` 的 `name`、`location`、`Module` 的 `path`；`IdentifierResolution.Resolved.symbolId` | 只被数据类的 `equals`、`hashCode`、`toString` 和测试读取 |
| 序列化惯例 | `XMakeLanguage.readResolve` | 平台惯例 |
| 工具的假阳性 | `DescriptionFile.MODULE_DIRECTORY_CALLS`、`mapValuesNotNull`（inline）、`ImportLookupView.read`、`ModuleChildCollector.collectChildModuleNames`、`ApiType` 的 `DefaultImpls` 四条、`DescriptionScopeCall.ConfigurationEnd.scopeId` | 脚本不建模 inline 函数、接口默认实现与 `@JvmName` 后缀 |
| 整文件 | `ImportLookupCollectionMaps.kt`（14 行） | 只含一个 inline 函数，假死 |

字段审计：4 个只写属性，分布在 3 个文件，按决定保留：`DeclarationTarget.Module.location`、`IdentifierResolution.Resolved.origin`、`IdentifierResolution.Resolved.target`、`XMakeDescriptionDomainRules.configurationDomainEndKeywords`。

### 21.7 未修与待决

| # | 项 | 性质 |
|---|---|---|
| D1 | 目录刷新绑定在每次保存 `xmake.lua` 上。实测（运行时级，空工程 `%TEMP%\xmake-dump-timing`，本机 v3.1.2）：dump 1.07 到 1.25 秒，策略列表 0.21 秒，回退用的 `show -l apis` 0.81 秒。失败后的重试只有下一次保存或工具链变化。可选：保持；加大防抖；只在工具链、profile、工程目录变化与首次读取时刷新；按文件角色触发 | 用户决定 |
| D2 | 把 XMake 语言扩到其它 `.lua` 文件。要先有存活的文件角色模型（由可达性推导：根文件；经 `includes`、`add_subdirs`、`add_subfiles`、`add_plugindirs` 到达的是描述文件；经 `import` 到达的是模块），未知角色只给 Lua 功能。现在由守卫钉住“只有文件名匹配” | 用户决定 |
| D3 | `_super`。xmake 对非匿名的继承导入绑定 `_super`（`core/sandbox/modules/import/core/sandbox/module.lua:632`、`:664-666`，文本级），IDE 把继承导入建模为没有接收者（`testInheritImportStaysReceiverless`）。探针没有看到假错，只是 `_super.x` 没有解析与补全 | 用户决定 |
| D4 | 层内强连通分量：18（`xmake.analysis.*`）、3（`lua.psi`）、2（`ide.completion`） | 未动，层规则只约束层间 |
| D5 | 语言层 import `io.xmake.icons.XMakeIcons`，共 5 个文件（结构视图 2、颜色设置页 1、`XMakeFile` 与 `XMakeFileType`） | 不在任何层的清单里。图标对象是插件级资源，是否单独成层待定 |
| D6 | 经 `import` 绑定的内建模块也按“成员表开放”处理，未解析的成员不报。少报而不是误报。目录其实列出了内建模块的全部公开函数，这里可以做得更准 | 精度边界，未改 |
| D7 | `LuaLexicalDeclarations` 的 recovery 默认值 | 平台驱动的边界，未动 |
| D8 | 历史文档里的已删名字（14.7、15.7、`docs/validation/inputs/` 下的两份审计报告） | 当时的记录，未改 |

### 21.8 验证

| 项 | 级别 | 证据 |
|---|---|---|
| 21.3 的四个提交 | 运行时级 | 逐个提交前 `cleanCompileTestKotlin test --no-build-cache`：1480、1480、1475、1475 条，0 失败。减少的 18 条都是只测被删状态的测试 |
| 终验 | 运行时级 | HEAD `bfbd63a0`：`clean test --no-build-cache`，211 个测试类 1475 条，0 失败 0 错误 0 跳过，3 分 20 秒 |
| 可达性定点 | 语义级 | GHOST 0；死声明 21 条、13 个文件，与 21.6 一致；只写属性 4 个、3 个文件 |
| 包图 | 文本级 | 125 个包 479 条边；层规则 0 违例 |
| 受保护文件 | 文本级 | `p1-minimal/xmake.lua` 的 sha256 仍是 `5d342b7502ebe9523437841a7bd341ee824081110ad8dcf7c74acd0be0955cd3` |

## 二十二、待决项处理轮：`_super`、图标层、目录刷新、无环、成员表（2026-12-01）

这一轮处理 21.7 的待决项 D1、D3、D4、D5、D6，并评估“统一完备性闸门”。D2（把语言扩到其它 `.lua` 文件）按用户的决定继续搁置。提交序列（自旧到新）：

| # | 提交 | 内容 | 对应 |
|---|---|---|---|
| 1 | `03253810` fix(xmake): bind an inherited module as _super, as xmake does | 继承导入绑定 `_super` | D3 |
| 2 | `98b45184` refactor(lang): make the icons the bottom layer of the plugin | 图标成为第 0 层，层规则改为全序 | D5 |
| 3 | `23f148b8` fix(project): refresh the catalogs when the build profile changes | 补 profile 触发 | D1 |
| 4 | `5a36fc77` feat(project): add a setting for when the api catalog refreshes | 成因入事件、刷新时机设置、Refresh now | D1 |
| 5 到 10 | `e9dbcebd`、`f3dcce71`、`83f37d72`、`c4301fe9`、`fa2f1ba4`、`8e9fe080` | 六次搬移，清掉强连通分量 | D4 |
| 11 | `69b71e9d` test(lang): keep the xmake packages free of import cycles | 无环守卫 | D4 |
| 12 | `ace8811c` test(xmake): pin silence until the catalog knows an api | 钉住目录闸门 | 22.6 |

### 22.1 `_super`（D3）

xmake 的规则（`core/sandbox/modules/import/core/sandbox/module.lua`，文本级）：`:544` 导入名取别名或模块名；继承分支 `:633` 把导入名改写为 `_super`；`:664-666` 非匿名时才写入作用域。运行时级复核（`xmake lua` 跑 `scripts/probe_super.lua`，v3.1.2）：

| 语句 | `_super` | `json` | `j`（别名） |
|---|---|---|---|
| 任何导入之前 | nil | nil | |
| `inherit("core.base.json")` | table | nil | |
| `import("core.base.semver", {inherit = true, anonymous = true})` | 保持前一个 table | | |
| `import("core.base.semver", {inherit = true, alias = "j"})` | table | | nil |

三条事实：继承导入只绑 `_super`，不绑模块短名；别名在继承下被忽略；匿名时什么都不绑。`_super.encode`、不带限定的 `encode` 都是 function。

改动只有一处规则（`PsiImportBindingProjection.kt` 的 `bindingName`：匿名为空，继承为 `_super`，否则别名或短名），解析、补全、导航、类型推断全部沿原有的接收者机制生效。翻转的测试（原来钉的是“继承不绑定接收者”）：

| 文件 | 现在 |
|---|---|
| `ImportInheritedExposureTest` | `testInheritBindsTheModuleAsSuper`、`testAnonymousInheritBindsNothing`、`testInheritIgnoresTheAlias`、`testALaterInheritRebindsSuper`（后者钉住“后者胜”，与 `ImportBindingDestinationIndex` 的 `primary = candidates.last()` 一致） |
| `XMakeImportedBindingReferenceTest` | `_super.encode({})` 的引用解析到 `import(..., {inherit = true})` 与 `inherit(...)` 两处调用 |
| `XMakeUnresolvedSymbolInspectionAnalysisTest` | `testInheritedModuleIsReachedUnqualifiedAndAsSuper`；`json` 仍报 Unresolved variable |
| `XMakeCompletionContributorTest`、`XMakeCompletionContextIntegrationTest` | 补全列出 `_super`；`_super.` 列出模块函数 |
| `XMakeProjectSemanticsVisibleModuleTest`、`IdentifierTypeInferenceTest`、`PsiScriptImportCallParserTest`、`PsiImportBindingProjectionTest`、`ImportBindingDestinationLookupTest` | 各自把 `_super` 那一半翻过来 |
| `IdentifierClassificationIntegrationTest` | 删掉一条与 `IdentifierTypeInferenceTest` 重复的测试 |

红态：改测试后 12 条失败，全是 `_super` 不解析；改规则后全绿。用户可见变化：`inherit(...)` 之后 `_super.xxx` 有解析、补全、导航与类型；`json` 这类短名照旧不绑定。推论（语义级，待验）：继承来的模块现在也按路径可见（`core.base.json.encode({})`），与普通 `import` 同一条规则。

### 22.2 图标层（D5）

`io.xmake.icons` 只剩 `XMakeIcons`，成为 `LAYERS` 的第 0 层；`XMakeIconProvider` 与 `XMakeProjectViewNodeDecorator` 移到新包 `io.xmake.project.view`（两者都是 `xmake.lua` 在树里的外观），plugin.xml 的两个 `implementation` 随改。描述文件 FQN 对构建产物（字节码级）：`build/classes/kotlin/main/io/xmake/project/view/` 下有这两个类，`io/xmake/icons/` 下只剩 `XMakeIcons.class`；`testTheDescriptorNamesClassesThatExist` 以新名字通过。

层规则同时改为全序：插件的包若不在任何层，则排在所有层之上（`rankOf`）。这样“语言层 import 一个不在层里的插件包”也被抓住，D5 正是这种边：在旧树上按新规则模拟，命中 5 条（语言层 5 个文件 import `io.xmake.icons.XMakeIcons`）加 1 条（`XMakeProjectViewNodeDecorator` import `io.xmake.native`）。红态实测只报后者那 1 条：图标入层之后，前 5 条变成合法的第 0 层依赖。

### 22.3 目录刷新（D1）

缺陷（运行时级）：切换 profile 后目录不刷新，`XMakeRuntimeCatalogService` 只订阅 `XMakeInfoManager.TOPIC`，而 profile 事件只让 info manager 重新探测。dump 走 `withProfileCommands(profile)`，profile 决定哪个 xmake 来答、带哪些选项。

| 提交 | 改动 | 红态 |
|---|---|---|
| `23f148b8` | 服务订阅 `XMakeBuildProfileManager.TOPIC`；`requestRefresh()` 成为公开入口（设置页的 Refresh now 用它）；首次读取走同一入口 | 接线之前 `testAsksAgainOnEveryChangeByDefault` 期望 4 次实得 3 次（profile 事件没有触发） |
| `5a36fc77` | `XMakeInfoManager.Listener.cachesChanged(change)` 带成因（`XMakeInfoChange`：TOOLKIT、PROJECT_DIRECTORY、PROJECT_SCRIPT），两个失效函数按意图命名并带成因；`XMakeSettings.State.catalogRefreshTrigger`（`EVERY_CHANGE` 默认，`EXCEPT_SCRIPT_CHANGES`）；设置页 IntelliSense 组的下拉框与 Refresh now；`ImportLookup.kt` 旁顺手清掉一段无主的 KDoc | 同一次红态里 `testAsksAgainWithoutFollowingAnXmakeLuaChangeWhenToldSo` 期望 0 次实得 1 次（第二种时机下保存脚本仍触发刷新） |

行为矩阵（`XMakeRuntimeCatalogServiceTest`、`XMakeInfoManagerTest`，运行时级）：

| 入口 | EVERY_CHANGE | EXCEPT_SCRIPT_CHANGES |
|---|---|---|
| 首次读取 | 刷新 | 刷新 |
| 工具链变化 | 刷新 | 刷新 |
| 工程目录变化（两个 topic） | 刷新 | 刷新 |
| 描述文件变化（VFS 事件；2026-12-06 起的规则见 25.2：名为 `xmake.lua` 的文件的任何事件，xmake 上次加载的 `.lua` 文件被保存，这些文件所在位置上 `.lua` 文件或含它的目录出现、移动、改名、删除） | 刷新 | 不刷新 |
| 其余 `.lua` 文件被保存（既不是 `xmake.lua`，也不在上次加载的文件里） | 不刷新 | 不刷新 |
| profile 变化 | 刷新 | 刷新 |
| Refresh now | 刷新 | 刷新 |

三条过程中的事实：

- 测试框架在同一个测试类里复用 project 对象（运行时级：两个测试方法里 `System.identityHashCode(project)` 相同，light service 也同一个），所以 project 级服务的状态会跨测试方法泄漏；触发器测试各自显式设置。
- VFS 事件在后台线程到达 info manager，`ProjectEvents.publish` 因此走 `invokeLater`；测试要泵事件队列直到公告到达。一次保存产生两个事件批（创建与内容变化），公告两次，服务的 conflated 通道合并为一次刷新。
- 序列化：`util-8.jar` 的 `XmlSerializerImpl.convertToString` 写枚举用 `toString()`，读回时与各常量的 `toString()` 比较（字节码级），所以枚举不能覆写 `toString()` 做显示文案，文案放在设置页的渲染器里。测试 JVM 里独立调用 `XmlSerializer.serialize` 对任何 bean 都写出空元素（连平台自己的类也是），不能用来验证持久化；真实 IDE 写出的 `.idea/xmake.xml`（本机十余个工程）里 `XMakeSettings` 的属性以 `<option name=... value=.../>` 落盘，新属性走同一条路（文本级，重启后保留与否待用户在真实 IDE 里看一眼）。

### 22.4 无环（D4）

守卫 `testTheXmakePackagesImportOneAnotherInNoGroup` 覆盖整个 `io.xmake.lang.xmake.**`，`lua.psi` 除外（它的块之间经 `processDeclarations` 互相解析声明，是平台契约）。红态（割边之前）：18 个包一组；中间红态：`ide.completion.context` 与 `ide.completion.member` 两个包一组。

| 边 | 处理 | 提交 |
|---|---|---|
| `script.imports -> imports.lookup`（解析器产出 lookup 包里的 `PsiModuleImport`） | `PsiImport.kt` 搬到 `script.imports` | `e9dbcebd` |
| `symbol.visible -> symbol.visible.synthetic`（`VisibleSymbol` 包装 `XMakeSyntheticSymbol`） | 模型搬到 `symbol.visible` | `f3dcce71` |
| `imports.lookup <-> imports.lookup.cache` | 入口 `ImportLookup` 上提到 `imports` | `83f37d72` |
| `catalog <-> resolution.selector`，`resolution.selector -> {project, resolution.member, symbol.visible, symbol.visible.resolution}` | 模型 `QualifiedApiSelector` 下沉到 `resolution`；解析函数与 `QualifiedApiLookup` 进 `resolution.identifier`；`selector` 包消失 | `c4301fe9` |
| `modules -> {imports, imports.lookup, imports.lookup.path}` | `ProjectModuleVisibilityComposition` 与 `VisibleModuleLookup` 进 `project` | `fa2f1ba4` |
| `ide.completion.context <-> ide.completion.member` | 上下文模型从检测器里提出来成为 `context` 包的顶层类型；检测器与 `CompletionLookupContextResolver` 进 `ide.completion` 根包 | `8e9fe080` |

原计划的割集里有一条 `description.project -> modules`（`IncludeFilePattern` 为 `@builtin/` 找 xmake 安装目录）没有动：前五步做完后它不再在环里，没有第二个理由去动它。终态：`xmake.**` 无环，唯一分量是 `lua.psi` 的 3 个包。

### 22.5 成员表闭合（D6）：前提被证伪，未改

21.7 的 D6 说“目录其实列出了内建模块的全部公开函数，这里可以做得更准”。运行时级探针（`scripts/probe_module_values.lua`，对 dump 列出的 151 个模块逐个匿名导入并列出公开的非函数键）：138 个载入，13 个载入失败，**公开的非函数成员 322 个**。例子：`core.base.json` 的 `null:userdata`、`purenull:table`；`core.base.socket` 的 `IPV6:number` 等 11 个常量；`devel.git` 的 `clone:table` 等 19 个子模块；`core.base` 暴露 39 个子模块表。

dump 的 `script_builtin_module_apis` 与 `script_extension_module_apis` 只列函数键。因此“目录列出了的成员就是全部成员”为假：按它闭合成员表，`json.null`、`socket.IPV6`、`git.clone.xxx` 这类写法会被报成未解析，而调用一个带 `main` 的子模块表（import 给它设了 `__call`，`module.lua` 的 "bind main entry"）也是合法的。原计划的规则（索引里函数数不小于 1 即闭合）会制造误报，回归红线不允许，所以没有实施。

精确的做法是让 dump 也列出公开的非函数成员及其类型（探针的全部工作量约 865 毫秒，与 dump 本身的 975 毫秒同量级，增量很小）：名字在函数表里是函数调用，在值表里且类型不是 table 则调用必错，是 table 则可能可调用而保持沉默，两边都不在才报未解析。这要改 dump 脚本、解码器、`XMakeApis`、索引与 `ResolvedImportedModuleExports` 一条链，是 dump 契约的扩展，留给用户决定。

### 22.6 统一完备性闸门：评估后不建

否定诊断只有一个产生点（`IdentifierDiagnosticProjection`，文本级：`XMakeDiagnostic(` 的构造只在这里出现两次），未解析状态只由 `IdentifierClassificationAnalyzer` 赋值。每条否定判断各自依赖的知识与守卫：

| 否定判断 | 依赖的知识 | “不知道就不报”的守卫 |
|---|---|---|
| Unresolved variable / function | 运行时目录就绪 | `classify`：`isApiCatalogReady` 为假时降为 neutral |
| 成员调用 `m.x(...)` | 成员表完整 | 接收者类型未知或 `hasUnknownMembers` 时不报 |
| 嵌套限定符 | 可见模块集合 | `isUnknownVisibleModuleFunction` |
| API 不在该作用域 | 名字在目录里 | `apiModels.isEmpty()` 与 `registration == UNKNOWN` 时不报 |
| 作用域表的未知键 | 该作用域的 API 清单 | `apiNames.isEmpty()` 时不报 |

完备性是逐问题的（目录、名字、成员、枚举各一层），每条判断在自己提问的地方陈述条件；唯一的横切条件（目录就绪）已经只在 `classify` 一处。再建一个“统一闸门”对象只会把这些条件抄到第二处。评估中发现的缺口是这条横切条件没有任何测试钉住：`ace8811c` 补上 `testNothingIsUnresolvedWhileTheCatalogKnowsNoApi`（发布空目录后 `set_kindx`、`unknown_thing` 都不报），红态（临时去掉闸门）报 `[Unresolved function 'set_kindx', Unresolved function 'unknown_thing']`。

### 22.7 数字与验证

| 项 | 级别 | 证据 |
|---|---|---|
| 终验 | 运行时级 | HEAD `ace8811c`：`clean test --no-build-cache`，213 个测试类 1485 条，0 失败 0 错误 0 跳过，1 分 54 秒；12 个提交每个提交前 `cleanCompileTestKotlin test --no-build-cache` 全绿 |
| 语言层主源码 | 文本级 | 356 个文件 21543 行（对照 21.4：355 个、21501 行）；自 `986d708d` 起 52 个文件 +288/−161，测试 27 个文件 +396/−180 |
| 包图 | 文本级 | 126 个包 470 条边；层规则 0 违例（`LanguageArchitectureTest`）；`xmake.**` 无环，`lua.psi` 3 个包一组 |
| 可达性定点 | 语义级 | 字节码 1278 个类，方法节点 5241、存活 4178（与 21.4 相同：搬移与新增没有带来死方法）；GHOST 0；只写属性 4 个、3 个文件，与 21.6 一致 |
| 分支检查 | 文本级 | 12 个标题都不超过 72 字符；`git diff --check` 空；改动过的 Kotlin 文件未用 import 为 0 |
| 描述文件 | 字节码级 | 22.2 的两个类对构建产物 |
| 受保护文件 | 文本级 | `p1-minimal/xmake.lua` 的 sha256 仍是 `5d342b7502ebe9523437841a7bd341ee824081110ad8dcf7c74acd0be0955cd3` |

过程中的两次 git 手术都已纠正并核对：一次 `git add --pathspec-from-file` 的路径写在一行而失败，其后的提交只含改名（用 amend 补齐）；两次 fixup 都用 `--autosquash` 折叠，折叠前后树的哈希相同，`git log` 无 `fixup!` 残留。

## 二十三、用户可见诊断的清点与语料取证（2026-12-01，12-02 补证并更正）

用户定的规则：少报，不误报；哪些诊断该让用户可见、哪些不该，要有据可查。这一轮先把 `xmake.lua` 里能产生红线的入口数清，再用真实文件取证，修掉取证暴露的误报。提交序列（自旧到新）：

| # | 提交 | 内容 |
|---|---|---|
| 1 | `a8d195f5` fix(xmake): keep a builtin module from being judged as an API | 内建模块根名不再按同名 API 判定 |
| 2 | `2e5569b4` fix(lang): parse a call through a name's suffixes as one call | 语法分析器的谓词越过名字的后缀 |
| 3 | `7e7b71a9` fix(project): read the dump JSON as a line, not a character count | dump 的 JSON 取前缀行后的整行，不按字节数截字符 |
| 4 | `992f9ee8` perf(xmake): find the module search roots once per process | 模块搜索根每进程找一次 |
| 5 | `09b9fee0` fix(xmake): stay silent in a file the IDE cannot judge | 无法判定的文件不判 |
| 6 | `f0cd2b3a` docs(xmake): record the diagnostic inventory and corpus evidence | 本节第一版 |
| 7 | `2bc13413` fix(xmake): document the API a completion entry offers, not its namesake | 悬停文档取补全条目自己的 API |
| 8 | `26ff1c88` fix(xmake): tell the platform and language files by their scope entry | 未建模种类改成显式清单，加安装目录规则 |
| 9 | `e61d34a3` perf(xmake): read a module's exports once per state of the file | 模块导出按文件状态读一次 |
| 10 | `a30aeb65` fix(xmake): tell the theme files by their scope entry | `theme` 补入清单，`addon` 明确不在 |
| 11 | `d345d8a1` test(project): pin the catalog refresh trigger's stored form and page | 刷新触发设置的存储形式与设置页落成测试 |

### 23.1 清点（文本级）

> 2026-12-11 更新：本地检查 `XMakeUnresolvedSymbol` 已删除，未解析与校验合并到注解器同一通道，二者都使用 `GENERIC_ERROR` 的标准错误波浪。下表按当前代码更新；历史小节里的旧类名保留为当时的记录。

产生编辑器里诊断的入口只有两个（`plugin.xml`）：一个注解器 `XMakeAnnotator`、语法分析器。`registerProblem`、`newAnnotation(`、`marker.error`、`PsiErrorElement` 在主源码里的出现点全部归到这两个入口，共 10 种文案。词法层的 `XMAKE_LUA_BAD_TOKEN` 是 token 着色，不是 annotation，不在这张表里。

| 文案 | 产生点 | 级别 | 依赖的知识 | 知识不全时 |
|---|---|---|---|---|
| 语法错误（`<missing ...>`、`mismatched input ...`）| ANTLR 语法 | ERROR | Lua 语法 | 不适用 |
| `expected '=' or call arguments` | `LuaParseTreeToPSIConverter` | ERROR | Lua 语法 | 不适用 |
| `Unresolved function 'x'` / `Unresolved variable 'x'` | 注解器，状态由 `IdentifierClassificationAnalyzer` 赋值 | ERROR（与校验同一 `GENERIC_ERROR` 装饰） | 完整的运行时目录 | 目录未就绪、文件不可判定、所在语句含语法错误时沉默 |
| `API 'x' is not available in <域>. Available in: ...` | 注解器 `XMakeApiCallValidation.validate` | ERROR | 目录里的名字与域、作用域模型 | 名字不在目录、注册未知、是局部量或导入绑定或全局或内建模块、文件不可判定时沉默 |
| `unknown <键> for <类>("名字")` | `validateScopeTableKey` | ERROR | 该作用域类的 API 清单 | 清单为空、文件不可判定时沉默 |
| `Unmatched 'x_end'; current domain is ...` 等结构问题 | `PsiDomainContextQuery.stateAt` | ERROR | 结构（`x(...)` 与 `x_end()` 配对）| 不适用 |
| `Label 'x' is not visible in this block or function` | `LuaLabelValidation` | ERROR | Lua 标签作用域规则 | 不适用 |
| `goto 'x' jumps into the domain of local 'y'` | `LuaLabelValidation` | ERROR | Lua 5.4 规则 | 不适用 |
| `Label 'x' conflicts with visible label 'y'` | `LuaLabelValidation` | ERROR | Lua 规则 | 不适用 |
| `Unknown Xmake policy 'x'` | `XMakePolicyAnnotationStage` | WARNING | `xmake show -l policies` 的清单 | 清单不可得时沉默 |

语义错误与语法错误现在共用平台的 `ERRORS_ATTRIBUTES`；未解析名字不再使用 `LIKE_UNKNOWN_SYMBOL` 的红字样式。平台自带而非插件的：URL 上的 `Open in browser`（INFORMATION）、注释里的 TODO/FIXME（INFORMATION）。拼写检查在测试 JVM 里（2344 个文件加一条探针）没有产生任何 TYPO 高亮。

### 23.2 语料取证（运行时级）

语料 2546 个真实 `xmake.lua`：xmake-repo 的包配方 2186 个、xmake 安装目录 325 个、本机工程 35 个。目录不用测试夹具，用本机 xmake 3.1.2 现取（`xmake lua xmake-api-dump-v2.lua` 与 `xmake show -l policies --json`），经插件自己的解码器发布。脚手架是测试树里的临时类，跑完即删，源码留在研究目录 `scripts/CorpusDiagnosticsScratchTest.kt`。为对比，基线跑完前 2344 个文件（包配方全部、安装目录 158 个）后停止，原因是大文件太慢（见 23.4）。

基线：555 条 ERROR，分 6 类，其中真报 4 条：

| 类 | 条数 | 判定 | 依据 |
|---|---|---|---|
| `os`、`table` 被判成同名脚本 API | 379 | 误报 | 探针：描述域里 `type(os)`、`type(table)` 都是 table；`target()` 内 `os.projectdir()`、`table.concat` 被 xmake 正常加载 |
| `platform(...)` 及其作用域 API（`set_formats`、`set_archs`、`set_menu`、`set_sourcekinds`）| 156 | 误报 | xmake 把这些文件整体加载成一个作用域（`core/platform/platform.lua:465` `interp:make("platform")`，`core/language/language.lua:279`），没有目录列出其 API |
| `import`、`require` 出现在文件根部 | 11 | 误报 | 这些 `xmake.lua` 是 xmake 的脚本模块（`modules/package/tools/xmake.lua`、`core/base/xmake.lua`）|
| `expected '=' or call arguments` | 5 | 误报 | 合法 Lua：`os.dirs(path.join(...))[1]` |
| `find_package` 在描述根部、`raise` 在 package 作用域、`add_deps` 在脚本域 | 4 | 真报 | 探针：`DESC raise=nil find_package=nil`，`SCRIPT add_deps=nil` |

### 23.3 逐类修复

**内建模块根名**。`validate` 按简单名 `findApisByName("os")` 查到 `core.platform.platform.os`（脚本域），`table` 查到 `core.base.text.table`，于是报“不可用”。修法：名字是当前域可见的内建模块时不是 API 调用（`isBuiltinModule`）。红态：`testABuiltinModuleIsNotJudgedAsTheApiThatSharesItsName` 报两条 `API 'os'`、`API 'table'`。

**语法分析器**。`prefixexp` 的谓词 `IsFunctionCall` 只看名字后面的一个记号：`t.f(x)[i]` 里 `t` 后面是 `.`，于是走“无调用的名字”那一支，解析成 `t.f` 加一条新语句 `(x)[i]`，语句落进编辑器恢复规则 `invalidExpressionStatement`。修法：谓词改名为 `StartsNoCall`，越过名字自己的 `[...]` 与 `.name` 后缀再看是否跟着调用的开头。红态：`local a = t.f(x)[i]` 有 1 个错误元素；61 种形状的探针修复前 5 种误报，修复后 0 种。

**dump 分帧（更正第一版的结论）**。第一版写的是：Windows 的 xmake 以文本模式写标准输出，每行以 `\r\n` 结尾，`parseOutput` 在前缀行后固定跳过一个字符，取到 `\n{...` 少了末尾的 `}`，解码失败后服务退回旧的双通道清单。端到端验证之后，这个结论不成立，提交也改了名（原 `7addcaa8 fix(project): read the dump frame by its line on Windows`，改写后为 `7e7b71a9`，其后各提交的哈希随之改变，`git range-diff` 逐提交一致）。事实如下。

运行时级（`DumpChannelScratchTest`：测试 JVM 里走真实的 `withProfileCommands` 与 `XMakeCommandProcessHandler`，对本机 xmake 3.1.2 跑插件自带的导出脚本）：

1. xmake 的原始输出带 `\r`。同一条命令重定向到文件、接到管道，`\r` 的个数相同（各 4 个）。
2. 插件交给 `parseOutput` 的字符串里没有 `\r`（148419 个字符，`\r` 为 0 个）。机制是文本级的：平台 `util-8.jar` 里 `com.intellij.util.io.BaseOutputReader.processInput` 的字节码按行转发进程输出，`\n` 之前的 `\r` 直接丢弃。
3. 所以旧的 `parseOutput` 在真实通道上一直能解析。第一版把“重定向到文件的输出”喂给解码器，把文件里的 `\r\n` 当成了通道的输入。

这次提交修掉的是另一个真实隐患。`DUMP_V2_LEN` 数的是字节，dump 里一旦有非 ASCII 文本，JSON 的字节数就多于字符数，旧代码按字节数截取字符，越过 JSON 行尾把后面的诊断文字也截了进来。非 ASCII 会从哪里来：`module_directories` 列的是本机目录（待验：用户目录含非 ASCII 字符时才会出现，本机没有这样的环境，未在真实 xmake 上复现）。修法：前缀行后的整行就是 JSON，长度按字节核对（ASCII 时字符数等于字节数，否则字符数不多于字节数）；`\r\n` 顺带容忍。红态（旧的 `parseOutput`）：`expected:<["é","é"][]> but was:<["é","é"][ w]>`。

端到端结果：`parseOutput` 与解码都是 `Success`，版本 `3.1.2+HEAD.5d21e9daf`；通道抓到的 JSON 与此前 shell 重定向抓到的按无序内容比较，除计时数字 `elapsed_sec` 外全部相同（键序与列表序随 Lua 表的遍历顺序变化）。两套目录的对比结论不变：dump 与旧清单的 7 个名字清单逐项相同，dump 多出 438 条运行时注册、574 个签名、17 个平台枚举、11 项值检查。

**性能**。剖析（采样 3.6 千次）显示冷高亮 42% 的时间在 `XMakeModuleSearchEnvironment.findXMakeInPath`：每次查模块都重走 PATH、探测目录，JDK 25 的 `File.exists` 对不存在的路径在内部抛 `NoSuchFileException` 并调 `FormatMessage`。修法：搜索根每进程找一次（输入是进程启动时的环境）。ffmpeg 的配方冷高亮由 55.8 秒降到 33.7 秒。

其余时间在 `LocalModuleTextPsiParser.parse` 与 `LuaPsiVisibleLeaves`：项目外模块的导出，文件里每个标识符都重新解析一遍。修法：导出按“模块文件的内容、目录的版本”缓存（`CachedValue` 依赖 VFS 时间戳与打开文档的 `modificationStamp`），项目内模块的 PSI 缓存也只依赖本文件与目录，不再依赖整个 PSI 树。ffmpeg 的配方：冷 55.8 秒到 5.6 秒，空编辑后 11.3 秒到 1.4 秒，热 12 毫秒。

**不可判定的文件**。两条规则，都归到 `UnjudgedDescriptionFiles`，检查与未解析分类两处共用。

规则（a）：文件根部（不在另一个调用或函数体里）有 `X("字符串")`，而 `X` 是 xmake 在自己的解释器里定义、并把一个 `xmake.lua` 整个加载成这一个作用域的种类。显式清单三种：`platform`（`core/platform/platform.lua:465`）、`language`（`core/language/language.lua:279`）、`theme`（`core/theme/theme.lua:146`），三处都是 `interp:make(<kind>, true, false)`，文件没有 `<kind>_end`；没有目录列出这些作用域的 API。工程自带的 platform 目录（`add_platformdirs`）和用户自写的主题文件也以这样的调用开头，规则（a）对任意路径成立。

`addon` 不在清单里。xmake 从名为 `addon.lua` 的文件读它（`core/package/addon.lua:48`，`addon._manifestfile`），插件不把那个文件当描述文件。描述文件根部调用 `addon("demo")` 是 xmake 加载时拒绝的（运行时级：`unknown interface: addon(), please check the api name or its scope`），IDE 继续报 `Unresolved function 'addon'`（`testADescriptionIsJudgedWhenItCallsTheNameOfTheAddonScope`）。

第一版规则是“`X("名字")` 与 `X_end()` 成对，而 `X` 不是 IDE 建模的种类”。xmake 自带的 platform、language 文件根本没有 `platform_end()`，复跑语料时暴露，于是改成显式清单（a）并补上目录规则（b）：文件在 xmake 安装目录（`os.programdir()`，即 `XMAKE_PROGRAM_DIR`，否则 PATH 上那个 `xmake` 所在目录）的 `modules`、`core`（xmake 当脚本运行）或 `platforms`、`languages`（整文件一个作用域）之下。

红态：`platform("android") ... platform_end()` 报 5 条；`theme("demo")` 开头的文件报 `API 'theme' is not available`；把 `addon` 放进清单后，描述文件里的 `addon("demo")` 不再被报。真实路径上的证据（运行时级）：`UnjudgedDescriptionFilesTest` 用 `PsiManager.findFile` 只读打开本机安装目录里的真实文件，`platforms/`、`languages/`、`themes/`、`modules/`、`core/` 下 8 个文件 `holds` 为 true，`rules/`、`toolchains/`、`actions/` 下 5 个文件为 false。

**悬停文档**。`XMakeLookupDocumentationTargetsProvider` 原先按简单名另找一个 API，补全列表里的模块名与某个 API 同名时，文档显示的是那个同名的。修法：补全条目自带它提供的那个 API（`ApiCompletionEntry.api`），文档目标就是它。测试：`testAnApiOnOfferIsDocumentedAsTheOneOfferedNotItsNamesake`，`on_load` 里的 `target:add`。

### 23.4 修复后的数字（运行时级）

| 语料 | 文件数 | 修复前 | 修复后 |
|---|---|---|---|
| xmake-repo 包配方 | 2186 | 177 个文件 380 条，其中真报 4 条 | 3 个文件 4 条，全是真报；误报 0 |
| 本机工程 | 35 | `xmake-idea-check` 8 条 `os` 误报 | 只剩 `p5-malformed`、`broken-proj` 里故意写错的真报 |
| xmake 安装目录（复制到夹具后跑） | 325（修复前只跑了前 158 个） | 44 个文件 175 条 | 64 条：模板里 `${FAQ}` 的语法错误 53 条；`core`、`modules` 下脚本的 `require`、`import` 11 条，真实路径上由规则（b）压掉；theme 文件原来的 8 条已消 |
| 耗时，包配方全体 | 2186 | 合计 899 秒，p99 8.2 秒，最大 50.1 秒 | 合计 209 秒，p99 0.98 秒，最大 6.5 秒 |

安装目录这一列的复跑补上了 `actions/build/xmake.lua`：脚手架第一版把名为 `build` 的目录当成构建产物跳过，这个文件此前一次都没跑过；修正后单独跑过，0 条。

终验：代码定稿于 `d345d8a1`，`clean test --no-build-cache`，215 个测试类 1499 条，0 失败 0 错误 0 跳过，1 分 47 秒；每个提交之前各跑过一次全量。

### 23.5 已补上的证明

- dump 通道：见 23.3，真实执行器、真实进程、真实 xmake，在测试 JVM 里跑通。
- 安装目录的文件在真实路径上的判定：见 23.3，仓库内的 `UnjudgedDescriptionFilesTest`，不需要任何人去打开安装目录里的文件。
- 工程自带的 platform 目录：规则（a）按种类认出文件，`testNothingIsJudgedInAFileThatDefinesAScopeKindTheIdeDoesNotModel`。
- 刷新触发设置（`d345d8a1`，`XMakeSettingsTest`）。存储形式是每个属性一个 `<option name="..." value="..." />`，触发器按枚举名存：`<option name="catalogRefreshTrigger" value="EXCEPT_SCRIPT_CHANGES" />`，四个属性全部非默认时读写往返相等。设置页：新建的页面显示项目里存的值；改选后 `isModified` 为真，`apply()` 写回项目状态。变异检查：去掉页面的 setter，`testTheSettingsPageStoresTheChosenTrigger` 失败；让 getter 读默认值，`testTheSettingsPageShowsWhatTheProjectStores` 失败。此前记的“`XmlSerializer.serialize` 在测试 JVM 里写出空元素”不是事实，是 JDOM `Element.toString()` 的显示方式（它从不列子元素）。

### 23.6 已知边界

- 安装目录的模板文件（`templates/**/xmake.lua`，53 个）每份有一行 `${FAQ}`，不是 Lua：xmake 在 `xmake create` 时按文本替换（`actions/create/template.lua:161`），从不把它们当 Lua 加载。Lua 语法分析器在那一行报 `mismatched input '$'`。这是语法分析器对非 Lua 文件的判断，不是 xmake 诊断；没有让语法分析器知道 xmake 的安装布局。用户自写的模板放在字符串外的 `${...}` 同样会报。
- 回调里一条语句没写完时（成员访问后面还没有调用括号，或 `end)` 还没敲）：语法分析器的错误恢复把冒号后的名字以及其后的语句挂到外层的 `on_load(...)` 调用上，这些标识符的作用域状态读成配置域（探针：`raise` 读成 CONFIGURATION）。此时文件本身有真报的语法错误；标识符落在错误恢复里，xmake 诊断不报（10 种形状里只有语法分析器的错误）。代价是那一瞬的悬停与补全按配置域算，补全后恢复正确。没有改语法分析器的错误恢复。
- 测试依赖真实 xmake。把 PATH 里的 xmake 去掉再跑全量，8 条失败：`DescriptionIncludesLoadsTest`、`IdentifierDiagnosticQueryTest`、`XMakeIncludeReferenceTest`、`XMakeUnresolvedSymbolInspectionAnalysisTest` 里的 6 条在基点 `41e5e72b` 就这样，`XMakeModuleSearchStrategyTest`、`UnjudgedDescriptionFilesTest` 的 2 条是本分支加的。CI（`.github/workflows/build.yaml`，ubuntu-latest，不装 xmake）在 `dev` 上的运行是 `:test NO-SOURCE`，因为 `dev` 上没有测试源码。

## 二十四、让语法、模块搜索、文档数据与作用域跟上安装的 xmake（2026-12-03）

用户问的是：当前是否真的没有问题，不同版本的 xmake 会不会出问题，数据到底从哪里来。答案是 API 目录已经跟着工程配置的 xmake 走，但另外四层知识是写死的，换一个 xmake 就会错：语法固定为 Lua 5.4，`global x` 与 `...name` 被报成语法错误（xmake 仓库 2026-03-29 的提交 `f4513cc2` "update to lua5.5"，PR #7437 于 2026-04-01 合入；本机 3.1.2+HEAD.5d21e9daf 的引擎自报为 5.5，运行时级）；模块搜索目录取自 IDE 进程的环境变量与 PATH；文档快照生成自 xmake-docs 2026-11-22 的提交 `1be02635`，没有版本信息；作用域入口写死六种，而 xmake 允许 `includes` 在运行时注册新作用域。

三条原则：xmake 运行时能回答的，都问工程配置的那个 xmake，随 API 目录一起刷新；只有文档才有的数据继续用一份快照，只贴在运行时认识的 API 上，取值类数据只在安装版本不老于快照基线时才用；方言已知时语法严格按该版本判，不做"所有版本写法的并集"，报告未到时按 5.5 解析，到了再重新解析。

提交序列（自旧到新）：

| # | 提交 | 内容 |
|---|---|---|
| 1 | `bdeb1358` feat(project): ask the xmake in use for its engine, layout and scopes | dump v2 新增五个来源，解码与目录快照跟上 |
| 2 | `0fc97966` feat(xmake): resolve the Lua dialect from the xmake in use | 方言由设置或引擎报告决定，设置页 XMake > Lua |
| 3 | `3aeeeb8f` feat(lua): parse each file by the Lua its engine compiles | 一份语法按 `LuaSyntax` 切换，等同每个版本一份 |
| 4 | `97c6dfb6` feat(xmake): parse the files again when the Lua dialect changes | 方言变化后工程里的 `xmake.lua` 与模块导出重新读取 |
| 5 | `cc245301` feat(project): map install layout paths through remote path mapper | 安装布局里的路径经路径映射转成本机路径 |
| 6 | `d3ee0f9f` feat(lang): read module search roots from the project catalog | 模块搜索根按目录里的顺序与集合 |
| 7 | `bea6a07b` feat(lang): resolve builtin includes and install paths from catalog | `@builtin/` 与安装目录判定改读目录 |
| 8 | `bfbc3100` feat(tools): add kotlin docs snapshot generator | 文档快照生成器换成 Kotlin 子工程 |
| 9 | `2f5c9bcf` refactor(tools): drop python docs snapshot script | 逐字节等价之后删除 Python 脚本 |
| 10 | `135eecde` feat(tools): record xmake version baseline in docs snapshot | 快照文件带上版本基线 |
| 11 | `c62463de` feat(xmake): limit documented values to baseline xmake versions | 文档取值与选项键只在版本不老于基线时使用 |
| 12 | `9768e155` test(xmake): check documented enums against real xmake dump | 文档取值对照真实 dump，钉住四处漂移 |
| 13 | `53e7941f` refactor(scope): make configuration domain type a sealed type | 作用域种类从枚举改成封闭类型，内置六种加 `Custom(关键字)` |
| 14 | `cfaaa60a` feat(catalog): add runtime scope kinds and their apis to the model | 运行时给的作用域及其 API 进入模型 |
| 15 | `489e2163` feat(scope): interpret and validate runtime description scopes | 解释器、分类器、补全、缩进、结构视图接入运行时作用域 |
| 16 | `2fc91c92` fix(analysis): limit unknown root call errors to loaded descriptions | 描述没加载成功时未知的根调用沉默 |
| 17 | `b0c9bbed` perf(xmake): find the module search roots once per catalog state | 目录给的搜索根每个目录状态查一次磁盘 |
| 18 | `fbc21409` fix(project): hand a WSL toolkit the script under its mount | 给 WSL 工具包的脚本路径是分发版里的写法 |
| 19 | `13e39796` fix(project): keep what xmake says of itself when it names no api | API 清单全有或全无，引擎、布局、作用域照常保留 |
| 20 | `489e91f1` fix(project): map WSL paths through the distribution, not a guess | 脚本暂存、模型文件、调试目标三处，WSL 路径由分发版回答 |
| 21 | `e25ea344` fix(project): stage the API dump where the build host reads it | dump 与其他脚本一样暂存到工程目录，去掉 Temp 文件与挂载转换 |
| 22 | `c7e9a45a` fix(project): enumerate apis where xmake ships no official list | 没有官方清单的 xmake 按同一逻辑读原始模块，七份清单齐全 |

### 24.1 xmake 与 Lua 侧的事实

**`xmake lua` 先加载工程描述再跑脚本**（源码级，v2.6.1 至 v3.1.3 的 `project.menu()` → `_load_options(true)` → `project._load()`；运行时级：`project._memcache():get("rootinfo") ~= nil`）。所以 dump 脚本可以直接读加载后的描述作用域种类。

**引擎能力用编译探针问**（运行时级）。脚本里用 `load()` 编译七种写法，结果是七个布尔：整除、位运算、goto 与标签、属性、`global` 声明、具名可变参数、`global` 可作名字。本机 xmake 3.1.2+HEAD.5d21e9daf（预发布的 Lua 5.5）七项全真。

过程中纠正了三处凭记忆写错的地方，都改成了以源码或探针为准：

1. Lua 没有复合赋值。第一版探针用 `a &= 3`，七项全假；换成 `a = a & 3` 才是真结果。
2. Lua 5.5.0 的 `luaconf.h` 默认定义 `LUA_COMPAT_GLOBAL`，`global` 是普通名字。`lparser.c` 的 `statement()` 在这个兼容模式下，只有当 `global` 后面是 `<`、名字、`*` 或 `function` 时才当声明：`global = 1`、`global.x = 1`、`global, x = 1, 2`、`function global() end` 都是合法的普通写法，`global function t.f() end` 被拒，`...<const>` 被拒，`global <const> x` 与 `global <const> *` 可编译。于是多了一项能力 `global_as_name`。
3. for 循环的控制变量不是只读的（运行时级）。本机引擎编译并运行 `for i = 1, 3 do i = i end`，数值 for 与泛型 for 都通过，内部函数经上标赋值也通过；`local x <const> = 1; x = 2` 则在编译期被拒。

LuaJIT v2.1 HEAD 的源码有 `& | ~ << >>`，没有 `//`。"有位运算、没有整除"不对应任何一个 Lua 版本。

**模块与安装布局**（运行时级）：`module.directories()` 给出 `import` 搜索的目录与顺序；`@builtin/` 解析到 `path.join(os.programdir(), "includes", ...)`。本机的目录列表是用户目录下的 `.xmake/modules`（不存在时略过）、安装目录的 `modules`、安装目录的 `core/sandbox/modules/import`。

**作用域**（源码级加运行时级）：`api_register_scope(kind)` 注册根 API `kind(...)` 与 `kind_end()`；调用加 `_end`、表形式、函数形式三种入口对所有作用域相同。带 `includes("@builtin/xpack")` 的工程里，`api_definitions()` 的前缀有八种：内置六种加 `xpack`、`xpack_component`；描述加载失败时只有内置六种，`project_description_loaded` 为假（取自 `project._memcache()` 的 `rootinfo`）。脚本取种类的规则：`api_definitions()` 里 `kind.name` 形式的名字，且 `kind()` 与 `kind_end()` 都是根 API。

**运行库取值**（运行时级）：77 个工具链声明的 `get("runtimes")` 合并为 `MD MDd MT MTd c++_shared c++_static stdc++_shared stdc++_static`。

### 24.2 地基：dump v2 的新来源

| 键 | 内容 | 怎么取 |
|---|---|---|
| `engine_capabilities` | 七项引擎能力 | `load()` 编译探针 |
| `install_layout` | 程序目录、程序文件、全局目录、内建 includes 目录、模块目录列表 | `os.programdir()`、`os.programfile()`、`global.directory()`、`module.directories()` |
| `project_scope_kinds` | 工程描述加载后的作用域种类 | `api_definitions()` 的前缀 |
| `project_description_loaded` | 描述是否加载成功 | `project._memcache()` |
| `value_enumerations.runtimes` | 各工具链声明的运行库 | 工具链的 `get("runtimes")` |
| `xmake_version` | xmake 自己报的版本 | 已有，这次带进目录快照 |

解码器对畸形输入逐字段拒绝（`XMakeRuntimeCatalogServiceTest` 里的 `testDumpDecoder…`）；`XMakeApiCatalog.environment` 把它们带给语言支持。红测先行：解码器夹具与畸形输入。脚本里每个来源都包在 `pcall` 里：某个来源在老版本 xmake 上失败时（比如它用的函数在那个版本里不存在）只是这个来源缺席，其余照常。缺席的来源按 24.7 最后一列处理；七份 API 名字清单是全有或全无的（提交 19，见 24.11）。

### 24.3 语法按引擎报告切换

**方言从哪里来**。`ProjectLuaDialect`（工程服务，存在 `xmake.xml`）按顺序取：设置里固定的方言，否则工程配置的 xmake 对引擎探针的回答归约成的 `LuaSyntax`，否则 Lua 5.5 直到报告到达。设置页在 XMake > Lua，一项选择（跟随 xmake 或四个方言）加一行"In use"说明当前生效的是哪个、从哪里来。存储形式是一个 `<option name="luaDialect" value="LUA_5_4" />`，跟随时是无值的 `<option name="luaDialect" />`，两种形式读回都与写入前一致。

**为什么不在 `XMakeSettings` 里**。`LanguageArchitectureTest` 规定插件层只能经 `io.xmake.lang.xmake.catalog` 触及语言支持；`XMakeSettings` 属于插件层，而解析器要读方言。所以设置归语言支持自己，做成 XMake 下面的一个子页。这是与计划的偏差，见 24.8。

**一份语法，按方言开关**。`LuaSyntax` 是七个布尔，`LuaParser.g4` 在版本相关的记号前放语义谓词：`<const>`/`<close>`、`//`、`~` 与二元位运算、`goto` 与标签、具名可变参数、`global` 声明。每个名字位置都过 `IsName()`：`global` 在允许它作名字的引擎上是普通标识符。`global` 作为声明由语法形状区分（后面跟 `<`、名字、`*` 或 `function`），谓词只再判方言是否声明了这个能力。ANTLR 4.13.2 的两条事实（运行时级实验）：左递归的 `exp` 里谓词必须放在递归引用之后；一元备选可以以谓词开头。

效果等同"每个版本一份语法"：`LuaDialectGrammarTest` 用 27 种写法乘四个方言的矩阵，每种写法只在有它的版本起被接受。报告与任何 Lua 版本都对不上时按回答执行（如有位运算、无整除），不猜。保留字 `global` 的引擎（`global_as_name` 为假）被照办：`local global = 1` 报错。

**没有做的检查**。计划里有"for 循环控制变量只读按 5.5 检查"，实测本机引擎不限制（24.1 第 3 条），做了就是误报，所以不做。`<const>` 变量被赋值引擎确实拒绝，可以做成一条检查，不在这一轮。

**方言变化后重新解析**（提交 4）。三条路径汇到一处：设置页改了方言（`fix`，前后语法不同才动）、工程配置的 xmake 报告了另一个引擎（插件层在 `adoptApis` 里比较前后引擎，经目录的端口 `XMakeEngineListener` 通知，语言支持用 `ProjectLuaDialectListener` 接）、测试直接调用。做法是在 EDT 上、索引就绪之后，对工程里所有的 `xmake.lua`（按文件名查索引；2026-12-06 起按文件类型查索引，见 25.5）加上编辑器里打开的 `xmake.lua`（含工程之外的）发一次 `FileContentUtilCore.reparseFiles`：它发一个名字属性的合成 VFS 事件，文件的 PSI 被重建，文档不动，未保存的修改保留。

平台事实（字节码级，CLion 2026.3）：`PsiManagerImpl.dropPsiCaches()` 只丢解析缓存，不会让没有待处理文档改动的文件重新解析，所以第一版用它是无效的；守护进程的 `VFS_CHANGES` 监听器遇到名字属性变化会自己 `stopDaemonAndRestartAllFiles`，所以不需要显式重启守护进程（去掉之后 `testTheEditorShowsTheErrorsOfTheDialectInUse` 仍然绿）。

索引更新期间 `FilenameIndex` 不可用，所以用 `runWhenSmart` 等索引就绪；`testFilesParseAgainOnceTheIndexesAreBack` 用一个不结束的 `DumbModeTask` 把工程留在索引状态来验证。

**测试框架的一个事实**：测试框架给整个运行过程共用同一个工程（不是每个测试类一个）。固定过方言的测试会把方言留给后面所有类。所以把"回到跟随 xmake"统一放进 `XMakeTestCase.tearDown`。

**模块导出也要重读**。`import` 的模块文本由 `PsiFileFactory` 按工程的 `XMakeLanguage` 解析，用的是同一份方言；两处导出缓存原先只依赖文件戳与目录，方言变了会读到旧结果。`ProjectLuaDialect` 现在是一个 `ModificationTracker`，语法在用的变化计数，这两处缓存依赖它。PSI 自己做键的缓存不需要：PSI 重建后自然重算。

变异（`mutate_grammar.py` 与 `mutate_reparse.py`，逐个改坏后对应的测试必须失败）：语法的 9 处开关、回调形参位置的一处、解析器是否被告知方言的一处，共 11 处全部被抓住；重新解析的 10 处（不重解析、设置变化不比较、不等索引、只管工程内的文件、服务每次目录变化都通知、服务不通知、中继沉默、变化不计数、两处模块缓存不依赖方言）全部被抓住。两组都在定稿 `b0c9bbed` 上重跑过。

### 24.4 模块搜索与安装目录

目录就绪且带安装布局时，搜索根就是 `module_directories` 列的目录，顺序照 xmake 的；每个根按位置归到插件原有的四类（程序目录下的 `modules`、全局目录下的 `modules`、程序目录下的 `core/sandbox/modules/import`、其余）。`@builtin/` 读 `builtin_includes_directory`，没有时取程序目录加 `includes`。"xmake 自己的脚本文件"的判定读目录里的程序目录。两处缓存（`DescriptionFiles`、`UnjudgedDescriptionFiles`）补上对目录的依赖。

目录不可用、或没有安装布局（旧版回退清单）时，沿用原来的进程环境推导。布局已知但路径一个都转不到本机（SSH）时沉默，不退回本机 PATH 上的 xmake。WSL 的路径在生成快照时经 `RemotePathMapper` 转成本机路径（UNC），转不了的根不加入。

真实 xmake 实测（运行时级，临时测试 `RealXmakeScratchTest` 跑在合并后的树上，不入库）：本机 xmake 的回答里搜索根是 `C:/Program Files/xmake/modules` 与它下面的 `core/sandbox/modules/import`；把本机安装复制成 portable 布局并用副本运行，搜索根跟着变成副本的 `share/xmake/modules` 与 `share/xmake/core/sandbox/modules/import`，`import("core.base.json")` 解析到副本里的文件，`@builtin/xpack` 解析到副本的 `share/xmake/includes/xpack/xmake.lua`，此时 PATH 上仍是本机安装。

**审阅补上的一处回退**（提交 17）。提交 6 把搜索根从"每进程找一次"改成每次调用都按目录重建，而判断一个目录在不在要读磁盘。发现的过程：提交 16 上把语料分成 11 块重跑，repo 语料的高亮时间之和是上一轮记录的两倍；分块本身不可比（每块一个新 JVM），于是做剖析（真实目录，ffmpeg 冷高亮，新旧代码同一台机器背靠背跑），`addLocalPathRoot` 下的 `GetFileAttributesEx` 占了约 16% 的样本，旧代码里没有这一项。修法：目录给的搜索根是 `CachedValue`，依赖目录的修改计数，每个目录状态查一次。红态：`testTheRootsAreFoundOncePerStateOfTheCatalog` 的 `assertSame` 失败。修后的稳态剖析（同一个文件做 12 次无操作编辑后重新高亮，采样第一个 `io.xmake` 帧）里不再有这个样本：剩下的磁盘读取采样只有 `ModuleFileFinder.findLocalModule` 探测模块文件那一路，上一轮的代码里同样有，两边都约占 1%。稳态中位耗时，本轮代码对上一轮代码同条件背靠背：ffmpeg 2326 ms 对 2186 ms，`modules/package/tools/xmake.lua`（8 次）3302 ms 对 3596 ms。两边最热的帧相同，都是 `LuaPsiVisibleLeaves.firstWithin`，约占三分之一样本。

### 24.5 文档数据

**生成器换成 Kotlin**（提交 8、9）。`tools/xmake-docs-snapshot` 是只用 JDK 的 Gradle 子工程，用仓库的包装器运行：`./gradlew :tools:xmake-docs-snapshot:run --args="--docs=<xmake-docs 检出> --runtime=<dump 输出> --out=<快照>"`。同一份输入（xmake-docs 提交 `1be02635` 加本机 dump）下，Kotlin 版与 Python 版的输出 sha256 相同（`ee39bb33…`，99952 字节），之后才删 Python 脚本。子工程有了 `test` 任务之后，根目录的 `gradlew test --tests <插件的测试类>` 也会落到它身上，所以它的 `test` 任务设了不因没有匹配的测试而失败；工具自己的测试用 `:tools:xmake-docs-snapshot:test` 跑。

**版本基线**（提交 10、11）。快照文件顶层是 `{"xmake_version": "3.1.2+HEAD.5d21e9daf", "signatures": {...}}`。比较按 `major.minor.patch` 三个整数，后缀不参与；已安装版本或基线读不出三段整数时算"不老于"不成立。只对取值类字段生效：文档里的 `enums` 与 `options`。参数名、参数说明、摘要、返回类型不做版本判断，继续贴在运行时认识的 API 上。运行时自己的取值（检查器、五个枚举、运行库）永远优先，文档取值只贴在运行时没有数据的 API 上。

**文档与运行时的漂移**（提交 12）。用本机真实 dump 的夹具核对快照里 11 个带取值的 API：7 个是运行时清单的严格子集；另外 4 个文档列了运行时不接受的取值，测试原样钉住：`set_encodings` 的 `gb2312`（检查器只接受 `source:gb2312`、`target:gb2312`）、`set_runtimes` 的 `gnustl_shared`、`gnustl_static`、`stlport_static`（旧 NDK 的运行库，本机工具链不声明）、`set_symbols` 的 `debug, edit` 与 `debug, embed`（文档写成合并串，运行时按独立参数拆）、`set_toolset` 第一参数的 `as dc fc gc mm mxx sc sh strip`（文档列的是工具类别名，运行时枚举列的是具体工具脚本名）。这四处补全不受影响：这些 API 都有运行时取值，补全用的是运行时的。

### 24.6 作用域种类

按用户定的方向，运行时注册的作用域当成真正的作用域，不走"函数加增补"。依据：在 xmake 里 `xpack` 与 `target` 是同一种东西，都是解释器的作用域，入口 `X("名字")`、结束 `X_end()`、一组 `X.` 开头的 API，只是注册的地方不同（`core/base/interpreter.lua:2090`）。

- `ConfigurationDomainType` 从枚举改成封闭接口：内置六种是 `data object`，运行时给的是 `Custom(关键字)`。原先散在四处的"类型转关键字"收敛到 `ConfigurationDomainTypeKeywords`。
- 目录进模型时不再丢掉不认识的前缀：`xpack.*` 出现在真实 dump 的 `runtime_api_registrations` 里，被投射为 `xpack` 作用域的配置项；每个运行时给的作用域合成入口与结束两个 API 模型。
- 规则、分类器、入口解析接收运行时给的作用域种类集合；解释器开 `Custom` 的帧，`xpack_end()` 按关键字配对；作用域表、结构视图、缩进、补全接入。
- 对运行时给的作用域只做作用域本身的事。内置作用域才有的增强不做，比如回调参数的类型推断，这些地方本来就有空值兜底。
- 描述没加载成功时（`project_description_loaded` 不为真）根层的未知函数调用沉默：这时 `project_scope_kinds` 只有内置六种，`includes` 注册的作用域无从得知，报"未解析"就是误报。目录不可用时沿用原状。
- `platform`、`language`、`theme` 不在工程解释器的清单里，继续走文件级规则。

真实 xmake 对照（运行时级，六个探针工程逐个跑 `xmake f -c` 与插件的高亮）：目录里没有 `xpack` 种类时，`includes("@builtin/xpack")` 的工程报三条，`xpack` 未解析、`set_formats` 在根层不可用、`xpack_end` 未解析，都是误报；种类进了目录之后零错误，表形式可用。在 `xpack` 里调根 API，xmake 报 `project() cannot be called in xpack(), please move it to the root scope!`（`core/base/interpreter.lua:294`，对根 API 统一这样报），插件报 `API 'set_project' is not available in configuration domain (xpack). Available in: description domain (global root)`。拼错的 `set_formatsx`，xmake 报 `unknown interface: set_formatsx()`，插件报 `Unresolved function 'set_formatsx'`。

审阅时补上的两处漏接：补全条目的插入种类原先按名字查内置清单，`xpack` 被当成普通函数插入 `xpack()`，现在按目录说的类型决定；"同级作用域"的补全清单原先也是内置清单，现在含运行时给的作用域。两处都先红后绿。

### 24.7 数据源总表

| 知识 | 来源 | 何时更新 | 来源不可得时 |
|---|---|---|---|
| 语法方言 | 设置里固定的；否则工程配置的 xmake 对七项探针的回答 | 目录刷新；设置改动时重新解析 | 报告未到或没有 xmake 时按 Lua 5.5 |
| API 是否存在、属于哪个域、参数形状 | 运行时目录（dump v2） | 目录刷新 | 目录不可用时沉默，不判未解析 |
| 七份 API 清单从哪里枚举 | xmake 自带的 `plugins/show/lists/apis.lua`；没有时按同一逻辑读它的原始模块 | 目录刷新 | 七份凑不齐时全空，API 层面沉默 |
| 作用域种类 | 内置六种，加工程描述加载后 `api_definitions()` 的前缀 | 目录刷新 | 描述没加载成功时只有内置六种，未知根调用沉默 |
| `import` 的搜索目录与顺序 | `module.directories()`，WSL 路径经路径映射转本机 | 目录刷新 | 目录不可用或没有布局时退回进程环境；路径都转不到本机时沉默 |
| `@builtin/` 的指向、安装目录的判定 | `os.programdir()` 加 `includes`、`os.programdir()` | 目录刷新 | 同上 |
| 取值枚举 | 运行时：检查器、平台/架构/模式/工具链/工具枚举、各工具链的运行库 | 目录刷新 | 文档里有而运行时没有的才用文档 |
| 文档里的取值与选项键 | 一份快照：xmake-docs `1be02635`，基线 `3.1.2+HEAD.5d21e9daf` | 手工重新生成 | 安装版本早于基线或读不出时不给 |
| 参数名、说明文字 | 同一份快照，只贴在运行时认识的 API 上 | 手工重新生成 | 不做版本判断 |

### 24.8 与计划的偏差

1. 方言设置不在 `XMakeSettings.State` 里，而是 XMake 下面的 Lua 子页（分层规则，见 24.3）。
2. "for 循环控制变量只读"没有做：引擎不限制，做了就是误报。
3. 守护进程不显式重启：平台在 VFS 事件上自己重启。
4. LuaJIT 的方言是"有 goto、其余都没有"；报告若有位运算而无整除，按回答执行，标签上显示最接近的 LuaJIT。

### 24.9 已知边界与待验

- 工程之外、也没有在编辑器里打开的 `xmake.lua`，方言变化后保留原来的 PSI，直到内容变化。它们没有编辑器，用户看不到。
- 索引更新期间到达的方言变化等索引就绪后才重新解析，其间打开的文件仍按旧语法显示。
- WSL 已在真实的发行版上端到端实测，包括工程放在分发版自己的目录里（24.11、24.12）。SSH：路径转不到本机时沉默有测试；dump 脚本经主机 shell 写到工程目录有假扩展的测试；这里没有 SSH 主机，端到端待验。
- 文档快照只有一份。比基线老的 xmake 拿不到文档里的取值与选项键，这是少报，不是误报。
- xmake 2.5.7 及更早自带的 LuaJIT 具体是哪个快照，没有核对（待验）。
- 真实的老版本 xmake 实测了一个：WSL 里的 2.8.7（24.11、24.12）。引擎是 5.3 或 LuaJIT 的 xmake 没有实测，仍靠测试喂引擎的回答来验证（测试级）；没有官方清单的 xmake 走的原始模块路线只在 2.8.7（Lua 5.4）与 3.1.2（Lua 5.5）上跑过。
- CLion 集成模块里 8 处 WSL 路径转换仍是 `/mnt/<盘>/` 的猜测（24.12），工程在分发版自己的目录里时那一层没有修。
- 完整 IDE 进程里的交互体验（设置页、弹窗的快速文档）没有用 `runIde` 实测，由无头平台测试覆盖。

### 24.10 数字

终验（代码定稿于 `13e39796`）：`clean test --no-build-cache`，插件 222 个测试类 1563 条用例，0 失败 0 错误 0 跳过；文档快照工具 7 条，0 失败。这一轮开始前是 215 类 1499 条。变异 24 处（语法 11、重新解析 10、解码 3）都抓住，前 21 处在 `b0c9bbed` 上重跑过，后 3 处在定稿上。

补记（代码定稿于 `c7e9a45a`，见 24.12）：全量重跑，插件 222 个测试类 1565 条用例，0 失败 0 错误 0 跳过，文档快照工具 7 条 0 失败。多出的两条在 `XMakeCommandFactoryTest`：分发版内工程的脚本暂存，以及 SSH 主机上的暂存命令；本机那条是把原来的挂载转换用例改成了 dump 的暂存。这三个提交各自提交前都跑过全量。这一段的变异 3 处都抓住。

语料 2546 个文件，在 `b0c9bbed` 上单个 JVM 跑完，与上一轮同一种跑法：

| 语料 | 文件数 | 有错误行的文件 | 错误行 | 异常 | 错误行是什么 |
|---|---|---|---|---|---|
| xmake-repo 包配方 | 2186 | 3 | 4 | 0 | 都是真问题，0 误报 |
| xmake 安装目录 | 325 | 57 | 64 | 0 | 53 行是模板里的 `${FAQ}`（不是 Lua），11 行是 xmake 自己脚本模块里真实的 `require`/`import` |
| 本机样例工程 | 35 | 4 | 11 | 0 | 故意写坏的样例 |

同一天用上一轮的最终代码（`6c578361`）同条件跑同一个语料作对照：79 条错误行逐行相同，两个方向都是 0 新增，这一轮在语料上没有改变任何一条诊断。上一轮留存的 `after-final-2546.tsv` 里有 87 条，多出的 8 条是主题文件的误报，已由上一轮自己的 `a30aeb65` 修掉，那份文件早于这个提交。

耗时是每个文件高亮时间之和：

| 语料 | 本轮代码 `b0c9bbed` | 上一轮代码，同一天 | 上一轮代码，上一轮的记录（12-02） |
|---|---|---|---|
| xmake-repo 包配方 | 292 s | 299 s | 209 s |
| xmake 安装目录 | 63 s | 68 s | 47 s |
| 本机样例工程 | 5 s | 5 s | 3 s |

同一天的两个数字各档比值在 0.9 到 1.04 之间，本轮代码不比上一轮慢。与上一轮记录相差约 1.4 倍是机器状态不同（原因没有定位；当天机器上还有一个从 12-02 23:49 起一直占着一个核的孤儿 `find` 进程，两次运行期间都在），所以跨天的耗时不能直接比；这一轮判断性能用的是同条件的对照和剖析。

### 24.11 在 WSL 里实测老版本的 xmake

环境（运行时级）：WSL2 的 Ubuntu，`/usr/bin/xmake` 是 v2.8.7+20240401，程序目录 `/usr/share/xmake`。它的引擎是 Lua 5.4：dump 的七项探针给出整除、位运算、goto、属性为真，`global` 声明与具名可变参数为假，`global` 可作名字；另外直接让这个 xmake 跑了七个探针文件，`global x` 报 `syntax error near 'x'`，`local function f(a, ...rest)` 报 `')' expected near 'rest'`，`<close>`、`//` 与位运算、goto、`global` 作名字、给 for 循环变量赋值都通过。它已经有 `@builtin/xpack`，带 `includes("@builtin/xpack")` 的工程报八种作用域。

用插件自己的命令链路（`withProfileCommands` 加真实执行器）对这个 WSL 工具包跑 dump，发现两个问题，各一个提交：

1. **脚本路径**（提交 18）。dump 脚本由 `FileUtil.createTempFile` 放在本机 Temp，路径原样交给 `xmake lua`，在 WSL 里是 `xmake l C:/Users/...`，退出码 255，脚本没有被执行。这与 xmake 的版本无关。仓库里 `stageScript` 的注释早就写着本机 Temp 里的脚本 WSL 和 SSH 都够不着，dump 没有走那条路。修法：`createLuaScriptFile` 把本机文件的路径换成分发版里的写法（`/mnt/c/...`），复用 `WorkingDirectoryResolver.convertToWslPath`。红测是 `XMakeCommandFactoryTest`。提交 21 起 dump 改走统一的暂存，这一处转换随之删除（见 24.12）。
2. **老版本凑不齐七份清单**（提交 19）。2.8.7 没有 `plugins/show/lists/apis.lua`；沙箱接口 `import("core.project.project")` 也不露出 `project.apis()`，`sandbox.builtin_modules` 在它那里只有私有的 `_builtin_modules`。所以 dump 的七份清单只来了两份，解码器按 SCHEMA 拒绝。旧清单通道用的是同一个模块（`plugins/show/main.lua:26` 的 `import("lists." .. name)`），`xmake show -l apis` 在 2.8.7 上是 `unknown list name(apis)`，所以同样不可用。修法：解码器把七份清单当全有或全无，缺任何一份就七份全空；引擎、安装布局、作用域种类照常保留。空的 API 面等于未就绪（`knowsAnyApi` 为假），API 层面沉默。某个清单在但不是字符串数组，仍按 SCHEMA 拒绝。红测是 `testADumpWithoutEveryApiListNamesNoApiAndKeepsWhatXmakeSaysOfItself`；变异三处（缺清单时保留其余清单、容忍畸形清单、缺清单判失败）都被它抓住。清单本身从哪里凑齐，见 24.12 第 3 点（提交 22）。

修后在同一环境实测：

| 项 | 结果 |
|---|---|
| dump | 经插件链路成功，普通工程与 xpack 工程都是 |
| 方言 | In use: Lua 5.4, reported by xmake 2.8.7+20240401 |
| 语法 | `global x`、`...rest` 报错，`<close>`、`//`、位运算、`global` 作名字不报，与引擎一致 |
| API | 提交 22 之前目录未就绪：`xpack(...)`、拼错的 `set_formatsx` 与 `set_kindd` 都不报；之后见 24.12 |
| 搜索根 | `\\wsl.localhost\Ubuntu\usr\share\xmake\modules` 与它下面的 `core\sandbox\modules\import`；不存在的 `~/.xmake/modules` 略过 |
| `import("core.base.json")` | 解析到 `\\wsl.localhost\Ubuntu\usr\share\xmake\core\sandbox\modules\import\core\base\json.lua` |
| `@builtin/xpack` | 解析到 `\\wsl.localhost\Ubuntu\usr\share\xmake\includes\xpack\xmake.lua` |
| 文档取值 | 版本早于基线，不给 |

提交 19 之后对老版本的 xmake：语法按它的引擎判，`import` 与 `@builtin/` 找得到它的文件，API 的补全和校验没有；最后这一项由提交 22 解决，见 24.12。本机 3.1.2 的 dump 经修后的链路重跑，七份清单、签名、枚举、检查器、引擎、布局与这一轮先前记录的逐项相同。

当时没有测的：工程放在 WSL 自己的目录里（IDE 经 `\\wsl$` 打开），SSH。前者见 24.12；SSH 仍待验。

### 24.12 分发版内的工程、SSH 与老版本的 API 清单（2026-12-03）

24.11 留下的四件事：工程放在 WSL 自己的目录里时脚本落错位置；SSH 主机读不到本机 Temp 里的 dump 脚本；引擎是 5.3 或 LuaJIT 的 xmake 没有实测；老版本 xmake 拿不到 API 清单。这一节是前三件的处理与第四件的解决，对应提交 20、21、22。

**1. 工程在分发版自己的目录里**（提交 20）。`WSLDistribution.getWindowsPath` 的行为（文本级，`idea-263.7307.200-sources.jar` 里的 `WSLDistribution.java:571-586`）：路径里有盘符段且在挂载根之下才转成盘符路径，否则返回分发版共享根加原路径，也就是 `\\wsl.localhost\<分发版>\...`；返回值是不可空的。原来有三处把 WSL 路径转成本机路径，用的是 `/mnt/<盘>/` 的猜测：脚本暂存、模型文件读取、调试目标。工程在 `/var/tmp/xmake-idea-probe` 时（运行时级），`targetpath.lua` 被写到当前盘根下的 `\var\tmp\...`，xmake 读不到，退出码 255。修法：三处都问分发版。红测 `testAStagedScriptReachesAProjectInsideTheDistributionThroughItsShare` 用一个假分发版，把 `getWindowsPath` 映射到临时目录；把那一行改回猜测，测试失败，脚本确实落到了当前盘根下的 `\home\jacky\...`。

实测（真实 Ubuntu，临时测试 `WslStagingRealScratchTest`，不入库）：`/mnt/c` 下的工程与经 `\\wsl.localhost\Ubuntu\var\tmp\xmake-idea-probe` 打开的工程，`targetpath.lua`、dump 脚本、`model.lua` 都写在分发版回答的位置，xmake 都读到并执行；配置加模型导出跑完，模型文件经同一路径读回并解析出工程目录与目标；前后两个盘根下都没有多出目录。

CLion 集成模块（`clion/src/main`）里还有 8 处同样的猜测：`XMakeManagedCompilerKind.kt` 5 处，`XMakeWorkspace.kt`、`XMakeDebugProcessStarter.kt`、`XMakeLinkProjectAction.kt` 各 1 处。这一轮没有动那个模块，`drvfsToWindows` 因此保留。

**2. dump 走统一的暂存**（提交 21）。提交 18 的做法是把本机 Temp 里的脚本路径换成分发版里的写法，SSH 主机仍然读不到本机 Temp。修法：dump 与 `model.lua`、`targetpath.lua` 一样，由 `stageScript` 暂存到工程的 `.idea/xmake/`。本机直接写；WSL 按分发版回答的位置写；SSH 经 `sh -c "mkdir -p \"$(dirname …)\" && printf %s '<base64>' | base64 -d > …"` 写。Temp 文件与挂载转换随之删除。红测三条：本机、分发版内、SSH。SSH 那条用一个记录命令行的假扩展顶替插件的 SSH 扩展（从扩展点注销真的、登记假的，测试的根处置器负责还原），断言 xmake 命令里的远端路径，以及写过去的那段脚本解码后与包里的脚本逐字相同。变异三处都被抓住：dump 不暂存（本机与 SSH 两条失败）、远端写入去掉 `mkdir -p`（SSH 一条失败）、WSL 的位置改回猜测（分发版内一条失败）。

本机 3.1.2 的 dump 经新路线与先前记录的逐字段相同：`apis`、`params`、枚举、检查器、作用域、规则、布局、引擎、版本、各项计数；注册项按名字与提供方相同，只有下面两个名字的类型不同。

**xmake 自身的一处不确定**（运行时级，与本轮改动无关）。`option.add_includedirs` 与 `toolchain.add_linkdirs` 在 `interp:api_definitions()` 里的类型每次运行都会变：本机 3.1.2 连跑六次，`values` 与 `paths` 都出现过，Temp 路线与暂存路线一样。原因（文本级）：`languages/*/load.lua` 对这两个名字的声明不一致，`option.add_includedirs` 在 9 种语言里是 `paths`、在 pascal 里是 `values`，`toolchain.add_linkdirs` 在 8 种语言里是 `values`、在 kotlin 里是 `paths`。`language.apis()` 按类型各自合并去重（`language/language.lua:374-390`），所以官方清单里这两个名字各出现两次：440 项，438 个不同的名字。解释器的注册表一个名字只留一种类型，留哪种取决于 `pairs(languages)` 的遍历顺序。影响（文本级）：类型只用在参数名的回退与补全的路径语义上（`CompletionContextDetector.kt:166`、`XMakeApiSignatures.kt:70`），不产生诊断；这两个 API 的参数补全有时给路径，有时不给。`RuntimeApiModelProjection.kt:23` 的注释说 xmake 每个 API 登记一种类型，对这两个名字不成立。没有改语义：xmake 自己也是随机的，插件没有依据选其中一个。

**3. 没有官方清单的 xmake**（提交 22）。2.8.7 的事实（运行时级，24.11 第 2 条说得不够准）：`project.apis()` 在原始模块里是有的，是沙箱接口 `import("core.project.project")` 不露出它，`new` 同样；内建模块表在原始模块里叫 `_builtin_modules`；`package.new` 不存在，实例类是 `core/package/package.lua` 的文件局部表，加载器以同名的上值引用它，实例由 `table.inherit(_instance)` 生成，公开方法就是类的公开函数。所以 24.11 里"凑不齐七份"的原因不是这些数据在老版本里没有，而是原先的脚本经沙箱接口去取。

修法在脚本里，七份清单仍然全有或全无。xmake 自带 `plugins/show/lists/apis.lua` 时用它的 `apis()`，七份缺任何一份都算这个来源失败。否则按同一逻辑读原始模块（`debug.require`）：

- 描述域作用域 API：`target`、`option`、`language`、`rule`、`package`、`toolchain` 六个模块的 `apis()` 照官方的顺序拼接，不去重，package 的表项加 `package.` 前缀。
- 描述域与脚本域的内建：解释器与沙箱各自的内建模块表，取 `builtin_modules`，没有时取 `_builtin_modules`；前者加 `ipairs`、`pairs`、`includes`、`set_xmakever` 与根层的 `project.apis()`，后者加 `ipairs`、`pairs`。
- 实例 API：各模块 `new()`、`toolchain.load("clang")`；package 没有 `new` 时，从 `package.load_from_project` 的上值里取类，再用 `table.inherit` 生成实例。
- 扩展模块：与官方同一条目录遍历，同样的文件模式与 LuaJIT 模块的跳过规则。

`runtime_api_registrations`、实例签名、内建模块签名三个来源原先也经沙箱接口取 `apis`、`new`、`builtin_modules`，在 2.8.7 上失败，一并改读原始模块。原来的 `fallback_manual` 删除：它经沙箱接口取数，得到的是残缺的清单。解码器的全有或全无规则不变，仍然是对任何一份凑不齐的 dump 的保护。

正确性证据：

- 在 3.1.2 上把官方清单的目录名改掉，强制走原始模块路线，与官方路线各跑一次：`apis` 七份（含顺序与重复项）、`params`、枚举、检查器、作用域、规则、布局、引擎、版本、计数逐字段相同，注册项按名字与提供方相同。独立的探针 `probe-lists-port.lua` 逐份比对，同样结论：六份逐项相同，作用域那份官方多出的两个名字正是上面说的重复项。
- 清单与解释器注册表互证：两版里"清单有、注册表没有"的都只有 `package.is_arch`、`package.is_host`、`package.is_mode`、`package.is_plat` 四个；"注册表有、清单没有"的正好是根 API 与 `task.*`，3.1.2 是 29 加 3，2.8.7 是 27 加 3。
- 2.8.7 的七份：作用域 356、描述域内建 41、描述域内建模块 175、脚本域内建 39、脚本域内建模块 320、扩展模块 696、实例 351；注册 382，签名 525。经插件自己的命令链路（`/mnt/c` 下的工程与分发版内的工程）取到的数与直接运行脚本相同，目录就绪，方言 Lua 5.4。

与 xmake 自己的判定对照（运行时级。六个工程文件各跑 `xmake f -c`；插件用对应版本的目录高亮同一个文件，开 `XMakeUnresolvedSymbolInspection`。2.8.7 的目录有 `/mnt/c` 与分发版内两种工程取到的两份，结果相同）：

| 工程文件 | xmake 2.8.7 | 插件，2.8.7 的目录 | xmake 3.1.2 | 插件，3.1.2 的目录 |
|---|---|---|---|---|
| `set_kind`、`add_includedirs` | 通过 | 不报 | 通过 | 不报 |
| `target` 里 `add_embeddirs`（3.x 才有） | 报 `attempt to call a nil value (global 'add_embeddirs')` | 报 `Unresolved function 'add_embeddirs'` | 通过 | 不报 |
| 根层 `add_addons("myaddons")`（3.x 才有） | 报 `attempt to call a nil value (global 'add_addons')` | 报 `Unresolved function 'add_addons'` | API 存在；因找不到这个 addon 包而失败 | 不报 |
| `rule` 里 `on_prepare`（3.x 才有） | 报 `attempt to call a nil value (global 'on_prepare')` | 报 `Unresolved function 'on_prepare'` | 通过 | 不报 |
| 根层 `set_project(ifelse(true, "probe", "other"))`（2.8.7 有，3.x 的描述域没有） | 通过，另有弃用警告 | 不报 | 报 `unknown interface: ifelse()` | 报 `Unresolved function 'ifelse'` |
| 拼错的 `set_kindd` | 报 `attempt to call a nil value (global 'set_kindd')` | 报 `Unresolved function 'set_kindd'` | 报 `unknown interface: set_kindd()` | 报 `Unresolved function 'set_kindd'` |

两版的差别正是 24.7 那一行要的：API 是否存在跟着安装的 xmake 走，两边都没有误报。

**4. 仍然没有验证的**。

- SSH：暂存到主机的命令与写过去的内容有假扩展的测试；这里没有 SSH 主机，端到端仍待验。
- 引擎是 5.3 或 LuaJIT 的 xmake：本机与 WSL 都只有一份 xmake，按约定不下载、不安装，所以仍是测试级（测试喂引擎的回答）。原始模块路线只在没有官方清单的 xmake 上才会跑到；它的两版实测是 2.8.7（Lua 5.4）与强制走这条路线的 3.1.2（Lua 5.5），依赖的 `debug.require`、`debug.global().debug.getupvalue`、`table.inherit`、`string.startswith` 没有在别的引擎上跑过。
- 2.8.7 在 dump 期间向 stdout 打六行 `error: call string.match(.idea, []) failed: malformed pattern (missing ']')!`（运行时级，逐个候选值打点定位）：来自它自己的 `configfiles`、`headerfiles`、`installfiles` 三个检查器扫描工程目录时遇到 `.idea`。这三项本来就"接受一切、不计入"；`DUMP_V2_LEN` 行在它们之后，解析不受影响。3.1.2 没有这个输出。另外 2.8.7 有 `target` 的检查器（26 个文件），没有 `package` 的，所以它的 `api_value_checks` 有 10 项。

### 24.13 目录刷新链路的审计与修正（2026-12-05）

这一节是对一条链路的设计级审计：从“谁要求刷新”到“编辑器拿到什么”，也就是 `XMakeRuntimeCatalogService`，加上它前面的 dump 解码器与它后面的快照规则。审计先于修改，约定是少报不误报：每条结论先用探针测试在真实代码上跑出来，再动手，拿不准的写成待验。对应提交 2f9bfc9f、ea40ebcd、4d926f32、51222018、d952e1b8、ec9d558d、235765ac、9ddbbc36、e1a199cd。

**链路本身**（文本级，2026-12-05 当时的写法）。四个来源会要求刷新：开工程后第一次有人读目录；构建配置变化；工具包、工程目录或某个 `xmake.lua` 变化（`XMakeCatalogRefreshTrigger` 可以选不跟 `xmake.lua`；2026-12-06 起按描述文件的规则算，见 25.2）；设置页的 Refresh now。请求经合并通道与 300 毫秒去抖后只跑一次，取当前构建配置的工具包，取不到就记一次失败，不起进程。随后把插件自带的 `xmake-api-dump-v2.lua` 暂存到工程的 `.idea/xmake/`，在构建主机上运行（超时 5 分钟，`XMakeExecutor.kt:235`），再问一次 `xmake show -l policies`（2026-12-06 起不再问这一句，策略随 dump 一起回答，见 25.1）。脚本打印 `DUMP_V2_LEN <字节数>` 与一行 JSON（`xmake-api-dump-v2.lua:568-569`），解码器取最后一帧。答案相同时快照与版本号都不变（`CatalogSnapshot.kt:41-53`），不同才换，并让编辑器重新分析。所有 xmake 命令走同一条单车道，构建运行期间刷新要等（`XMakeExecutor.kt:58`）。

**1. 审计时跑出来的事实**（运行时级。探针测试 `EmptyAnswerProbeTest`、`FlipProbeTest`、`RuntimeScopeProbeTest`，输出记在 `empty-answer.txt`、`flip-probe.txt`、`runtime-scope.txt`）。

- 没有可用工具包的工程里连读五次目录，排了五次刷新（`reads=5 asked=5`），而且读一次排一次，没有尽头。
- 一份“什么清单都没列出来”的 dump 被解码成功（`decode=Success(scopes=0, builtins=0)`），把已有的好目录冲掉：版本号从 1 变 2，`knowsAnyApi` 变成 false（`rev=1 afterEmptyReady=true afterEmptyKnowsAny=false afterEmptyRev=2`）。
- 只让一个 API 的类型翻转，刷新就被判成“变了”（`flip=changed:true rev:1->2`），编辑器跟着白重新分析一遍。
- 审计中撤回的一条猜测：用了 `includes("@builtin/xpack")` 的工程不会误报。注册表里有 `xpack.*` 的名字，清单里没有，作用域种类是 8 个；描述已加载与未加载两种状态下，插件都只报真正的拼写错误（`bad_formatty`、`bad_kinddy`）。

**2. 七处修正**。

- 空答案不再冲掉好目录（提交 2f9bfc9f）。原因：两条取清单的路线都失败时，dump 的 `apis` 是空对象，解码器“七张表要么全在要么全空”的规则把它读成七张空表，也就是一份合法但什么都不认识的目录。修法：解码器读 `sources`，`official_apis_list` 与 `raw_apis_list` 都报失败就判失败，快照保持原样。红测 `testADumpThatEnumeratedNoListIsNoAnswer`。
- 读目录只问一次（提交 ea40ebcd）。原来每次读目录都排一次刷新，没有可用工具包时永远如此。修法：第一次读排一次，之后只靠上面的事件；取不到工具包时记一次失败（`PROCESS_CREATION`；2026-12-06 起这一种记为 `NO_TOOLKIT_SELECTED`，见 25.1），下一次读只服务快照。红测 `testReadingTheCatalogAgainAsksNoFurtherRefresh`（读一次，再读五次，计数不变）。
- 目录只对回答它的工具包生效（提交 4d926f32）。原来换了工具包之后，旧工具包的目录一直用到新工具包回答为止，这期间是拿 A 版本的目录判 B 版本的工程。修法：答案记下回答它的工具包，配置里选的不是它时，读到的就是“没有目录”。变异（只在内容变化时才重新记）被 `testACatalogAnswersOnlyForTheInstallationThatWasAsked` 抓住。
- 每次运行会翻转的两个类型不参与比较（提交 51222018）。xmake 的语言加载器对 `option.add_includedirs` 与 `toolchain.add_linkdirs` 的声明不一致，解释器按 `pairs(languages)` 的顺序留下最后注册的类型；本机 3.1.2 连跑六次，两种类型都出现过。修法：目录规范化时把这两个名字的类型置空。变异（不置空）被 `testAnApiTypeXmakeFlipsFromRunToRunIsNoNewAnswer` 抓住。这一条是对着上游的不稳定打的补丁，xmake 的注册顺序稳定以后可以删。
- SSH 暂存把路径与内容当参数传（提交 d952e1b8，在工程模型段；两条测试在 e25ea344）。原来路径拼在 `sh -c` 的命令串里，路径带引号、空格或 `$` 就被 shell 解释。修法：`sh -c '...' sh <路径> <base64>`。红测 `testAnSshPathWithShellSyntaxIsStagedAsAnArgument`；变异（改回拼字符串）起初没被它抓住，补强了它的两条断言之后抓住，另一条 SSH 测试也能抓住。
- 取最后一帧，null 版本读成 null（提交 ec9d558d）。工程自己打印一行 `DUMP_V2_LEN` 时解码器读错帧；`xmake_version` 为 JSON null 时读成字符串 `"null"`。两个变异分别被 `testDumpOutputParsingFramesTheJsonAndRejectsBrokenRuns` 与 `testDumpDecoderExtractsApisRegistrationsAndSignatures` 抓住。
- 删除旧的回退路线（提交 235765ac）。旧路线在 2.8.7 上两半都不可用：`REGISTRATION_EXPORTER` 报 `attempt to call a nil value (field 'apis')`，`xmake show -l apis` 报 `unknown list name(apis)`（运行时级）；在 3.1.2 上给出的是没有引擎、没有安装布局、没有作用域种类的半份目录（同一条命令在 3.1.2 上恰好七个键、作用域 API 440 条）。删掉 `REGISTRATION_EXPORTER`、两个旧解码器、`createLuaScript`、`luaScriptOutput`，六个文件，删 230 行、加 15 行。

**3. 讲这条链路时发现并修掉的一处记录错误**（提交 9ddbbc36。文本级发现，测试级验证）。一次刷新先问 dump 再问策略清单，两步共用一个异常处理：策略清单抛异常时，目录这一步也被记成失败；另外 dump 自己遇到的版本拒绝被记成“输出不可用”，`NON_ZERO_EXIT` 从未被产生过。修法：一次尝试只记一次，由做出它的那一步记（`isUnrecorded`）；抛出来的异常按执行器报的类型归类（`failureKindOf`：版本拒绝、非零退出、启动失败，其余归为输出不可用）。红测 `testAnAttemptKeepsTheOutcomeFirstRecordedForIt` 修复前失败在第 139 行；两个变异分别被它与 `testAThrownQueryFailsOfWhatTheExecutorReports` 抓住。没有覆盖到的一处：`exportApis` 里调用 `failureKindOf` 的那一行只有文本级核对，测试里没有能抛异常的假执行器。

**4. 设置页显示上次刷新的结果**（提交 e1a199cd）。Refresh now 按钮下面多一行，做法与 Lua 方言设置页的“当前生效”一行相同：页面打开时读一次，每次刷新结束时服务发一次通知（`XMakeRuntimeCatalogService.TOPIC`），页面收到后重读；点按钮时先写 Refreshing...，结果到了再换。

| 状态 | 这一行写的 |
|---|---|
| 还没有刷新过 | Not refreshed yet. |
| 最近一次成功，答案是当前工具包的 | Last refresh: OK, <版本>.（版本是 xmake 自报的字符串，本机 3.1.2 上是 `3.1.2+HEAD.5d21e9daf`） |
| 最近一次成功，答案是当前工具包的，但工程的描述没有加载（2026-12-06 起，见 25.8） | Last refresh: OK, <版本>; the project's description did not load, so the scope kinds are xmake's own. |
| 最近一次成功，但答案属于另一个工具包 | Waiting for the selected xmake to answer. |
| 最近一次失败，手里有同一工具包的旧答案 | Last refresh failed (<原因>); the previous answer is still in use. |
| 最近一次失败，手里没有可用的答案 | Last refresh failed (<原因>); no API catalog until a refresh succeeds. |
| 策略清单那一步失败（2026-12-06 起没有这一步，这句不再出现） | 当时在上面任一句后面加 The policies listing failed (<原因>).；两条线失败的原因相同时写 The policies listing failed too. |

当时原因有五种：no build profile selects an xmake、xmake gave no usable answer、xmake exited with an error、the project requires a newer xmake、the answer of xmake could not be read。2026-12-06 起多一种 the xmake process could not start（见 25.1）。

验证：文字规则由 `testTheLastRefreshIsToldWithItsOutcome` 与 `testAVersionRefusalIsToldAsSuch` 覆盖；刷新结束会通知、通知时结果已记下，由 `testARefreshEndsByTellingItsListeners` 覆盖；设置页的显示与跟随由 `testTheSettingsPageTellsTheResultOfTheLastRefresh` 覆盖（点按钮，等到真实的一次刷新结束）。变异：文字规则写反、不发通知、页面不听通知、点按钮不写 Refreshing...，四种都被抓住。把“发通知”挪到“刷新”之前这个变异没有被抓住：通知投递到界面线程后才送达，测试里送达时结果已经记下，属于等价变异；真实顺序由代码顺序保证（文本级）。

**5. 测试之间会串的三件事**（运行时级，这一轮各撞到一次）。

- 测试框架把同一个工程留给同一个测试类里的各个测试，构建配置与工程自己的那份目录服务都跟着留下来。上一步测试改过的工具包会回答下一步测试，所以 `tearDown` 把配置重置为默认。
- 工程自己那份服务的刷新如果还没跑完测试就结束了，它会在下一步测试建立工程时运行，撞上已经释放的消息总线，报 `AlreadyDisposedException: MessageBus(... containerState=disposed temporarily ...)`，并且算在正在跑的那个测试头上。所以凡是在工程自己的服务上要求刷新的测试，都等到那次刷新结束。
- 这个类里同时有测试自建的服务实例与工程自己的实例，两者的刷新都会发通知。要认出“这一份服务自己的通知”，让它先持有一个只有它有的答案。

**6. 没有做的与没有验证的**。

- 原计划第 8 条“失败后隔约 10 秒自动重试一次”没有加。它要对付的一次性故障没有被复现过，缺口是从代码推出来的（文本级）；刷新的超时是 5 分钟，代码里能指出的短超时只有 SSH 暂存的 10 秒；10 秒这个数是估的。真正的缺口“失败后没有任何提示”由第 4 条解决。`idea.log` 里出现 `Dump v2 export failed` 时，再拿那条日志决定。
- 打开工程后 xmake 进程实际在哪个时刻启动：链路是读代码确认的，没有在真实 IDE 里看。
- SSH 暂存的位置参数只有单元测试，没有在真实 SSH 主机上端到端跑过。
- 引擎是 5.3 或 LuaJIT 的 xmake 没有实测，理由同 24.12。
- dump 在工程目录下运行并加载工程描述；`xmake.lua` 写坏时仍然退出码 0，只是 `project_description_loaded` 为 false（运行时级）。
- dump 的耗时是在 IDE 之外直接运行脚本测得的：3.1.2 约 1.3 秒，2.8.7 约 0.43 秒（运行时级）。
- `DescriptionApiRegistrationProjection` 里 `interpreter.builtin_modules` 这个提供方分支，dump 从不产出（3.1.2 的提供方只有 `project.apis` 28 项与 `interpreter.api_definitions` 438 项，运行时级）。这只是观察，没有改。
- `add_subdirs` 在 3.1.2 上是合法 API（运行时级）。

最终全量：插件 222 个测试类 1574 个用例，工具 7 个，零失败（e1a199cd）。

## 二十五、自顶向下审计后的处理轮（2026-12-06）

这一轮先从整体概念出发、自顶向下把每个设计决策重新审了一遍，不默认任何先前的结论。审查报告交付之后，用户要求把该处理的问题都处理掉，需要定方向的地方由实现方定并说明理由。本节记录随后的 16 个提交，它们全部只在本地提交，没有推送。全量口径是 `clean test --no-build-cache`，主工程与工具工程分开数。

| 提交 | 内容 | 小节 |
|---|---|---|
| `00b84b3d` | fix(project): tell a missing toolkit from a process that could not start | 25.1 |
| `f68559ce` | feat(project): ask the dump for the policies xmake defines | 25.1 |
| `b2bade36` | fix(info): learn the version refusal by loading the project script | 25.1 |
| `a3ae444a` | feat(project): show in the editor when no profile selects an xmake | 25.1 |
| `598bb0c8` | feat(project): ask the dump for the description files xmake loads | 25.1 |
| `4ba54e20` | fix(project): ask xmake again when a description file changes | 25.2 |
| `5fec1d9b` | refactor(lang): drop the unclosed-namespace issue xmake never raises | 25.3 |
| `13c74bba` | test(lang): drop the tests' need for an xmake on the machine | 25.4 |
| `3679f3c5` | fix(lang): know the root description whatever its case | 25.5 |
| `bf3a821b` | fix(project): give the xmake.lua icon whatever the name's case | 25.5 |
| `815c6fa0` | fix(lang): tell a long bracket without its closer apart | 25.6 |
| `d12a79d1` | feat(lang): resolve an import path to what xmake finds for it | 25.7 |
| `281f5bc6` | test(lang): read an include reference from the leaf that carries it | 25.7 |
| `f27e3135` | fix(project): say when xmake answered without the project's description | 25.8 |
| `df531038` | docs(xmake): cite where the root scope's kind comes from | 25.8 |
| `1b3099be` | docs(info): say which listing loads the project script | 25.1 |

### 25.1 目录刷新链路上的五处（前五个提交）

**1. 没有选出 xmake，与进程起不来，分开说**（`00b84b3d`）。原来取不到工具包时记的是 `PROCESS_CREATION`，状态行却写 no build profile selects an xmake，真正起不来的进程也归在同一类里。修法：新增 `NO_TOOLKIT_SELECTED`；`failureKindOf` 把平台自己的 `RuntimeConfigurationError` 与 `ExecutionException` 一起归为 `PROCESS_CREATION`，状态行写 the xmake process could not start。红测 `testAMissingXmakeIsToldApartFromAProcessThatCouldNotStart`。

**2. 策略并进 dump**（`f68559ce`）。原来一次刷新跑两步：dump，再 `xmake show -l policies`；这个清单的 JSON 形式是上游提交 `27213c36` 加的，`v3.0.6` 起才有（文本级，按上游的提交与标签核对）。修法：dump 新增 `policies` 来源，直接读拥有它们的模块 `project/policy` 的 `policy.policies()`（名字、说明、默认值），一次进程回答两份目录。来源失败时 dump 里没有 `policies` 这个键，解码器给出 null，表示 xmake 没有给出策略，不按空清单判断；`policies` 在但形状不对，按坏掉的 dump 处理（`testDumpDecoderNamesNoPoliciesWhenTheDumpCarriesNone`、`testDumpDecoderRejectsPoliciesOfAnotherShape`）。录下的两份清单：3.1.2 有 84 条策略，2.8.7 有 47 条，2.8.7 的名字全部包含在 3.1.2 里（`xmake_policies_v3_1_2.json`、`xmake_policies_v2_8_7.json`，测试级：`testDumpDecoderReadsThePoliciesXmakeDefines`）。10 个变异全抓住，全量 1584。

**3. 版本拒绝靠加载工程脚本来学**（`b2bade36`）。`set_xmakever` 的拒绝在 API 清单里看不见：那个清单不加载工程脚本（运行时级：拒绝当前版本的脚本上它以 0 退出；文本级：`plugins/show/lists/apis.lua` 读的是 API 的注册表和新建的实例）。原来 `XMakeInfoManager` 探测 API 清单，失败时再试工具链清单，并把清单缓存成 `xmakeInfo`。修法：只跑 `xmake show -l toolchains`，原来跑的两个清单里它加载工程脚本（目录里有 `xmake.lua` 时，它对每个工具链调 `project.toolchain(name)`，`plugins/show/lists/toolchains.lua`；运行时级：同一个脚本上 dump 与策略清单照常回答，工具链清单以 127 退出，打出 `error: xmake v3.1.2+HEAD.5d21e9daf < v9.9.9, please run `$xmake update` to upgrade xmake!`）。按它的结局记下或清除那个安装的拒绝；脚本没加载起来时（语法错误、未知 API）它对版本什么也没说，拒绝保持原样，因为编辑器会在文件里报那个错误；`xmakeInfo` 这份探测状态删除。真实 xmake 3.1.2 上八个场景（运行时级，输出 `ordered.txt`）：

| 场景 | 结果 |
|---|---|
| A 拒绝当前版本的脚本 | 记下拒绝 |
| B 满足要求的脚本 | 清除 |
| C 再次拒绝 | 再次记下 |
| D `set_xmakever` 之前有语法错误 | 保持 |
| E 坏脚本之后换成满足要求的 | 清除 |
| F 未知 API，之前没有记录 | 无 |
| G `set_xmakever` 之后才是未知 API | 记下拒绝 |
| H G 之后再来未知 API | 保持 |

3 个变异抓住，全量 1582。定稿前把 `show` 的十一个清单逐个在那个拒绝版本的工程上跑了一遍（运行时级）：加载工程脚本的是 `buildmodes`、`packages`、`targets`、`toolchains` 四个，都以 127 退出；其余七个（`apis`、`architectures`、`envs`、`platforms`、`policies`、`rules`、`themes`）以 0 退出。`XMakeInfoManager` 上的注释起初写成 the one listing that loads the project script，会被读成 xmake 里唯一加载工程脚本的清单，`1b3099be` 改准（全量 1614 + 7）。

**4. 编辑器横幅**（`a3ae444a`）。没有构建配置选中 xmake 时，`xmake.lua` 既没有补全也没有检查，编辑器里没有任何说明。修法：`NoXMakeSelectedNotificationProvider` 在最近一次刷新以 `NO_TOOLKIT_SELECTED` 失败时，在 `xmake.lua` 上方显示 No build profile selects an xmake: this file gets no completion and no checks.，带一个打开构建配置页的动作；目录服务在这种状态开始或结束时让编辑器刷新横幅。6 个变异抓住，全量 1586。

**5. dump 报告它加载的描述文件**（`598bb0c8`）。dump 新增 `description_files`：解释器的 `scriptfiles()`，根 `xmake.lua` 加上每个 `includes` 到达的文件，按构建主机的写法。四种工程形状在两个版本上都跑过（运行时级，输出在 `fix5-real/`）：

| 形状 | 3.1.2（Windows） | 2.8.7（WSL） |
|---|---|---|
| 正常：根文件包含一个 `.lua` 文件（它再包含 `@builtin/xpack`）和一个目录 | 4 个文件，路径是反斜杠，xpack 的文件排在最前；已加载；作用域种类含 `xpack`、`xpack_component` | 同样 4 个文件，路径是正斜杠，xpack 的文件排在最后；其余相同 |
| 根文件写坏（`set_project("broken"` 少了右括号） | 没有文件，未加载，种类只剩内建的 6 个 | 同左 |
| `includes("nope.lua")` 指向不存在的文件 | 只有根文件，已加载；dump 之后打出 `warning: includes("nope.lua") cannot find any files!`，dump 仍然成功 | 同样只有根文件，已加载；同一条警告，dump 仍然成功 |
| 目录 `includes`（`includes("deeper")`）指向的目录里 `xmake.lua` 与 `settings.lua` 并存 | 加载 `xmake.lua`（一个空注释），已加载 | 加载 `settings.lua`（与写这条 `includes` 的文件同名），里面用了没有引入的 `xpack`，未加载 |

最后一行是 25.9 里那条版本差别的实证。描述没加载时 dump 给出的 `description_files` 是一个空对象而不是空数组（没有文件时脚本给的是一个空表，`json.encode` 把它写成 `{}`），解码器把不是数组的值按没有文件读。2.8.7 的四个输出在 dump 之前都另有六行 `error: call string.match(xmake.lua, []) failed: malformed pattern (missing ']')!`（正常形状里参数是 `sub`），四个形状都有，原因没有追查；它们在 JSON 那一行之外，解析器不读（`testDumpOutputParsingFramesTheJsonAndRejectsBrokenRuns`）。入库的两份夹具是两个版本在第一种形状上的输出：`xmake_description_files_v3_1_2.json`（`C:\Program Files\xmake`，工程在 `E:\xmake-record-20261206\projects\good`）与 `xmake_description_files_v2_8_7.json`（`/usr/share/xmake`，工程在 `/home/jacky/xmake-audit-descfiles-20261206/projects/good`）。4 个变异抓住，全量 1590。

### 25.2 描述文件变化时重新问 xmake（`4ba54e20`）

**问题**。只有名为 `xmake.lua` 的文件变化才让插件再问一次 xmake。`includes` 加载的文件（如 `cfg/settings.lua`）保存之后不问，xmake 那边已经变了的东西插件不知道。用真实 xmake 走插件的完整链路（运行时级，输出 `save.txt` 与 `save2.txt`）：修前保存被包含的文件之后没有刷新被请求，修后有。

**规则**（`XMakeProjectFile.kt` 的 `isDescriptionVfsEvent(event, loaded)`，`loaded` 是 xmake 上次成功回答时报告加载的文件；一次失败的回答不算变化，所以失败之后手里仍是上一次成功的清单）：

1. 文件名是 `xmake.lua`（不分大小写）的文件的任何事件都算：它是根，也是目录 `includes` 加载的文件；xmake 回答之前、根没加载成功之后都靠它。
2. 被加载的 `.lua` 文件被保存算，因为 `includes` 可以写任何 `.lua` 文件名。
3. `.lua` 文件出现、移动、改名、删除，只要新旧路径里有一条落在某个被加载文件所在目录之下，或者有条被加载文件落在它之下（对文件来说就是它自己被加载过），就算：`includes` 写的是相对它所在目录的路径，原先找不到的文件现在开始被加载。含 `.lua` 文件的目录移动或改名同理，这时看的是目录的新旧路径：被加载的文件可以在它之下（工程用 `..` 加载上层的文件），它也可以落在被加载文件所在目录之下。
4. 一条路径被删除，而某个被加载的文件就在这条路径上或落在它之下，算：目录里的文件没有自己的事件，事件应用之后目录也读不了了。
5. 其余不算：xmake 没加载的模块文件被保存，别处出现的文本文件，等等。

**平台事实**（运行时级是在夹具里跑出来的，字节码级用 `javap` 读平台构建 263.7307.200）：

- `AsyncFileListener` 只有一个抽象方法 `prepareChange`，所以 `addAsyncFileListener { }` 的那段代码在事件应用之前运行：创建事件里 `file` 是 null，改名事件里文件还是旧名字。
- 两个监听阶段（前一个，以及 `VFS_CHANGES_BG` 的 `after`）都不在界面线程上，读锁与写锁都持有（输出 `executor1.txt`）。
- 删除之后文件 `isValid` 为 false，`name`、`path`、`isDirectory` 还能读，`children` 抛 `InvalidVirtualFileAccessException`；删一个目录只有目录自己的一个事件，里面的文件没有事件。
- `VFileEvent.getPath()` 在第一次被调用时取文件当时的路径并缓存（字节码级：`myCachedPath`，`computePath()` 就是文件的 `getPath()`），移动、改名的事件在应用前后取到的不是同一个。规则不靠它：读的是父目录、新旧名字这些在两个阶段下相同的字段，删除事件读的路径在删除之后还能读。
- `FileUtil.pathsEqual` 与 `FileUtil.isAncestor(File, File, strict)` 规范化路径，并跟随文件系统是否区分大小写。

所以事件里的位置只从事件的字段取，不从文件上读。

**自审里改掉的设计错误**（三轮自审，全部在提交之前）：

- 第一版让任何地方出现的 `.lua` 文件都算，会让无关的文件也触发刷新；改成按位置算。
- 第一版的目录分支漏了“把一个 `xmake.lua` 带进某个目录 `includes`”这一侧。
- 第一版手写路径比较，换成平台的 `FileUtil`。
- 起初以为执行器的监听在事件应用之后运行，实测在之前。
- 起初以为被删目录里的文件各有事件，实测只有一个；访问 `children` 还会产生一条 IDE 错误。
- `XMakeCompileCommandsSynchronizer` 自己的 VFS 监听与信息管理器的 `TOPIC` 订阅重复，删除。

**测试**。`XMakeProjectFileTest` 10 条，`XMakeInfoManagerTest` 新增 3 条。变异 20 个全抓住，其中三个起初存活：两个补了断言之后抓住（改名事件里属性是符号链接目标、值是路径的情况；大写的 `NEW.LUA`），一个补了一条测试之后抓住（没有目录的路径不应挡住其余路径，`testALoadedFileWithoutADirectoryDoesNotHideTheOthers`）。测试侧的两件事：测试框架把工程留给同一个类里的各个测试，所以 `XMakeInfoManagerTest` 的 `setUp` 先等目录服务第一次解析结束、再等它安静下来；夹具的文件在内存文件系统里，外部变化这条链路在夹具里走不到，所以在真实文件上用真实 xmake 的输出复核了路径比较（输出 `pred5.txt`、`pred6.txt`）。全量 1596 + 7。

**没有覆盖到的**：

- xmake 回答失败之后，修一个从未进过成功清单的被包含文件，不会触发刷新；要保存根文件，或者点 Refresh now。
- 路径经过 junction 或 `subst` 之后写法不同时会漏掉一次刷新（少报）。
- 经工具包路径映射之后的 WSL 路径写法没有验证。
- 早先在沙箱里观察到“刷新发现的、夹具之外的事件没有送到后台监听”，这个观察没有得到解释；单元测试走的是夹具自己的事件管线。

### 25.3 未闭合的 namespace 不再报（`5fec1d9b`）

**问题**。插件原来在文件末尾报 Unclosed Description domain (namespace).。实测 xmake 3.1.2（运行时级，输出在 `fix6-ns/`，定稿前又各跑三遍）：没写 `namespace_end()` 的描述照常加载，`xmake show -l targets` 以 0 退出，没有任何错误，只是 target 的全名变成 `test::test::test::hello`（闭合时是 `test::hello`），三遍都一样；被包含的文件没闭合、由根文件闭合时是 `test::hello`。推断（待验）：xmake 的 namespace 帧跨描述加载累积，疑似 xmake 自己的缺陷。编辑器探针：这个 issue 挂在文件末尾的位置上，4 个标识符没有一个携带它，所以它既不是 xmake 会报的错，也到不了任何标识符上。修法：删除这个 issue 和只为它存在的 `describe()`、`requiresExplicitEnd`；文件末尾照旧把帧合上，命名空间作用域照旧保持打开。红测 `testEofKeepsNamespaceScopeOpenWithoutUnclosedIssue`（修前报 Did not expect scope issue containing 'Unclosed'），2 个变异抓住（issue 回来；末尾不合帧）。

### 25.4 测试不再依赖机器上的 xmake（`13c74bba`）

原来多条测试读 PATH 上那个 xmake 的安装目录。修法：`XMakeModuleSearchEnvironment.environmentRoots(env, home)` 接收环境，`findXMakeInPath(env)` 同样，测试喂自己的 PATH 与主目录；`XMakeTestCase.publishInstallation(...)` 给测试自己造一棵安装树（临时目录，随测试删除），并发布带 `module_directories` 的安装布局。8 个测试类改完。把 xmake 从 PATH 里去掉再跑全量：改前先有 4 个失败，修掉之后又有 5 个失败，这 5 个用 grep 找不出来，只有在套件层面跑才暴露；改后在有 xmake 与没有 xmake 的两种 PATH 下全量都是 1596 + 7。11 个变异全抓住。

**xmake 的事实**（运行时级，dump 的 `install_layout.module_directories`，输出在 `fix7-envdirs/`）：没有设 `XMAKE_MODULES_DIR` 时是全局的 `.xmake\modules`、程序目录下的 `modules`、程序目录下的 `core/sandbox/modules/import`；设了以后它排在最前。与插件在目录未到时的环境回退顺序一致。

**构建上的事实**：给数据类加字段之后必须 `clean`，否则 Kotlin 增量编译留下旧的产物，这一轮撞到一次。

**没有覆盖到的**：`@builtin/` 的 includes 走环境回退（`findXMakeDirectory()`）的那条分支不再有测试，只有走目录的分支有；PATH 上是另一个版本的 xmake 时套件的表现没有验证。

### 25.5 根描述文件名的大小写（`3679f3c5`、`bf3a821b`）

**事实**：

- xmake 找根描述靠文件系统（`core/main.lua` 的 `main._find_root`，`os.isfile(path.join(dir, "xmake.lua"))`）。在 Windows 上 `XMAKE.LUA` 被当成根描述加载（运行时级，3.1.2）。
- 插件原来同时写了 `fileNames="xmake.lua"` 与 `fileNamesCaseInsensitive="xmake.lua"`。平台只留下一个区分大小写的关联（运行时级：`ExactFileNameMatcher xmake.lua ignoreCase=false`），`XMAKE.LUA` 是 `TextMateFileType`。`LanguageArchitectureTest` 钉的正是这组属性：钉了属性，没有测过另一种大小写。
- 平台的文件名索引区分大小写（运行时级：按 `xmake.lua` 查不到夹具里的 `XMAKE.LUA`；字节码级：三参数的 `getVirtualFilesByName` 走精确匹配，带 `caseSensitive` 参数的重载在传 false 时遍历范围内的全部文件名）。
- 平台按文件类型查索引是带键的查找（字节码级：`FileBasedIndex.getContainingFiles`）。
- 平台的虚拟文件系统在本机不区分大小写（运行时级，真实磁盘目录）：`findChild("xmake.lua")`、`findFileByRelativePath("cfg/xmake.lua")`、`LocalFileSystem.findFileByPath` 都找到了 `XMAKE.LUA`、`cfg/Xmake.lua`。夹具用的内存文件系统区分大小写。

**修法**。注册只留 `fileNamesCaseInsensitive`；方言变化后的重新解析从按名字查索引改成按文件类型查索引（`FileTypeIndex`），否则关着的大写根文件在方言变化后会停留在旧语法下；图标提供器按不分大小写的名字判断，它是插件一侧最后一处按精确名字判断的地方。红测各自独立：只改注册时，文件类型那条转绿，重新解析那条仍失败在 `ProjectLuaDialectTest.kt` 第 156 行的断言上。变异 5 个与 3 个，全部被断言抓住；其中把属性值写成大写是等价变异，只有钉属性值的那条测试失败。全量 1598 + 7 与 1600 + 7。

**全家族**。主代码里按名字判断是不是 `xmake.lua` 的地方逐个看过：`DescriptionFiles`、`ModuleFileFinder`、`IncludeFilePattern`、设置页都按路径找文件，跟随文件系统，不用改；信息管理器、横幅、项目视图装饰器早已不分大小写。

**影响与未决**。在区分大小写的文件系统上，xmake 不会把 `XMAKE.LUA` 当成根描述（文本级，按 `os.isfile` 的语义推出来，没有在 Linux 上实测），而插件会给它语言支持。这是有意接受的代价。另一个更大的问题留给用户定，见 25.9。

### 25.6 没闭合的长括号（`815c6fa0`，关闭 I-04）

**事实**。xmake 3.1.2 对没闭合的长字符串、长注释一律拒绝加载（运行时级）：`unfinished long string (starting at line 2) near <eof>`，`unfinished long comment (starting at line 2) near <eof>`，一级、二级等号都一样；闭合层级写错（`[[a]=]b]]`）是合法的。插件原来在 PSI 里没有错误元素，编辑器里没有错误高亮，后半文件只是变成字符串或注释的颜色；词法动作向词法器的错误监听器报 unfinished long string，而插件没有装自己的监听器，ANTLR 默认的监听器只往标准错误输出打印（文本级）。

**修法**。词法语法声明两个没有规则的 token，`UNTERMINATED_LONGSTRING` 与 `UNTERMINATED_LONG_COMMENT`（ANTLR 允许词法语法里的 `tokens {}`，末尾一项不能带逗号），扫描长括号的动作在文件先结束时把 token 换成它们；token 的范围不变，仍到文件末尾，和 Lua 的读法一致。两份几乎相同的扫描器合成一份。登记点 8 处：语法分析的 `string` 规则与 `startsCall`，BAD 着色，字符串 TokenSet，解析器的注释 TokenSet，格式化的注释 TokenSet，AST 的叶子类型，补全用的内容区间。引号处理器故意不含长字符串，不动。红测 `testLongBracketsTheirCloserNeverComes`（行为级：修前按字符串着色）。

**变异**。9 个里 8 个被断言抓住，1 个在 505 个用例上存活：把新 token 从 `LuaParserBase.startsCall` 里去掉。推断它是等价变异：这个判断只用在一处（`prefixexp` 里区分“名字是变量”和“名字是调用”），分析器靠前瞻本身就会因为变量分支接不下去而选回调用分支。保留这处登记，因为 `startsCall` 是语法里 `args` 起始集合的镜像。全量 1605 + 7。

**ANTLR 与构建上的两个事实**：

- 新 token 占 1、2 号，其余 token 的编号整体顺延两位。
- 只改词法语法之后，增量生成只重新生成词法器，留下旧的分析器，构建缓存还会把这对不一致的产物回放出来（任务显示 `FROM-CACHE`）。`clean` 加 `--no-build-cache --rerun-tasks` 才生成一致的一对。这一轮每次全量之后都比对 `LuaLexer.tokens` 与 `LuaParser.tokens`。

### 25.7 导航（`d12a79d1`、`281f5bc6`）

**import 的路径可以跳转**。`includes("x")` 的字符串带引用，`import("x")` 的不带（运行时级）。新增 `XMakeImportReferenceResolver`、`XMakeImportPsiReference`、`XMakeImportReferenceProvider`：解析走分析读模块时用的同一个查找（`ImportModuleFileResolver.resolveModuleFile`，带上 `rootdir`、`nolocal` 与 `add_moduledirs` 加的目录），所以不会给出分析自己都不认的目标；目标是模块的文件，模块是目录时是目录（xmake 把没有 `xmake.lua` 的目录当成模块目录，加载它下面的每一个 `.lua` 文件；`core/sandbox/module.lua` 的 `_find`，文本级）。引用挂在模块路径这一个字符串上，选项表里的字符串、别的名字的调用、被局部变量遮蔽的 `import` 都没有。8 条红测在改之前全部按行为失败，7 个变异全抓住。全量 1613 + 7。

**include 测试里的空断言**。`testMissingAndUnsupportedStaticPathsDoNotResolve` 与 `testQuestionMarkAndExclusionPatternsDoNotResolve` 在 `LuaString` 这个复合节点上取引用，而引用挂在叶子节点上，`string.references` 恒为空，两条断言恒真。两个变异（找不到加载时解析到所在文件；任何路径都解析到所在文件）证实了这一点：其它测试失败，这两条照常通过。改成读叶子上的引用之后，前一个变异被这两条测试抓住。

### 25.8 状态行与注释（`f27e3135`、`df531038`）

**状态行**。xmake 回答了但工程的描述没加载时，设置页原来仍写 `Last refresh: OK, <版本>.`。24.13 第 4 条那张表现在多一行：描述没加载时写 `Last refresh: OK, <版本>; the project's description did not load, so the scope kinds are xmake's own.`。红测 `testADescriptionThatDidNotLoadIsToldAsSuch`，3 个变异抓住（只在已加载时说、对任何答案都说、说的时候丢掉版本号）。全量 1614 + 7。

**注释**。四处写死“根作用域的种类是 target”的地方补上出处：`core/project/project.lua` 里 `project.interpreter` 的 `interp:rootscope_set("target")`（3.1.2 的第 863 行），加上 `core/base/interpreter.lua` 的 `_api_within_scope` 查找顺序。运行时级确认：根上的 `set_kind("binary")` 与 `add_defines(...)` 被 xmake 接受，并被 target 继承（`xmake show -t demo` 给出 `kind: binary` 与那条 define）。`semanticConfigurationDomainTypes` 的注释补上出处：`project._load_scope` 按种类加载描述里声明的域，target、option、rule、task、toolchain、package 六种（它另有两个调用，种类写作 `root` 与 `root.target`，读取的是根上的信息，源码注释是 load the root info；3.1.2 的第 394、417 行）。dump 脚本头部的用法说明改正：要在工程目录下运行，`project_scope_kinds` 与 `description_files` 来自 xmake 在那里加载的描述。`XMAKE_ROOT=y` 补上出处：`core/main.lua` 的 `main._limit_root`，xmake 默认拒绝以 root 用户运行。全量 1614 + 7。

### 25.9 没有做的、没有验证的、留给用户定的

**留给用户定：要不要给所有 `.lua` 文件语言支持**。审计时把它列为第 8 项，查清事实之后没有做，因为它是产品范围的取舍：

- 现状：只有名为 `xmake.lua` 的文件（不分大小写）得到插件的语言；其它 `.lua` 文件由平台的 TextMate 接手（沙箱里是 `TextMateFile`，语言是 `textmate`）；被 `includes` 加载的其它文件，分析按需临时解析（`PsiFileFactory.createFileFromText`）。
- 给每个 `.lua` 文件注册插件的语言，等于在整个 IDE 里认领 `*.lua`：与其它 Lua 插件冲突，并取代平台的 TextMate 支持。
- 它能给的只有语法一层。分析把 XMake 语言的每个文件都当成一个完整的描述作用域来读，而 xmake 给文件的角色取决于它怎么被加载：同一个解析放到模块文件上，顶层的 `import` 会被报 API 'import' is not available in description domain（第二十节 20.2 第 4 条的探针）。原作者把这件事推迟到“分析知道文件的角色”之后，这个判断这一轮没有找到推翻它的理由。
- 建议：维持只有一个文件名的设计；要给被包含的描述文件（如 `cfg.lua`）语义支持，前提是先让分析区分文件的角色，那是另一轮的工作。

**没有验证的**（除 25.2、25.4 已列的之外）：

- xmake 的 `includes("dir")` 加载 `dir/xmake.lua` 是 3.x 的行为（`interpreter.lua:1861`，对应 xmake #6026）；2.8.7 加载的是与写这条 `includes` 的文件同名的文件（运行时级，25.1 第 5 条的最后一行）。插件的 `IncludeFilePattern` 按 3.x 写，没有改：用 2.8.7 时，从根文件写出的目录 `includes` 两边一致；从别的文件写出的，插件的引用指到 `xmake.lua` 上（没有这个文件时什么也不指），而 xmake 加载的是同名文件（文本级推断）。
- 根上的 `add_deps("other")`、`set_config("opt", "v")` 在 3.1.2 上也被接受（运行时级，退出码 0）；插件把哪些 API 归给根，以 dump 的清单为准，这两次观察没有改动任何东西。
- `change-notes.html` 按发布版本写，最近一条是 1.4.25；这一轮面向用户的改动（横幅、状态行、import 路径跳转、长括号信号、大小写）留给下一次发布时写进去。

最终全量（`1b3099be`，加上本节的文档改动）：插件 226 个测试类 1614 个用例，工具 7 个，零失败。受保护的 `p1-minimal/xmake.lua` 的 sha256 没有变。
