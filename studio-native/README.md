# Lemon Studio

Windows x64 原生 C++17 应用。Qt Widgets 管理编辑器与面板，QGraphicsView 使用 QOpenGLWidget 视口。图形设备不支持 OpenGL 时可以运行 LemonStudio.exe --raster。

## 构建与运行

在仓库根目录用 PowerShell 7 执行以下命令。

```powershell
pwsh -File .\studio-native\build.ps1
.\target\LemonStudio\LemonStudio.exe
```

脚本参数 -Qt、-Tools、-Jdk 分别指向 Qt 6.10 mingw_64、含 mingw1310_64 与 Ninja 的 Qt Tools 和 JDK 21。需要 CMake。复制发行版时保留整个 target\LemonStudio 文件夹。target 会被 Maven clean 移除。

程序启动时编译 Orbit.lemon。打开可选择 examples 中的文件。F5 重新编译，Ctrl+S 另存为。单击节点定位源码，双击含子节点的节点深入，滚轮缩放，拖动画布平移。执行回放中拖动滑块查看各帧的变量、堆和输出。

## 原生运行与精简版

完整版按 F5 使用 Java 引擎，保留可视化、断点和回放。打包脚本安装原生工具链后，可按 F7 使用 C++ LemonVM。精简版按 F5 直接原生运行，无需安装 Java，不提供实时检查、图形分析、断点和回放。两版均可用 Shift+F5 停止。

原生运行使用编辑器当前内容，包括尚未保存的修改。运行前请在程序输入面板填好数据，执行中不会弹窗提问。原生工具链的文件读取仅支持当前源码文件名。遇到不支持的程序，可在完整版按 F5 对照。

先按上文构建完整版，并准备好 target\LemonCLI 下的 lemon.exe、front.lbc 和 back.lbc。需要重新构建 CLI 时，给 native-vm\build.ps1 的 -Seed 参数传入包含 front.lbc 和 back.lbc 的种子目录。随后在仓库根目录执行以下命令。

```powershell
pwsh -File .\studio-native\package-native.ps1
pwsh -File .\studio-native\verify-native-package.ps1
```

打包脚本同时更新完整版的 native 目录和精简版 target\LemonStudioNative。分发时使用 target\LemonStudioNative-win64.zip，完整解压后启动 LemonStudio.exe。验收脚本在 target 下新建独立目录，检查压缩包内容，并在清空 JAVA_HOME、仅保留系统 PATH 的环境中测试示例、未保存修改、标准输入和语义错误。完整版运行 LemonStudio.exe --test --test-native 还会验证切回 Java 引擎。

## 数据和验证

Bridge 以独立进程调用本仓库 StudioEngine，使用 UTF-8 文件传递请求和结果。每次运行最多记录 2000 步。关闭应用时释放临时目录。无需 HTTP 端口。原 Web Studio 保留。

LemonStudio.exe --test 运行内置示例，遍历六页，写入 test-0.png 至 test-5.png，并检查最终输出和 OpenGL 帧。--test --raster 测试软件路径。测试要求程序目录可写。退出码 0 表示通过，3 表示断言失败，5 表示超时。


## 编辑和检查

打开文件后，停笔约 450 毫秒触发异步词法、语法和语义检查。红色波浪线标记错误，底部列出行列和原因。F5 编译运行。Ctrl+S 保存，Ctrl+Shift+S 另存为，Ctrl+F 查找，Ctrl+H 替换。查找区分大小写。编辑器支持括号配对及换行自动缩进。

打开 examples/Greeting.lemon，按 F5 依次输入姓名、小数和单个字符。也可在程序输入页先填两行，例如第一行 Andy Lee，第二行 98.5 A。

## 实时调试与回放

打开 Matrix.lemon，可在 `total += a[i][j];` 行按 F9，再按 F5。到达该行前 LemonVM 暂停，执行页显示下一条指令、调用栈、寄存器、堆和当前输出。也可用 F6 从首个有源码位置的指令开始。

| 按键 | 暂停期间的操作 |
| --- | --- |
| Ctrl+F5 | 继续至下一断点或结束 |
| F10 | 逐过程，跳过调用 |
| F11 | 进入调用 |
| Shift+F11 | 跳出当前函数 |
| Shift+F5 | 终止运行 |

