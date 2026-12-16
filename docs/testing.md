# 怎样写测试、跑测试和验证插件

## `add_deps("core")` 该在哪一层测？

**它引用哪类声明？** 只需要函数名、参数位置和作用域时，用[普通 JUnit 测试](../src/test/kotlin/io/xmake/lang/xmake/analysis/arguments/XMakeDeclaredNameArgumentsTest.kt)。例如第二个依赖名也遵循所在作用域的[声明规则](../src/main/kotlin/io/xmake/lang/xmake/description/scope/XMakeDeclaredNameArguments.kt)。

```kotlin
@Test
fun laterDependenciesStillUseTheEnclosingKind() {
    assertEquals(ArgumentRole.TARGET_NAME, ArgumentRoles.roleAt("add_deps", 1, "target"))
    assertEquals(ArgumentRole.OPTION_NAME, ArgumentRoles.roleAt("add_deps", 1, "option"))
}
```

**源码解析出了什么？** 在 [XMakeTestCase](../src/test/kotlin/io/xmake/lang/XMakeTestCase.kt) 中用 [parseXMakeLua](../src/test/kotlin/io/xmake/lang/XMakePsi.kt) 按项目的 Lua 方言创建 PSI 文件，无需打开编辑器。适合检查[语法树](../src/test/kotlin/io/xmake/lang/lua/parser/LuaGrammarSurfaceTest.kt)和单文件分析。

```kotlin
fun testDependencyCall() {
    val file = parseXMakeLua("""add_deps("core")""")
    val call = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single()
    assertEquals("add_deps", call.calleeName)
}
```

**光标处能跳到哪里？改名后哪些地方会变？** 在 `XMakeTestCase` 中把连续操作放进同一个 [`editor` 块](../src/test/kotlin/io/xmake/lang/test/dsl/IdeScenarioDsl.kt)。分开调用场景的 `reference {}` 和 `editor {}` 会重新打开初始源码，丢失上一步的编辑现场。

```kotlin
fun testRenameFromDependency() {
    code {
        """
        target("core")
        target_end()
        target("demo")
            add_deps("co<caret>re")
        target_end()
        """
    }.editor {
        reference { assertEquals(file.text.indexOf("\"core\""), resolves().textRange.startOffset) }
        renameAtCaret("base")
            .documentContains("""target("base")""")
            .documentContains("""add_deps("base")""")
    }
}
```

跨文件时在 `code {}` 里用 `file(path, text)` 添加[项目文件](../src/test/kotlin/io/xmake/lang/xmake/ide/reference/XMakeDeclaredNameRenameTest.kt)。`XMakeTestCase` 默认使用录制的 API，项目模块查找不会回退到开发机的 Xmake。要测试安装目录里的模块，用 `publishInstallation("modules/hello.lua" to "function greet() end")` 创建临时安装。

[异步测试](../src/test/kotlin/io/xmake/project/ProjectTestEnvironment.kt)等待可观察的结果。比如先订阅目录变化，再修改配置，限时等待通知并检查目录是否可用。用信号控制先后，避免固定休眠、猜测线程调度或断言内部方法调用次数。

## 本地跑哪些测试？

在仓库根目录执行，使用 JDK 25。Windows 下把 `./gradlew` 换成 `.\gradlew.bat`。

```sh
./gradlew :test --tests 'io.xmake.lang.xmake.ide.reference.XMakeDeclaredNameRenameTest'
./gradlew test
./gradlew :parallelTest
./gradlew :tools:xmake-docs-snapshot:test
```

`test` 覆盖各项目。筛选根项目用例时用 `:test --tests`，避免把筛选条件传给子项目。[`:parallelTest`](../build.gradle.kts) 按类把根项目测试分给两个 IDE，嵌套类同组。它不包含[工具测试](../tools/xmake-docs-snapshot/build.gradle.kts)，可用最后一条命令补跑。

根 `:test` 使用测试 IDE 沙箱，仍沿用宿主的用户目录和临时目录。并行两片各用 `build/idea-sandbox/parallelTest1/` 和 `build/idea-sandbox/parallelTest2/`，除了独立的 `config`、`system`、`log`、`plugins`，还各自设置 `home` 和 `tmp`。复跑会沿用各自目录。

两片通过后看 `build/reports/tests/parallelTest/index.html`。若某片失败，直接看该片的报告，例如 `build/reports/tests/parallelTest2/index.html` 和 `build/test-results/parallelTest2/`。

## 怎样验证插件兼容性？

```sh
./gradlew :verifyPlugin -PverifierIde=CL
./gradlew :verifyPlugin -PverifierIde=IU -PverifierArchive=build/distributions/xmake-idea.zip
```

`CL` 选 CLion，`IU` 选 IntelliJ IDEA，省略 `-PverifierIde` 会验证两者。默认先构建插件。指定 `-PverifierArchive` 会直接验证已有的 ZIP，路径相对仓库根目录。单个 IDE 的报告在 `build/reports/pluginVerifier-CL/` 或 `build/reports/pluginVerifier-IU/`。

在自己的 fork 中进入 **Actions → Build → Run workflow**，选择待验证分支。勾选 `verify_only` 后，[工作流](../.github/workflows/build.yaml)只打包一次，CLion 和 IntelliJ IDEA 分别验证同一份 ZIP，跳过测试。取消勾选会运行完整工作流。
