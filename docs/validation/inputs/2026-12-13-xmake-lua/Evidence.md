# 实验记录与复查方法

[回到架构审查](README.md) · [Luna 清单](Luna.md) · [观察输出](probe-results.txt)

## 基线与结论强度

- 工作区 `xmake-idea`，2026-12-13，提交 `90d80bab129f70035b5e18a109a34ce564a27c28`。只判断当前分支。未合并其他工作树的代码或预期。
- 顺序为生产代码、独立问题清单、官方资料与本机验证、历史审计及原有测试对照、额外平台探针。旧文档与测试只证明过去选择了什么。
- **插件实测**使用真实 IntelliJ Platform PSI、项目服务入口、仓库 `XMakeTestCase` 和假目录源。它直接查到诊断投影、引用与结构节点。未声称逐项验证了 UI 同时显示几条错误、整次重命名、真实大项目性能或所有版本兼容性。
- **运行实测**使用本机 `xmake v3.1.2+HEAD.5d21e9daf`。名称列表、官方实现和实际行为分别取证。`master` 源码于 2026-12-13 11:20 左右采集，文中五个关键文件与本机安装副本逐项比较，忽略 CR 后一致。版本串不单独作为安装 Lua 文件内容的证明。
- **静态观察**包含文件范围、显式依赖、调用顺序、缓存失效风险和未连接的模型。严重程度和改法是本次建议。

## 1　IntelliJ Platform 复现

从仓库根目录执行。JDK 25，项目 wrapper Gradle 9.6.1，CLion 2026.2。下列命令适用于本机已有离线依赖的环境。`review.gradle` 只在指定 `-I` 时给根项目附加 [探针目录](probe/DecemberReviewProbe.kt)，生产代码和 `src/test` 均未改。

```powershell
$report = 'docs/reports/2026-12-13-xmake-lua'
.\gradlew.bat --offline --no-configuration-cache --console=plain "-Pkotlin.compiler.execution.strategy=in-process" -I "$report/review.gradle" :test --tests io.xmake.lang.DecemberReviewProbe --tests '*XMakeDomainStructureViewElementTest' --tests '*XMakeImportedBindingReferenceTest' --tests '*PsiDomainContextQueryTest'

.\gradlew.bat --offline --no-configuration-cache --console=plain "-Pkotlin.compiler.execution.strategy=in-process" :test --tests 'io.xmake.lang.*' --tests 'io.xmake.project.language.*'
```

第一条最终共 39 个用例执行成功，含 34 个已有用例和 5 个观察方法。第二条没有附加脚本，XML 共 437 个测试套件、2,161 项、0 失败、0 错误、0 跳过，Gradle 报告 3 分 26 秒。两次结果不能相加。早先探针曾因跨盘增量缓存和一个插在冒号上的光标失败，已移到同盘、改用进程内编译并修正光标后复跑成功。

`REVIEW` 后的标识符观察依次为用例名、domain、配置种类、诊断列表、引用解析出的文本与偏移、推断类型和 parser 错误。合成声明的大偏移来自合成文件，不能当原文件坐标。`testTree` 有五次上限以安全观察重复。`testGrammar` 输出表达式节点文本列表。**探针输出旧行为，没有断言旧行为是正确答案。** 先按清单把对应场景转成有正确期望的仓库回归，再改实现。

| 观察名 | 在此版本看到了什么 | 验收时应检查 |
|---|---|---|
| `tree` | Namespace 0，Target 18 连续四次 | Target 为叶，祖先不会重现 |
| `localfun / callback` | 引用命中声明且同时 unresolved | 解析已绑定，参数的可调用性可未知 |
| `member / write / assignfield` | 同名局部抢走成员，写入没引用，字段冒充全局 | 引用解析、查找使用处与重命名三者一致 |
| `repeat / label / string` | until 条件、带空白的标签与点号产生误报 | 空白不改变角色，条件可见循环体局部 |
| `init / recur / hook` | 正确绑定外层、递归声明、target 实例 | 三个正例不退化 |
| `alias / key / super / before` | 指针错位、静态键被忽略、无继承名、死分支注入 | 对每个引用断言来源与位置 |
| `cold` | 目录不可用时误报 add_files | 不报确定错误，目录恢复后可解析 |
| `shadow / dot / helper` | 假结构、普通 helper 变成脚本 | 词法遮蔽和限定生效，普通函数依据调用上下文 |
| `mismatch / wrongEnd / nsEnd` | 不匹配的配置 end 未清配置，namespace_end 正常 | 前态、效果、后态分别测 |
| `rule / hookshadow / typeof` | 应推断时为空，非钩子和改写后仍是 target | owner 与首参分开，写入清除旧推断 |
| `zero / false / reopen` | 零参报错，false 自闭，重复目标丢预加载 | 见下方真实运行 |
| `parse / surface / policy` | 前缀赋值错误，位运算分组错误，短串吞换行，表成员成为函数，拼接片段被取名 | 语法树、执行模型、编辑中恢复分别验证 |