“下一条指令”只执行一条 VM 指令。暂停时修改的断点在恢复时同步。运行时点暂停，请求在每 4096 条指令的检查点生效。运行期间源码只读，先停止再编辑。

实时暂停期间的时间轴保留最近 128 个停点。拖动时间轴只浏览历史，继续时从真实暂停点恢复。结束后的逐指令回放保留开头 2000 条指令，超出范围的运行异常另附现场快照。实时断点与单步不受回放长度限制。堆数组表预览前 64 项，更多元素可切换到数组图。

## 数组图与递归图

F5 运行后打开「执行回放」。实时暂停和历史回放共用这两个视图。

- 左侧「递归图」按实际调用生成节点。蓝色为当前函数，黄色为等待返回的调用，绿色为已返回，灰色为尚未进入。单击节点查看进入现场，Shift + 单击查看离开后的现场。可拖动画布、Ctrl + 滚轮缩放或点「适应窗口」。实时调试时只显示保留的暂停现场中出现的调用，未记录的调用和返回值不会补造。
- 右侧「数组图」可选数组、网格或柱状图。蓝色标记刚读取的位置，橙色标记刚写入的位置。点击元素查看下标与完整值。紫色标记来自当前函数的 i、j、k 整数变量，仅供对照。矩阵按行列坐标分块，每页最多 4 行 6 列。手动翻页会关闭跟随读写。
- 连续回放根据每次写入还原第 64 号及之后的元素。实时暂停和超出回放范围的异常现场独立保存前 16384 个元素，更远处未采集的值显示省略号。实时图的读写标记对应暂停前最后一条已执行指令。

### 试用

1. 在 Orbit.lemon 中运行并播放，观察 fib(4) 的两个递归分支。点击不同的 fib(2) 可查看各自的栈帧。
2. 打开 examples/Matrix.lemon，运行后查看数组图中的 [0][2] 和 [1][0]，最终分别为 7 与 11。
3. 打开 examples/InputSort.lemon，在程序输入填写 5 8 3 9 1 4，按 F5，选择柱状图后播放。排序结果为 1 3 4 8 9。

## 源码联动

打开 examples/Students.lemon，按 F5。点击第 25 行 students[0].score 的赋值，切换词法分析、语法树、控制流、双后端和执行回放。顶部显示当前行列。双后端的蓝色标注表示同一源码行，黄色标注表示范围包含选中列。移动汇编窗口光标可反查源码。

点击第 15 行 for 可查看对应的回填事件。普通赋值未必产生回填事件。控制流图中显示基本块进入次数和跳转次数，虚线标识未经过的边。统计覆盖本次实际执行，包括超出逐指令回放窗口的部分。

在第 16 行切到执行回放，点击「下一次命中」可在保留的不同循环现场间切换。实时暂停时也可切换查看编译结果，回到执行页后仍从原停点继续。全程控制流计数在进程结束后显示。

## 中间代码 IR

打开 examples/Flow.lemon，按 F5。程序输出 43 113，分别对应两个分支。进入「中间代码 IR」，在左侧点第 10 行 `amount + 3`。

- 上方表格按函数列出指令编号、源码行、基本块、操作码及类型化 IR。编号从 0 开始，仅在当前函数和版本内有效。
- 下方蓝色节点表示输入，黄色为选中的指令，绿色为使用该结果的指令。点击有编号的节点，可沿依赖链向前或向后追踪，并同步源码。第 10 行的加法依赖第 6 或第 8 行产生的 amount，也依赖常量 3。
- 选择第 3 行并打开「本行优化对比」，可查看表达式 (2 + 3) * 4 在优化前后的真实 IR。上方指令总数包含跳转指令，寄存器数包含参数、局部变量和临时量。切换版本只改变显示，实际执行的版本有「本次运行」标记。
- 实时暂停时也可查看 IR。切换到双后端或执行回放沿用当前源码位置。回放和后端指令对应本次运行版本。

依赖图通过基本块前驱追溯虚拟寄存器的可能定义。遇到重新赋值时终止该路径，循环回边可指向编号更大的指令。它不跟踪跨函数内部依赖、堆元素别名或具体某次执行选择的分支。对照的两份 IR 分别由原始和优化后的 Typed AST 生成，不对第二份 IR 执行用户程序。

