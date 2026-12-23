<p align="center"><img src="docs/assets/lemonc.png" width="92" alt="LemonC"></p>
<h1 align="center">LemonC</h1>
<p align="center"><strong>A compiler that can compile itself.</strong><br>
Follow a Lemon program from its syntax tree to a running stack frame in Lemon Studio.</p>

<p align="center">
  <a href="https://github.com/yananlemon/LemonC/releases">Releases</a> ·
  <a href="#demo">Run a demo</a> ·
  <a href="#bootstrap">Verify self-hosting</a> ·
  <a href="README.zh-CN.md">简体中文</a>
</p>

<p align="center">
  <a href="https://github.com/yananlemon/LemonC/actions/workflows/ci.yml"><img src="https://github.com/yananlemon/LemonC/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-1c7071" alt="Apache-2.0"></a>
</p>

![Lemon Studio showing syntax, control flow and a replay of recursive Fibonacci calls](docs/assets/studio.gif)

**Where does the first call to `fib(4)` return?** Open [Orbit.lemon](studio-native/Orbit.lemon) in the full Windows edition. Run it, then scrub the execution timeline. Watch the stack grow as `fib(3)` calls `fib(2)`, then shrink as each call returns. The last array element becomes `3`. The recording uses real Studio snapshots with time compressed. The desktop interface is in Chinese.

<a id="demo"></a>

## Run the same program two ways

Lemon is a statically typed, C-like language. The Java compiler targets both the JVM and LemonVM. The self-hosted compiler targets LemonVM and runs on a small C++ host.

### Windows x64 · no Java required

[Build the CLI](native-vm/README.md) or, if available, unpack `LemonCLI-win64.zip` from [Releases](https://github.com/yananlemon/LemonC/releases) into `target/LemonCLI` in the repository. Keep `lemon.exe`, `front.lbc` and `back.lbc` together. Run from the repository root in PowerShell.

```powershell
.\target\LemonCLI\lemon.exe run .\studio-native\Orbit.lemon
```

### From source · JDK and Maven

```sh
mvn package
java -jar target/LemonC-0.2.0-jar-with-dependencies.jar studio-native/Orbit.lemon --run-vm
```

Expected output

```text
count=20, fib=3
```

For an interactive example, replace `Orbit.lemon` with [InputSort.lemon](studio-native/InputSort.lemon) and enter `5 9 3 7 1 4`. The first number sets the array length. The output is `1 3 4 7 9`.

## Read your first Lemon program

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

Save as `Squares.lemon`. It prints 0, 1, 4 and 9 on separate lines. Move the print statement below the loop to see a scope diagnostic for `i`.

| Explore | Start here |
|---|---|
| Records and shared fields | [Students.lemon](studio-native/Students.lemon) |
| Runtime-sized matrices | [Matrix.lemon](studio-native/Matrix.lemon) |
| Short-circuit jumps | [BackpatchDemo.lemon](examples/BackpatchDemo.lemon) · [Guide](docs/BACKPATCHING_CONTROL_FLOW.md) |
| Recursive sorting | [RecursiveMergeSort.lemon](examples/RecursiveMergeSort.lemon) |

<a id="bootstrap"></a>

## How Lemon compiles itself

Read the [lexer](studio-native/Lexer.lemon), [parser](studio-native/Parser.lemon) and [semantic checker](studio-native/Semantic.lemon) individually. The complete [front end](studio-native/GenerateIR.lemon) emits IR. The [back end](studio-native/EmitLbc.lemon) turns that IR into LemonVM bytecode.

```powershell
mvn package
.\studio-native\verify-toolchain.ps1
```

Java seeds the first compiler. The script recompiles both Lemon components twice, compares their SHA-256 hashes across generations and runs Fibonacci. The [C++ VM](native-vm/main.cpp) executes the resulting bytecode. The compiler does not emit standalone machine code.

## Choose an edition

| Edition | Best for |
|---|---|
| [Lemon Studio](studio-native/README.md) | Windows desktop. Use the full edition for AST, control flow, IR, JVM comparison and execution replay. |
| [Studio Native / CLI](native-vm/README.md) | Run trusted Lemon programs on Windows x64 without Java. The native edition omits Java-backed analysis. |
| [Java CLI](docs/LEMONC_FEATURES.md) | Compare JVM and LemonVM output or inspect IR with `--dump-ir` and `--dump-cfg`. |

Programs are single-file. File access depends on the host. The VM does not isolate untrusted programs. See the [language specification](docs/LEMON_LANGUAGE_SPEC.md) and [capability review](docs/LEMON_CAPABILITIES.md) in Chinese.

## Contribute

Run `mvn test`. A useful first contribution is a small program that exposes a discrepancy between backends. Include the source, command, expected result, actual output and OS in an [issue](https://github.com/yananlemon/LemonC/issues).

[Documentation](docs/DOCUMENTATION_INDEX.md) · [Architecture](docs/ARCHITECTURE.md) · [Apache License 2.0](LICENSE)
