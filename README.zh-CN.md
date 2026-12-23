<p align="center"><img src="docs/assets/lemonc.png" width="92" alt="LemonC"></p>
<h1 align="center">LemonC</h1>
<p align="center"><strong>一个能编译自己的编译器。</strong><br>
在 Lemon Studio 里，从语法树一路追踪到运行中的栈帧。</p>

<p align="center">
  <a href="https://github.com/yananlemon/LemonC/releases">发行版本</a> ·
  <a href="#demo">运行示例</a> ·
  <a href="#bootstrap">验证自举</a> ·
  <a href="README.md">English</a>
</p>

<p align="center">
  <a href="https://github.com/yananlemon/LemonC/actions/workflows/ci.yml"><img src="https://github.com/yananlemon/LemonC/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-1c7071" alt="Apache-2.0"></a>
</p>

![Lemon Studio 展示语法树、控制流与斐波那契递归调用回放](docs/assets/studio.gif)

**调用 `fib(4)` 时，第一层递归的结果会返回到哪里？** 用 Windows 完整版打开 [Orbit.lemon](studio-native/Orbit.lemon)，编译运行后拖动时间轴。观察 `fib(3)` 调用 `fib(2)` 时新增的栈帧，再看每层返回时栈帧如何消失。最终数组末项为 `3`。上图由真实 Studio 界面按执行进度采样，已压缩时间。

<a id="demo"></a>

## 用两种方式运行同一个程序

Lemon 是静态类型的类 C 语言。Java 编译器可以生成 JVM 和 LemonVM 字节码。用 Lemon 编写的自举编译器以 LemonVM 为目标，能在 C++ 宿主上独立运行。

### Windows x64 · 无需 Java

如[发行页](https://github.com/yananlemon/LemonC/releases)已提供预编译包，可获取 `LemonCLI-win64.zip` 并解压到仓库的 `target/LemonCLI`，或[从源码构建](native-vm/README.md)。请将 `lemon.exe`、`front.lbc` 和 `back.lbc` 放在一起。在仓库根目录执行以下 PowerShell 命令。

```powershell
.\target\LemonCLI\lemon.exe run .\studio-native\Orbit.lemon
```

### 从源码运行 · JDK 与 Maven

```sh
mvn package
java -jar target/LemonC-0.2.0-jar-with-dependencies.jar studio-native/Orbit.lemon --run-vm
```

预期输出

```text
count=20, fib=3
```

想试试交互输入，可将 `Orbit.lemon` 换成 [InputSort.lemon](studio-native/InputSort.lemon)，输入 `5 9 3 7 1 4`。第一个数决定数组长度，输出为 `1 3 4 7 9`。

## 读懂第一个 Lemon 程序

```lemon
class Squares {
    void main() {
        int values[4];
        for (int i = 0; i < values.length; i++) {
            values[i] = i * i;
            printf("%d\n", values[i]);
        }
    }
}
```

保存为 `Squares.lemon`，运行后逐行输出 0、1、4、9。试着将输出语句移到循环后面，观察编译器如何报告变量 `i` 已离开作用域。

| 想了解 | 从这里开始 |
|---|---|
| 结构体传参与字段修改 | [Students.lemon](studio-native/Students.lemon) |
| 运行时指定矩阵尺寸 | [Matrix.lemon](studio-native/Matrix.lemon) |
| 短路求值与跳转回填 | [BackpatchDemo.lemon](examples/BackpatchDemo.lemon) · [原理](docs/BACKPATCHING_CONTROL_FLOW.md) |
| 递归归并排序 | [RecursiveMergeSort.lemon](examples/RecursiveMergeSort.lemon) |

<a id="bootstrap"></a>

## Lemon 如何编译自己

可以先分别阅读[词法分析](studio-native/Lexer.lemon)、[语法分析](studio-native/Parser.lemon)和[语义检查](studio-native/Semantic.lemon)。完整[前端](studio-native/GenerateIR.lemon)输出 IR，[后端](studio-native/EmitLbc.lemon)将其转换为 LemonVM 字节码。

```powershell
mvn package
.\studio-native\verify-toolchain.ps1
```

Java 生成初始编译器。脚本用它连续两代重新编译前后端，逐一比较两代产物的 SHA-256，最后运行斐波那契示例。[C++ 虚拟机](native-vm/main.cpp)执行这些字节码。目前尚不直接生成独立机器码。

## 选择运行环境

| 版本 | 适合场景 |
|---|---|
| [Lemon Studio](studio-native/README.md) | Windows 桌面开发。完整版支持语法树、控制流、IR、JVM 对照和执行回放。 |
| [Studio Native / CLI](native-vm/README.md) | Windows x64 无 Java 运行可信程序。原生版不包含依赖 Java 的分析功能。 |
| [Java CLI](docs/LEMONC_FEATURES.md) | 对比 JVM 与 LemonVM 输出，使用 `--dump-ir` 和 `--dump-cfg` 检查中间表示。 |

当前程序使用单个源文件，文件读取取决于宿主。虚拟机不提供进程隔离，请只运行可信程序。详见[语言规范](docs/LEMON_LANGUAGE_SPEC.md)和[能力评估](docs/LEMON_CAPABILITIES.md)。

## 参与项目

运行 `mvn test`。如果两个后端运行同一程序得到不同结果，欢迎提交[问题报告](https://github.com/yananlemon/LemonC/issues)，附上最小源码、命令、预期结果、实际输出和系统版本。

[Documentation](docs/DOCUMENTATION_INDEX.md) · [Architecture](docs/ARCHITECTURE.md) · [Apache License 2.0](LICENSE)