## 用 Lemon 扫描自己的源码

在 Studio 打开安装目录下的 `examples/Lexer.lemon`，按 F5。输出每行依次给出起止行列、Token 类型和转义后的文本。行列从 1 开始，结束位置不包含在内。最后一行应以 `EOF EOF` 结尾。可在类声明前加一行空行，不保存直接按 F5，观察首个 Token 移到第 2 行。

打包后也可从仓库根目录用 PowerShell 运行。

```powershell
Push-Location studio-native
try {
    java -jar ../target/LemonC-0.1-beta-jar-with-dependencies.jar Lexer.lemon --run-vm
} finally {
    Pop-Location
}
```

- 命令行下，`std.file.readText(path)` 按 UTF-8 读取文件，相对路径按进程工作目录解析。只运行可信程序。
- Studio 只允许读取与当前类同名的虚拟源码文件，内容来自编辑器。其他路径会报错。
- `std.str.substring(text, start, end)` 用从 0 开始的 UTF-16 下标截取左闭右开区间。下标越界会报错。
- `std.str.isLetter(c)` 和 `std.str.isDigit(c)` 判断单个 char 的 Unicode 字母和十进制数字属性。
- 可运行 `LemonStudio.exe --test --test-lexer --raster` 验证桌面程序。Maven 测试 `VmBytecodeRoundTripTest.lemonLexerMatchesJavaAfterBytecodeReload` 将 Lemon 词法器编译并重新加载字节码，逐项对照 Java 词法器的结果。

词法器用 `TokenKind` 枚举区分词法类别。调用 `init(cursor)` 后，可以反复调用 `nextToken(text, cursor, token)` 读取一项，复用同一个 `Token`。调用方需要保留上一个词法单元时，应先复制它的字段。`token.word` 保存解码后的文本，只有打印时才转义。遇到 `TokenKind.Invalid` 时读取 `row`、`column` 和 `word` 获取错误位置及原因，遇到 `TokenKind.EOF` 时结束。

回放快照中，超过 256 个 UTF-16 单元的运行时字符串仅显示开头和完整长度。程序中的字符串和最终输出不受影响。

该程序输出词法单元，遇到词法错误时报告首个错误的位置并停止。当前编译器仍使用 Java 前端。

## 用 Lemon 构建语法树

在 Studio 打开 `examples/Parser.lemon` 并按 F5。程序读取编辑器中的自身源码，先调用 `nextToken`，再用递归下降和按优先级解析表达式的方法构建 AST。输出面板显示 Lemon 程序生成的节点表。Studio 原有语法树视图仍由 Java 编译器提供。

首行列出根节点、节点总数和不含 EOF 的 Token 数。每个节点占一行，依次为节点编号、类别、首个子节点、下一个兄弟节点、锚点行列、锚点文本。编号从 1 开始，0 代表空引用。例如以下输出表示节点 2 是程序根节点的第一个子节点，节点 3 是类名，节点 4 是类名之后的枚举声明。

```text
1 Program 2 0 1:1 class
2 Class 3 0 1:1 class
3 Name 0 4 1:7 Parser
4 Enum 5 65 3:5 enum
```

`program(p, tokens, tree)` 返回根节点编号。在内存中通过 `tree[id].first` 和 `tree[id].sibling` 遍历，`tokens[tree[id].anchor]` 给出对应词法单元。二元操作以运算符为锚点，两个子节点分别是左右操作数。`for` 的三个可省略部分用 `Empty` 占位。当前限制语句和表达式合计嵌套 128 层。词法失败输出 `LEX ERROR`，语法失败输出 `ERROR` 和首个出错位置。名称绑定、类型检查和代码生成仍由 Java 编译器完成。

从仓库根目录运行下面的 PowerShell 命令可用 JVM 分析其他文件。保留编译产物，在目标目录中将待分析的源文本副本命名为 `Parser.lemon`，不要覆盖仓库里的解析器源码。

