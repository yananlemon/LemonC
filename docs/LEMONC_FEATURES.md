# LemonC 功能手册

本文档按功能维度列出 LemonC 当前支持的语言能力和编译器能力。所有“运行输出”均来自 `examples/example-output-manifest.tsv` 中的端到端输出基线，也就是 `.lemon` 源程序经 LemonC 编译后，在 JVM 后端与 LemonVM 后端执行得到的一致结果。

## 1. 编译链路

LemonC 的主链路是：

```text
Lemon source (.lemon)
  -> Lexer tokens
  -> Parser AST
  -> Semantic analysis -> immutable Typed-AST
  -> Typed-AST optimization
  -> LemonIR
  -> IrVerifier
  -> JVM backend: JVM instruction IR -> Jasmin assembly -> JVM .class -> JVM execution output
  -> VM backend: LemonVM bytecode -> LemonVM execution output
```

命令行入口：

```bash
java -jar target/LemonC-0.1-beta-jar-with-dependencies.jar examples/HelloWorld.lemon
java -cp target/lemonc HelloWorld
```

运行 LemonVM 后端：

```bash
java -jar target/LemonC-0.1-beta-jar-with-dependencies.jar examples/HelloWorld.lemon --run-vm
```

可选教学输出：

```bash
java -jar target/LemonC-0.1-beta-jar-with-dependencies.jar examples/ModTest.lemon --dump-tokens --dump-ast --dump-ir
java -jar target/LemonC-0.1-beta-jar-with-dependencies.jar examples/ModTest.lemon --target vm --dump-vm-bytecode
java -jar target/LemonC-0.1-beta-jar-with-dependencies.jar examples/ModTest.lemon --pipeline
```

## 2. 类与 main 方法

LemonC 程序以单个 `class` 为顶层单位，入口方法为 `void main()`。

示例：[examples/HelloWorld.lemon](../examples/HelloWorld.lemon)

```c
class HelloWorld {
    void main() {
        int a;
        int b;
        a = 15;
        b = 27;
        printf("a=%d,b=%d,add=%d", a, b, add(a, b));
    }

    int add(int x, int y) {
        return x + y;
    }
}
```

运行输出：

```text
a=15,b=27,add=42
```

## 3. 基本类型

当前支持：

| 类型 | 用途 |
|---|---|
| `int` | 32 位整数 |
| `float` | 单精度浮点数 |
| `double` | 双精度浮点数 |
| `bool` | 布尔值，可用于条件表达式 |
| `void` | 无返回值方法 |

示例：[examples/LanguageFeatureTest.lemon](../examples/LanguageFeatureTest.lemon)

```c
class LanguageFeatureTest {
    float addOne(float x) {
        return x + 1;
    }

    double widen(int x) {
        return x;
    }

    void main() {
        int i;
        int sum;
        float f;
        double d;
        int arr[3];
        i = 0;
        sum = 0;
        for (i = 0; i < 6; i = i + 1) {
            if (i == 2) {
                continue;
            }
            if (i == 5) {
                break;
            }
            sum = sum + i;
        }
        printf("sum=%d\n", sum);
        printf("neg=%d\n", -sum);
        f = 1 + 2.5;
        d = 1 + f;
        printf("f=%f,d=%f\n", f, d);
        f = addOne(2);
        d = widen(7);
        printf("call=%f,%f\n", f, d);
        arr[0] = 1;
        arr[1] = 2;
        arr[2] = 3;
        printf("arr=%d\n", arr[1]);
    }
}
```

运行输出：

```text
sum=8
neg=-8
f=3.5,d=4.5
call=3.0,7.0
arr=2
```

## 4. 变量声明与赋值

局部变量可以出现在方法体或嵌套块的任意 block-item 位置，并支持标量声明初始化。变量从声明语句之后可见；离开块后，该块中的变量不可见。当前实现不允许在同一方法的嵌套块中用相同名称遮蔽已有变量。

```c
int a;
float f = 1.5;
double d;
bool ok;
a = 10;
d = 2.25;
ok = true;
```

语义分析会检查变量声明、重复声明、未赋值使用、赋值类型兼容性和返回类型兼容性。

## 5. 整数与浮点运算

支持：

| 运算 | 说明 |
|---|---|
| `+` | 加法 |
| `-` | 减法 |
| `*` | 乘法 |
| `/` | 除法 |
| `%` | 整数取模 |
| 一元 `-` | 负号（降级为 LemonIR 的 `NEG`，保留 IEEE-754 负零符号） |
| `+=` `-=` `*=` `/=` `%=` | 复合赋值，解析阶段脱糖为 `a = a op b` |
| `i++` `i--` | 后缀自增自减，仅作为语句；脱糖为 `a = a ± 1` |