## 2　Xmake 行为样例

[脚本目录](probe/) 含本轮运行的最小案例。以下命令在独立临时目录重放，避免把测试项目混入插件仓库。使用新的目录，输出中的顺序与重复加载次数不作为断言。

```powershell
$ErrorActionPreference = 'Stop'
$probe = (Resolve-Path 'docs/reports/2026-12-13-xmake-lua/probe').Path
$work = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
New-Item -Type Directory -Path $work | Out-Null
Get-ChildItem -LiteralPath $probe -Filter '*.lua' | Copy-Item -Destination $work
Push-Location -LiteralPath $work
try {
    xmake --version
    foreach ($case in 'shadow','mismatch','zero','helper','reopen','hooks') {
        Write-Output $case
        Copy-Item -LiteralPath "$case.lua" -Destination 'xmake.lua' -Force
        xmake show -l targets
        if ($LASTEXITCODE -ne 0) { throw "xmake failed in $case" }
    }
    xmake lua probe.lua
    xmake lua exports.lua
} finally {
    Pop-Location
}
```

| 文件 | 运行观察，忽略控制码和重复打印 | 证明的范围 |
|---|---|---|
| [shadow](probe/shadow.lua) | `shadow ghost`，目标列表只有 real | 局部同名调用可不触发目标声明 |
| [mismatch](probe/mismatch.lua) | `LOADED b AFTER` | `target("a")` 后 `option_end()` 使随后的 add_defines 贡献到根 |
| [zero](probe/zero.lua) | `zero target`，`false target one`，`dictionary nil`，`observed one SHARED` | 零参、false、字典三种后继有别 |
| [helper](probe/helper.lua) | `helper demo FROM_HELPER`，`cb-ok`，`bits 1 true` | 描述侧普通函数能调用配置 API，脚本可调用参数，位运算有优先级。插件侧 helper 用的是同类的 add_files |
| [reopen](probe/reopen.lua) | `rule foo`，`repeat foo table ["ok"]`，含 `bar::app` | 目标规则 on_load 首参能取目标名，重复目标看到前次 add_imports |
| [hooks](probe/hooks.lua) | `target one 5`，`branch nil`，`alias table nil`，`inherit table function`，`after number`，`f called`，`anon nil function` | 真实回调内的成员、分支、别名、继承、改写和局部调用 |
| [probe](probe/probe.lua) 与 [helpers](probe/helpers.lua) | `alias table nil table one called`，`inherit table one one` | 捕获值、别名、main 可调用和继承写入可分别观察 |
| [exports](probe/exports.lua) 与 [tablet](probe/tablet.lua) | `surface table nil nil function`，`assign 1` | 普通沙箱未导出 M.answer 与 M.inner，导出 plain。调用结果可以作为字段赋值前缀 |

## 3　来源和适用界限

官方文档、文档仓库、源码、本机命令使用 `xmake-official-doc-extractor` 在临时目录重新提取，清单七组状态均为 ok。两份项目辅助导出仅用于导航。未将官方源码包、安装文件或历史夹具复制到报告中。

