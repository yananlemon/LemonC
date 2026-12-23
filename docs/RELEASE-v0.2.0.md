# LemonC v0.2.0 — The Self-Hosting Release

Lemon can now rebuild its own compiler. Both the front end and bytecode generator are written in Lemon. A C++ virtual machine runs the compiler and your programs on Windows x64 without a Java installation.

## Try it in a minute

Download **LemonCLI-win64.zip**, extract it and open PowerShell in the extracted directory. Save this as `Hello.lemon` alongside `lemon.exe`.

```lemon
class Hello {
    void main() {
        for (int i = 0; i < 3; i++) {
            printf("hello %d\n", i);
        }
    }
}
```

Run `.\lemon.exe run Hello.lemon`. Expect three lines, from `hello 0` to `hello 2`.

| Asset | Choose this for |
|---|---|
| LemonStudio-win64.zip | Full Windows IDE with execution replay, IR and JVM views. Includes a Java runtime |
| LemonStudioNative-win64.zip | Windows desktop editor and native runner without Java |
| LemonCLI-win64.zip | Windows command-line compiler and VM |
| LemonC.jar | Java compiler with JVM and LemonVM backends. Maven artifact version 0.2.0 |
| SHA256SUMS.txt | Compare the hash of each download with `Get-FileHash -Algorithm SHA256` |

## What to explore

- Open `Orbit.lemon` in the full Studio and step through recursive calls to see how a stack frame changes.
- Try strings, enums, record arrays, rectangular matrices and loop-scoped declarations.
- Build the repository with `mvn package` and run `.\studio-native\verify-toolchain.ps1` to reproduce the two-generation bootstrap.

## Verification and limits

The Windows x64 release candidate passed 457 Maven tests. All 87 example outputs matched in the native runner. Two consecutive native rebuilds reproduced the compiler bytecode. Both desktop archives passed their extraction and startup tests.

The native compiler emits LemonVM bytecode. Programs use a single source file. File access varies by host. Run only trusted input. Studio's interface is in Chinese.

## 中文摘要

Lemon 编写的前端和字节码生成器已能重新编译自身。Windows x64 用户可以直接使用免 Java 的原生 CLI 和桌面版。想查看语法树、控制流、JVM 对照和执行回放，请下载完整版。解压后保留目录结构，运行 `LemonStudio.exe`，打开同目录下的 `Orbit.lemon` 即可体验。