复合赋值与自增作用于数组元素时下标会被求值两次，因此下标被限制为变量或整数字面量；
详见 [document/LemonC文法规则.md](../document/LemonC文法规则.md)。

示例：[examples/ModTest.lemon](../examples/ModTest.lemon)

```c
class ModTest {
    void main() {
        int a;
        int b;
        int c;
        a = 10 % 3;
        b = 2 + 10 % 4 * 3;
        c = 20 / 6 + 20 % 6;
        printf("a=%d,b=%d,c=%d\n", a, b, c);
    }
}
```

运行输出：

```text
a=1,b=8,c=5
```

## 6. 数值提升

LemonC 支持安全的数值拓宽：

```text
int -> float
int -> double
float -> double
```

适用位置包括赋值、返回值、方法实参、数组元素赋值、算术表达式和比较表达式。

示例：

```c
float f;
double d;
f = 1 + 2.5;
d = 1 + f;
```

运行输出见 `LanguageFeatureTest`：

```text
f=3.5,d=4.5
call=3.0,7.0
```

## 7. 比较运算

支持：

```text
>  <  >=  <=  ==  !=
```

示例：[examples/CompareTest.lemon](../examples/CompareTest.lemon)

运行输出：

```text
10 > 20 = 0
10 < 20 = 1
10 >= 20 = 0
20 >= 10 = 1
10 <= 20 = 1
20 <= 10 = 0
10 == 20 = 0
10 == 10 = 1
10 != 20 = 1
10 != 10 = 0
```

`float`/`double` 比较会生成 JVM 浮点比较指令，并按关系运算选择 `fcmpl/fcmpg`、`dcmpl/dcmpg`，以保证 NaN 语义正确。

示例：[examples/NaNCompareTest.lemon](../examples/NaNCompareTest.lemon)

运行输出：

```text
flt_lt=0
flt_lte=0
flt_gt=0
flt_gte=0
flt_eq=0
flt_neq=1
dbl_lt=0
dbl_lte=0
dbl_gt=0
dbl_gte=0
dbl_eq=0
dbl_neq=1
```

## 8. 布尔表达式与短路求值

支持：

```text
true
false
!
&&
||
```

当前主链路在 `AstToIrTranslator` 中统一通过真假链、后继链和循环出口链生成控制流，所有跳转均经 `Backpatcher` 建链与回填。`TranslatorVisitor` 已改为共享管线的兼容入口。`--dump-backpatch --dump-cfg --no-optimize` 可展示未优化 Typed-AST 的回填过程和最终控制流图，详见 [拉链回填设计](BACKPATCHING_CONTROL_FLOW.md)。

示例：[examples/BoolTest02.lemon](../examples/BoolTest02.lemon)

```c
b1 = true;
b2 = testBoolCall(false);
b3 = !(b1) && b2 || !(b2);
```

运行输出：

```text
b1=1,b2=1,b3=0
```

## 9. if / else 条件分支

支持普通条件分支和嵌套分支：

```c
if (condition) {
    ...
} else {
    ...
}
```

`if` 条件可以是布尔变量、比较表达式、逻辑表达式或方法调用返回的 `bool`。

示例：[examples/DoubleCompareTest.lemon](../examples/DoubleCompareTest.lemon)

```c
if (b > a) {
    printf("if=1\n");
} else {
    printf("if=0\n");
}
```

运行输出：

```text
lt=1
gte=1
eq=0
neq=1
if=1
```

## 10. while 循环

支持 `while` 循环，条件表达式同 `if`。

示例：[examples/Loop.lemon](../examples/Loop.lemon)

运行输出：

```text
1
2
3
4
6
7
```

## 11. for 循环

支持 C 风格 `for`：

```c
for (i = 0; i < 6; i = i + 1) {
    ...
}
```

`continue` 会跳到 update 部分，再进入下一轮条件判断。

示例见 `LanguageFeatureTest`。

运行输出：

```text
sum=8
```

## 12. break 与 continue

支持在循环中使用 `break` 和 `continue`，包括嵌套循环。

示例：[examples/NestedLoops.lemon](../examples/NestedLoops.lemon)

```c
while (i < 3) {
    i = i + 1;
    if (i == 2) {
        printf("outer continue skip %d\n", i);
        continue;
    }

    j = 0;
    while (j < 3) {
        j = j + 1;
        if (j == 2) {
            printf("  inner break on %d\n", j);
            break;
        }
        printf("  inner run i=%d, j=%d\n", i, j);
    }
}
```

运行输出：