- 官方手册 [全量快照](https://xmake.io/llms-full.txt)、[全局接口](https://xmake.io/api/description/global-interfaces.html)、[目标](https://xmake.io/api/description/project-target.html)、[导入](https://xmake.io/api/scripts/builtin-modules/import.html) 及[文档仓库](https://github.com/xmake-io/xmake-docs/tree/master/docs/zh/api)。用于确认公开语法。加载、保存现场和绑定顺序以实际实现及上述运行补证。
- [Lua 词法约定](https://www.lua.org/manual/5.4/manual.html#3.1)、[控制结构](https://www.lua.org/manual/5.4/manual.html#3.3.4)、[优先级](https://www.lua.org/manual/5.4/manual.html#3.4.8)、[可见性](https://www.lua.org/manual/5.4/manual.html#3.5)。用于相关语法规则，没有将 Xmake 所有构建认定为同一种 Lua 运行时。
- JetBrains [PSI 引用](https://plugins.jetbrains.com/docs/intellij/psi-references.html)、[PSI 性能](https://plugins.jetbrains.com/docs/intellij/psi-performance.html)。用于解释引用与重复 PSI 遍历的风险，实际故障以本地夹具为准。

以下为官方 master 提取副本相对 `xmake/core` 的关键位置和规范化为 LF 后的 SHA-256 前 16 位，避免移动分支更新后仅凭行号套用。

| 源码 | 关心的行为 | 哈希前缀 |
|---|---|---|
| [base/interpreter.lua](https://github.com/xmake-io/xmake/blob/master/xmake/core/base/interpreter.lua#L218) | 218 配置结束，735 查找顺序，1066 入口，1817 includes，1987 namespace，2034 保存恢复 | `c2ee2e0964035d69` |
| [sandbox/sandbox.lua](https://github.com/xmake-io/xmake/blob/master/xmake/core/sandbox/sandbox.lua#L163) | 163 沙箱模块执行与环境差异 | `e9c541537dcb8edd` |
| [sandbox/modules/import/core/sandbox/module.lua](https://github.com/xmake-io/xmake/blob/master/xmake/core/sandbox/modules/import/core/sandbox/module.lua#L507) | 72 文件加载，507 导入入口，582 接口回退，627 继承，659 main，664 注入 | `37218dd6c0451ddc` |
| [base/table.lua](https://github.com/xmake-io/xmake/blob/master/xmake/core/base/table.lua#L231) | 231 函数合并、冲突与元方法 | `f02b70c6dd010c42` |
| [project/target.lua](https://github.com/xmake-io/xmake/blob/master/xmake/core/project/target.lua#L85) | 85 规则 on_load，2566 目标回调注入 | `af8348647c7e6ea7` |

### 目录代际

[已有 API 夹具](../../../src/test/kotlin/io/xmake/lang/XMakeRuntimeFixtures.kt#L3) 是 3.0.9 HEAD.2b184e178。与本机 `xmake show -l apis --json` 的七组按名称区分大小写对照。后者在本次提取中的 SHA-256 为 `7c587b08a345236636f8dae7854f7e321b0f0a150e07cf0a39986a287760b9e1`。

| 分组 | 夹具 | 本机 | 仅本机示例 |
|---|---:|---:|---|
| description_builtin_apis | 41 | 42 | add_addons |
| description_builtin_module_apis | 199 | 199 | 无 |
| description_scope_apis | 439 | 440 | package.add_vectorexts |
| script_builtin_apis | 38 | 38 | 无 |
| script_builtin_module_apis | 346 | 346 | 无 |
| script_extension_module_apis | 771 | 808 | core.package.addon.activate 等 |
| script_instance_apis | 388 | 393 | target:check_alignof 等 |

这些组中本机新增 44 个条目，未见仅旧夹具存在的条目。适合保留两代测试。列表不是类型签名、可见性、完整性或加载成功证明。

## 4　文件索引如何使用

[inventory.csv](inventory.csv) 每个受查生产文件一行。`luna_route` 是最接近的首个清单落点，关联任务还要看正文。`plugin_xml` 标识类名出现在插件注册中。顶层类型来自按行匹配的声明，`prod_files_mentioning_types` 与 `production_mentions` 是其他生产文件中提及这些类型名的文件数和文件名，移除注释后按单词匹配，含 import。无可识别类型留空。`test_files_mentioning_file_stem` 只按不带扩展名的文件名统计测试源码文本提及次数，每文件计一次。`lang_import_areas` 是显式 lang 导入的前两级。均为定位辅助；不解析同名符号、反射、扩展函数分派或可达性，不代表各文件的测试覆盖率。

## 5　未验证范围

没有连接实际项目的多工具链组合、未做大文件延迟或内存压测、未跑交互式发布验收，也未验证所有 Lua 方言、第三方自定义环境和所有动态路径。报告将这些放在对应的实测计划里。检查期间没有向上游发送消息或变更。