```powershell
$jar = (Resolve-Path target/LemonC-0.1-beta-jar-with-dependencies.jar).Path
$work = New-Item -ItemType Directory -Path (Join-Path $env:TEMP ([guid]::NewGuid().ToString()))
Copy-Item studio-native/Parser.lemon $work
Copy-Item examples/Fib.lemon $work
Push-Location $work
try {
    java -jar $jar Parser.lemon
    if ($LASTEXITCODE -ne 0) { throw "Compilation failed" }
    Copy-Item Fib.lemon Parser.lemon -Force
    java -cp target/lemonc Parser
} finally {
    Pop-Location
}
```

Lemon 暂无多文件导入。`Lexer.lemon` 是共享词法代码的维护入口。修改后运行 `./studio-native/sync-parser-lexer.ps1` 同步两个标记区，再执行 `mvn -Dtest=LemonParserTest test`。测试会检查同步状态、示例语法树连通性、表达式结构、错误位置和嵌套限制。桌面自测命令为 `LemonStudio.exe --test --test-parser --raster`。

## 用 Lemon 检查语义

在 Studio 打开 `examples/Semantic.lemon`，按 F5 检查分析器自身。编辑器中的当前源码作为输入。成功时输出 `SEMANTIC OK` 以及 AST 节点数、方法数和名称绑定数。绑定数统计引用位置，同一个变量被多次引用会计入多次。

要检查自己的程序，先在仓库根目录执行 `mvn package`，再运行以下 PowerShell 命令。脚本在临时目录编译分析器，将指定文件作为输入数据传给分析器。它不会执行待检查程序，也不会修改源文件。可用 `-Java` 指定 Java 可执行文件路径。

```powershell
./studio-native/check-semantic.ps1 examples/Fib.lemon
./studio-native/check-semantic.ps1 examples/errors/SemanticFail.lemon
```

第一条命令返回 0。第二条返回 1，并报告 `SEMANTIC ERROR 6:13 outside loop`，表示第 6 行第 13 列出现循环外的 break。词法、语法和语义阶段分别用 `LEX ERROR`、`ERROR`、`SEMANTIC ERROR` 标明首个错误。行列从 1 开始。独立分析器接受任意类名，文件名与类名是否一致仍由正式编译器检查。

### 实现和验证

- `signatures` 先登记全部方法及形参，支持前向调用和相互递归。`analyze` 再逐个检查方法体。块结束后恢复进入时的变量链。
- `Fact` 数组按 AST 节点号索引。`type` 保存变量或表达式的类型，`binding` 保存已解析的声明节点编号。数组维度和具名枚举、结构体类型保留到语义检查结束。
- `flow` 为每个可见变量保留一个赋值标记。汇合时只保留所有可达路径都已赋值的变量。`#` 表示当前路径不可达。循环分别汇总 break 和 continue 路径。条件分析只识别布尔字面量。表达式检查有 128 层递归限制。
- Lemon 版本仍是独立实验前端。检查通过不保证与 Java 编译器所有诊断完全一致，也不会生成 IR。Studio 的正式诊断和编译仍由 Java 前端提供。
- 修改共享代码后运行 `./studio-native/sync-parser-lexer.ps1`，按 Lexer、Parser、Semantic 的顺序同步。执行 `mvn -Dtest=LemonSemanticTest test` 验证样例结果、类型错误、作用域和控制流。桌面自测命令为 `LemonStudio.exe --test --test-semantic --raster`。

## 第四阶段 · Lemon 生成 IR 与两代自编译

在 Studio 打开 `examples/GenerateIR.lemon`，按 F5。输出从 `CLASS GenerateIR` 开始，以 `DONE` 结束。这里显示的是 Lemon 程序为自身生成的文本 IR。Studio 原有的编译、调试和图形化 IR 面板仍使用 Java 编译链。

从仓库根目录在 PowerShell 中完成构建和验证。

```powershell
mvn package
./studio-native/verify-bootstrap.ps1
```

脚本在 target 下新建独立目录并保留 stage1.lbc 和 stage2.lbc。它比较两个文件的 SHA-256，再用第二代编译器运行 Fib.lemon，递归和循环结果应均为 144。可用 `-Java` 指定 Java 可执行文件路径。只加载可信的编译器和程序。