```text
  inner run i=1, j=1
  inner break on 2
outer continue skip 2
  inner run i=3, j=1
  inner break on 2
```

## 13. 方法定义、调用与返回值

支持：

| 功能 | 示例 |
|---|---|
| 有返回值方法 | `int add(int x, int y)` |
| `void` 方法 | `void hello()` |
| 方法参数 | `add(a, b)` |
| 表达式中的方法调用 | `printf("%d", add(a, b));` |
| 丢弃返回值 | `discardInt();` |
| 递归调用 | `fib(n - 1) + fib(n - 2)` |
| `void` 空返回 | `return;` |

示例：[examples/VoidMethod.lemon](../examples/VoidMethod.lemon)

```c
class VoidMethod {
    void main() {
        printf("before\n");
        hello();
        printf("after\n");
    }

    void hello() {
        printf("hello from void\n");
    }
}
```

运行输出：

```text
before
hello from void
after
```

递归示例：[examples/Fib.lemon](../examples/Fib.lemon)

运行输出：

```text
递归计算斐波那契数列，一年后总共有144对兔子
循环计算斐波那契数列，一年后总共有144对兔子
```

## 14. 数组

支持局部数组声明、索引访问、索引赋值和 `.length`：

```c
int values[5];
float weights[3];
values[0] = 1;
printf("%d\n", values.length);
```

当前数组类型包括：

```text
int[]
float[]
double[]
bool[]
```

示例：[examples/ArrayLengthTest.lemon](../examples/ArrayLengthTest.lemon)

```c
class ArrayLengthTest {
    void main() {
        int values[5];
        float weights[3];
        int total;
        total = values.length + weights.length;
        printf("values=%d,weights=%d,total=%d\n", values.length, weights.length, total);
    }
}
```

运行输出：

```text
values=5,weights=3,total=8
```

## 15. printf 与 printLine

支持字符串字面量输出和格式化输出：

```text
%d  int 输出
%f  float/double 输出
\n  换行
\t  制表符
```

示例：[examples/PrintfLiteral.lemon](../examples/PrintfLiteral.lemon)

运行输出：

```text
hello literal
```

示例：[examples/PrintfMixed.lemon](../examples/PrintfMixed.lemon)

```c
printf("i=%d, f=%f, d=%f\n", i, f, d);
```

运行输出：

```text
i=7, f=1.5, d=2.25
```

## 16. 注释

支持单行注释：

```c
// this is a comment
```

支持多行注释：

```c
/* this is a
   block comment */
```

## 17. Typed-AST 优化

LemonC 在语义分析之后、IR 生成之前执行 Typed-AST 优化。优化器只接受 `TypedAst.Program`，不会修改 parser AST。

当前优化包括：

| 优化 | 示例 |
|---|---|
| 常量算术折叠 | `(2 + 3) * 4 -> 20` |
| 常量比较折叠 | `1 < 2 -> true` |
| 常量布尔折叠 | `true && x -> x` |
| 代数化简 | `x * 1 -> x`, `x + 0 -> x` |
| 常量条件分支简化 | `if (true) then else` |
| 常量 `while(false)` 删除 | `while(false) { ... }` |

示例：[examples/OptimizationTest.lemon](../examples/OptimizationTest.lemon)

```c
class OptimizationTest {
    void main() {
        int a;
        int b;
        bool c;
        a = (2 + 3) * 4;
        b = (a * 1) + 0;
        c = (1 < 2) && true;
        if (c) {
            printf("a=%d,b=%d\n", a, b);
        } else {
            printf("bad\n");
        }
        while (false) {
            printf("dead\n");
        }
    }
}
```

运行输出：

```text
a=20,b=20
```

## 18. 端到端双后端示例覆盖

`examples/` 根目录下的所有 `.lemon` 示例均由 `AllExamplesJvmTest` 与 `AllExamplesVmTest` 覆盖，并通过 `BackendEquivalenceTest` 比对 JVM 与 LemonVM 输出：

```text
source .lemon
  -> LemonC compile through LemonIR
  -> JVM run
  -> LemonVM run
  -> stdout compare with examples/example-output-manifest.tsv
```

当前覆盖规模：

```text
85 root examples
349 automated tests
```

Token、Source AST、Typed-AST、优化结果和 LemonIR 指令共享不可变、end-exclusive 的
`SourceSpan(startLine, startColumn, endLine, endColumn)`。跨行表达式的范围会保留到
LemonIR，verifier 指令诊断会在位置已知时输出该范围。

综合示例：[examples/ReliabilityCanary.lemon](../examples/ReliabilityCanary.lemon)

运行输出：

