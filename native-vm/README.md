# Lemon 原生命令行工具 · Windows x64

将 `target/LemonCLI-win64.zip` 解压到同一目录。保留三个文件，运行无需 Java、Qt、Python 或外部编译器。

| 文件 | 用途 |
|---|---|
| lemon.exe | C++17 LemonVM、字节码加载器、命令行入口 |
| front.lbc | Lemon 编写的前端，从源码生成 IR |
| back.lbc | Lemon 编写的后端，从 IR 生成字节码 |

## 运行

在解压目录打开 PowerShell，新建 UTF-8 文件 `Hello.lemon`。

```lemon
class Hello {
    void main() {
        printf("Hello Lemon!\n");
    }
}
```

```powershell
.\lemon.exe run Hello.lemon
.\lemon.exe build Hello.lemon Hello.lbc
.\lemon.exe exec Hello.lbc
```

`build` 拒绝覆盖已有文件。`exec` 只需要 EXE 和目标字节码。文件内容和标准输入输出按 UTF-8 处理。仅运行可信的源码和字节码，虚拟机没有提供进程隔离。

## 构建与验收

从仓库根目录执行，使用支持 C++17 的 Windows x64 MinGW-w64。参数 Seed 指向解压目录，或第五阶段 verify-toolchain.ps1 生成的目录。种子与当前前后端源文件需要匹配。首次从零构建种子仍需第五阶段工具链。

```powershell
./native-vm/build.ps1 -Seed ./target/LemonCLI -Compiler g++.exe
python native-vm/verify.py target/LemonCLI
```

构建脚本用新 EXE 重新编译前后端，核对 SHA-256 后再打包。测试脚本清空子进程 PATH，去除 Java 环境变量，验证示例清单、输入、诊断和两代自编译。Python 只用于测试。`ops.inc` 与 Java Opcode 的助记符和操作数数量对应，`unicode.inc` 保存 BMP 字母与十进制数字的分类区间。

## 当前边界

- 沿用实验自举编译器。正式 LemonC、JVM 后端和 Studio 尚未迁移到原生运行时。
- 编译器各阶段和目标程序分别有一亿条指令的执行上限。单个数组最多 16,777,216 个元素，栈最多 1,048,576 个槽。
- `run` 只允许读取当前输入文件同名的源码缓冲区。`exec` 没有源码缓冲区，不开放任意磁盘文件读取。
- 仅验证 Windows x64。浮点格式、极端数值、Unicode 版本和错误文本可能与 Java 实现有差异。