- 第一代使用 Java 编译器构造种子。种子运行 GenerateIR.lemon 的词法、语法、语义和 IR 生成逻辑，输入是它自己的源码。
- 第二代从 stage1.lbc 加载编译器，重新处理同一份源码。两个阶段都使用 Java 的 BootstrapIrReader、IrVerifier、IrToVmTranslator 和 VmBytecodeWriter，以及 Java 实现的 LemonVM。
- 一致性验证表明这份源码在当前工具链下能够稳定地重新生成编译产物。独立的 Lemon 字节码后端仍待实现。

也可直接用打包后的命令行接口处理自己的程序。把脚本输出的编译器路径填入下方变量。

```powershell
$compiler = Read-Host 'stage2.lbc path'
$cli = @('-cp', 'target/LemonC-0.1-beta-jar-with-dependencies.jar', 'site.ilemon.bootstrap.Bootstrap')
java @cli $compiler examples/Fib.lemon --ir
java @cli $compiler examples/Fib.lemon --run
```

首参数支持 GenerateIR.lemon、编译器 IR 或编译器 LBC。第二个参数为待编译的源码。选项 `--ir` 和 `--lbc` 后可追加新文件路径，默认输出 UTF-8 文本，拒绝覆盖现有文件。`--run` 在 LemonVM 执行，文件读取仅提供当前类同名的源码。此入口沿用实验语义分析器的限制。

维护时运行 `./studio-native/sync-parser-lexer.ps1`，它依次同步 Lexer、Parser、Semantic 和 GenerateIR 的共享区。回归入口为 `mvn -Dtest=LemonIrBootstrapTest test`。桌面自测入口为 `LemonStudio.exe --test --test-generate-ir --raster`。

## 第五阶段 · 用 Lemon 生成 LemonVM 字节码

`GenerateIR.lemon` 负责源码到文本 IR，`EmitLbc.lemon` 负责文本 IR 到 LemonVM 的版本 1 文本字节码。后端按函数处理，第一遍为参数和局部寄存器分配栈槽并登记常量，第二遍生成指令。返回地址位于参数和局部变量之间，比较指令使用独立标签，调用按实参顺序压栈并从 `_RetVal` 取回结果。

在项目根目录执行以下 PowerShell 命令。可用 `-Java` 指定 Java 可执行文件路径。

```powershell
mvn package
./studio-native/verify-toolchain.ps1
```

脚本在新建的 `target/toolchain-*` 目录保留三组文件。只运行可信的编译器和程序。

| 代次 | 文件 | 生成方式 |
|---|---|---|
| 0 | front0.lbc、back0.lbc | 第四阶段的种子工具链，使用 Java 字节码生成器 |
| 1 | front1.lbc、back1.lbc | 第 0 代的两个 Lemon 程序分别处理前端和后端源码 |
| 2 | front2.lbc、back2.lbc | 第 1 代重复上述过程 |

脚本分别比较第 1 代和第 2 代前端、后端的 SHA-256，再用第 2 代编译运行 Fib。预期递归和循环均输出 144。后续只需保留配套的 front2.lbc 和 back2.lbc，就可以跳过种子创建步骤。

```powershell
$dir = Read-Host '验证脚本输出的 Artifacts 目录'
$cli = @('-Xmx768m', '-cp', 'target/LemonC-0.1-beta-jar-with-dependencies.jar',
         'site.ilemon.bootstrap.LemonToolchain', "$dir/front2.lbc", "$dir/back2.lbc")
java @cli examples/Fib.lemon --run
java @cli examples/Fib.lemon "$dir/Fib.lbc"
```

输出文件必须是新路径。编译时宿主把输入源码和 IR 分别映射到虚拟文件 `GenerateIR.lemon`、`input.ir`。后端只接受前端生成的规范格式，不能直接在 Studio 按 F5 读取硬盘上的 IR。运行目标程序时只允许读取当前输入文件同名的源码。

第 1 代起，Java 宿主只负责串联程序、输入输出、解析字节码和运行 LemonVM，编译路径不经过 Java 的源码前端、IR 读取器或字节码生成器。这里没有完整复刻 Java 的 IrVerifier，实验编译器也没有替换正式的 LemonC 命令。此流程不生成原生机器码。回归测试为 `mvn -Dtest=LemonToolchainTest test`。