```text
start
sum=10
f=1.5,d=2.25
arrays=1.25,2.5,4.5,3.5
bool=1
fib=8
discard-int
discard-double
void-call
loop=1
loop=3
end
```

## 19. 当前边界

以下不是 bug，而是当前 Lemon 语言的设计边界：

| 边界 | 说明 |
|---|---|
| 标识符 `_` | 当前支持下划线标识符 |
| 多行注释 | 当前支持 `/* ... */`，未闭合注释会报词法错误 |
| 局部变量声明与初始化 | 可在任意 block-item 位置声明；标量支持可选初始化，数组不支持初始化表达式 |
| 块级可见域 | `{ ... }` 引入可见域；块外不能访问块内变量，但同一方法内禁止同名遮蔽 |
| `return;` | 仅允许用于 `void` 方法；非 `void` 方法必须返回表达式 |
| 无字符串变量类型 | 字符串主要用于 `printf` 字面量 |
| 单类模型 | 当前目标是教学用小型语言，不实现完整 Java 对象系统 |

## 20. 推荐阅读顺序

如果用于教学展示，建议按这个顺序演示：

1. `HelloWorld.lemon`：完整编译运行闭环。
2. `ModTest.lemon`：表达式优先级与 JVM 算术指令。
3. `BoolTest02.lemon`：布尔表达式与短路求值。
4. `NestedLoops.lemon`：循环、`break`、`continue`。
5. `LanguageFeatureTest.lemon`：`for`、一元负号、数值提升、方法调用、数组。
6. `NaNCompareTest.lemon`：浮点比较语义。
7. `OptimizationTest.lemon`：Typed-AST 优化。
8. `ReliabilityCanary.lemon`：综合端到端回归。


### 字符串与混合输入

`String` 可以作为局部变量、形参及返回值。使用 `+` 拼接两个字符串，使用 `==` 或 `!=` 比较内容。字符串变量的 `.length` 和只读下标按 UTF-16 代码单元计算。格式串用 `%s` 输出字符串，`%c` 输出字符。

[Greeting.lemon](../studio-native/Greeting.lemon) 使用 `readLine()` 读取带空格的姓名，`readDouble()` 读取有限小数，`readChar()` 读取一个非空白字符。输入两行 `Andy Lee` 和 `98.5 A`，两个后端均输出 `Hello Andy Lee 8 A 98.5 A`。空行和混合读取规则见[文法说明](../document/LemonC文法规则.md)。

### 标准输入 readInt()

内置函数 `readInt()` 每次消费一个有符号十进制 32 位整数。ASCII 空格、制表符、回车、换行和换页均可作为分隔符。可带前导零和正负号。空输入、无效整数和溢出会在调用处产生运行时错误。用户声明的同名函数优先。读取按求值顺序执行，短路跳过的分支不消费输入。

命令行使用标准输入。原生 Studio 在底部「程序输入」页填写文本，按 F5 后固定该次输入；「折叠对照」复用该次输入。回放显示各次读取，源码示例见 `studio-native/InputSort.lemon`。分发使用输入的 JVM 程序时，保留输出目录中的 `site/ilemon/runtime/LemonInput.class`。

### 字符和运行时长度的一维数组

`char` 保存一个 UTF-16 码元，支持字符字面量、局部变量、形参、返回值和数组元素。`printf("%c", c)` 输出字符。字符可展宽到数值类型，向字符变量赋整数需要通过类型检查，当前语言不支持整数到字符的隐式窄化。

```lemon
class Letters {
    void main() {
        int n = readInt();
        if (n <= 0) { return; }
        char letters[n];
        letters[0] = '中';
        printf("%c %d", letters[0], letters.length);
    }
}
```

长度表达式在每次执行声明时求值一次。运行时长度为零得到空数组，负数触发运行时错误。已有固定大小数组和数组形参可继续使用。

### 二维数组与实时调试

[Matrix.lemon](../studio-native/Matrix.lemon) 声明两行三列矩阵，将其传给 `sum(int a[][])`。元素跨行读写后，程序输出 `2 x 3 = 18`。支持 int、float、double、char、bool 五种元素类型。尺寸和下标规则详见[文法](../document/LemonC文法规则.md)。

桌面端支持 F6 入口暂停，F9 切换断点，F5 运行到断点。详见[调试操作与历史窗口](../studio-native/README.md)。

### 结构体与共享传参

[Students.lemon](../studio-native/Students.lemon) 声明 Student，包含 String、int 和 double 字段。award(students[0]) 给第一位学生加 2.5 分，total(students) 遍历同一数组。两个执行后端都输出 `Lemon 18 172.5`。在 JVM 上单独分发生成的 class 时，请保留生成目录下的 site/ilemon/runtime 辅助类。
