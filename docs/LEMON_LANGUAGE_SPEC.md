# Lemon 语言规范 · 0.1 草案

2026-12-14 · 对应 LemonC 工作树（基线提交 a2d3bbc，含当日未提交实现） · JVM 与 LemonVM

> [设计审查与 1.0 建议](LEMON_SPEC_REVIEW.md) 中的 D01 至 D06 已纳入本草案。D07、D08 仍是提案。

## 1. 适用范围与一致性

本文定义一个 Lemon 源文件的合法形式、静态约束和执行效果。版本号为本草案编号。文中的“必须”“不得”表示一致性要求，“可”表示允许，“实现限制”描述当前工具的边界。示例和源码索引用于验证。没有规定的行为不应成为程序的依赖。

符合本草案的实现须拒绝违反静态约束的程序。对合法程序，在输入相同且资源充足时，开启或关闭优化、选择任一后端，都应保持读取顺序、输出内容、可观察的修改和运行错误种类一致。平台换行差异可归一化。诊断措辞、堆栈文本、寄存器编号、IR 形状和调试步数不参与比较。

### 最小可运行的完整示例

保存为 `Score.lemon`。参数 `s` 与第二个数组元素共享字段，调用后该元素的分数为 42。

```c
class Score {
    struct Student { String name; int points; }

    void award(Student s) { s.points += 2; }

    void main() {
        Student group[2];
        group[1].name = "Lemon";
        group[1].points = 40;
        award(group[1]);
        printf("%s %d", group[1].name, group[1].points);
    }
}
```

预期输出为 `Lemon 42`，末尾没有换行。

## 2. 源文本与词法

- **LEX-01** 源文件以 UTF-8 解码，忽略开头一个 BOM。空格、制表符、CR、LF 分隔词法单元。`//` 延续至行尾，`/*` 延续至首个 `*/`，块注释不能嵌套。注释缺少结束符是词法错误。
- **LEX-02** 标识符区分大小写。首单元为下划线或字母，其后可含十进制数字。当前字母及数字分类分别采用 Java 的 `Character.isLetter(char)` 和 `isLetterOrDigit(char)`，按 UTF-16 单元判定。标识符不做大小写折叠。
- **LEX-03** 下列关键字不得用作普通标识符。`main` 专用于入口方法名。`struct` 和 `enum` 在类型定义位置有特殊含义。`length`、`rows`、`cols` 和读取函数名都是普通标识符。类型名为大写开头的 `String`。

```text
class main true false void String char int bool float double
if else while for printf printLine return break continue
```

- **LEX-04** 数字字面量用 ASCII 数字。整数字面量为十进制、前导零八进制或以 `0x`、`0X` 开头的十六进制，取值 0 至 2147483647。单独的 `0` 合法。`010` 为 8，`08` 非法。符号属于表达式，仅当一元负号直接作用于十进制 2147483648 时允许该幅值，结果为最小 int（`-2147483648`）。拒绝 `0-2147483648`、`-(2147483648)` 以及超范围的十六进制和八进制字面量。
- **LEX-05** 浮点尾数为数字串，可带小数点，也可用小数点起始后接数字。指数为 `e` 或 `E`、可选正负号和至少一位数字。后缀 `f/F` 指定 float，`d/D` 指定 double。无后缀时，有指数为 double，仅有小数点为 float。例如 `.5`、`1.`、`2f` 为 float，`1e2`、`2.0d` 为 double。负号单独分词。数值后不得直接接标识符字符。
- **LEX-06** 字符用单引号包围，解码后恰好一个 UTF-16 单元。字符串用双引号包围，可为空。均不能跨物理行。可用转义 `\n`、`\r`、`\t`、`\"`、`\\`，字符还可用 `\'`。未知转义报错。
- **LEX-07** 运算符优先识别完整双字符形式，例如 `--`、`!=`、`&&`。单独的 `&`、`|` 非法。`a - -b` 和 `a--b` 的分词不同。

## 3. 语法

下列 EBNF 用双引号表示终结符，方括号表示可选，花括号表示零次或多次，圆括号分组，竖线分隔备选。每行定义一条产生式，缩进行延续上一行。`id`、`integer`、`floating`、`character`、`string` 由第 2 节定义。`recordName` 和 `enumName` 分别是已声明的结构体和枚举类型名，`EOF` 表示文件结束。语法成立后仍须满足第 4 至 8 节的约束。

```ebnf
program    = { typeDecl } "class" id "{" { typeDecl } { method } "}" EOF
typeDecl   = record | enumeration
enumeration = "enum" id "{" id { "," id } [ "," ] "}" [ ";" ]
record     = "struct" id "{" field { field } "}" [ ";" ]
field      = scalar id ";"
scalar     = element | "String"
element    = enumName | "int" | "float" | "double" | "char" | "bool"
method     = (scalar | "void") (id | "main") "(" [ params ] ")" block
params     = param { "," param }
param      = element id [ "[]" [ "[]" ] ] | "String" id | recordName id [ "[]" ]
block      = "{" { local | stmt } "}"
local      = scalar id [ "=" expr ] ";"
           | element id index [ index ] ";"
           | recordName id [ index ] ";"
index      = "[" expr "]"
stmt       = block | simple ";" | "return" [ expr ] ";"
           | "break" ";" | "continue" ";"
           | "if" "(" expr ")" stmt [ "else" stmt ]
           | "while" "(" expr ")" stmt
           | "for" "(" [ simple | scalar id [ "=" expr ] ] ";" [ expr ] ";" [ simple ] ")" stmt
           | "printf" "(" string { "," expr } ")" ";"
           | "printLine" "(" ")" ";"
simple     = call | target ( assignOp expr | "++" | "--" )
assignOp   = "=" | "+=" | "-=" | "*=" | "/=" | "%="
target     = id [ index [ index ] ] | id [ index ] "." id
call       = [ "std" "." ( "io" | "str" | "file" ) "." ] id "(" [ expr { "," expr } ] ")"
expr       = andExpr { "||" andExpr }
andExpr    = equality { "&&" equality }
equality   = relation { ( "==" | "!=" ) relation }
relation   = sum [ ( "<" | "<=" | ">" | ">=" ) sum ]
sum        = product { ( "+" | "-" ) product }
product    = unary { ( "*" | "/" | "%" ) unary }
unary      = ( "-" | "!" ) unary | primary
primary    = enumName "." id | integer | floating | character | string | "true" | "false"
           | "(" expr ")" | call | target
```

形参中的 `"[]"` 简写为相邻的两个词法单元，二者之间允许空白。读取表达式中的 `target` 也涵盖只读属性。赋值上下文只接受可写位置。成员和下标从标识符开始，不能任意串接，如 `getName()[0]` 应先把返回值赋给变量。

## 4. 编译单元、方法和名称绑定

- **UNIT-01** 命令行源文件扩展名为 `.lemon`，文件主名必须与类名一致。一个编译单元只含一个类，类内没有全局变量、构造器或实例字段。类充当方法容器。程序从唯一的 `void main()` 开始。入口没有参数，不能像普通方法那样调用。
- **UNIT-02** 方法按名称唯一，不允许重载。检查方法体前先收集全部方法签名，允许前向调用、递归和相互递归。每个形参均不得使用 void，包括逗号后的形参。实参个数、顺序、维度及类型必须匹配。标量按值传递，聚合类型见第 7 节。非 void 调用可作独立语句并丢弃结果。void 调用不得作值。
- **NAME-01** 参数在方法体内有效。局部声明可以与语句交错，作用域到所在块结束。每条声明只引入一个名字。禁止重复声明或遮蔽仍可见的参数及变量。不相交的兄弟块可复用普通标量名。变量与方法分别查找。初始化器读取本次声明的变量仍须通过确定赋值检查。
- **NAME-02** 结构体变量与矩阵的类型信息随块退出而失效。两个互不重叠的兄弟块可以复用同名变量，类型和维度可以不同。嵌套块仍不得遮蔽可见绑定。

## 5. 类型、运算和求值

| 类型 | 值与表示 | 允许隐式转换到（同型省略） |
|---|---|---|
| `char` | 0 至 65535 的 UTF-16 单元 | int、float、double |
| `int` | 32 位有符号整数 | float、double |
| `float` | IEEE 754 binary32 | double |
| `double` | IEEE 754 binary64 | 无 |
| `bool` | true 或 false | 无 |
| `String` | 不可变 UTF-16 单元序列 | 无 |
| 枚举 | 同一类型的具名成员，例如 `Kind.Id` | 无 |
| `void` | 方法无结果，不可声明变量 | 无 |

**TYPE-01** 初始化、赋值、元素写入、传参和返回均按目标类型检查。整数转浮点可能舍入。没有隐式窄化、整数与布尔互转、自动转字符串或显式强制类型转换语法。数组不做逐元素类型提升。

**ENUM-01** 枚举可定义在类前或类内首个方法之前，与结构体共享类型名。至少需要一个成员，同一枚举内成员名唯一，允许尾逗号。成员按声明顺序从零编号，不支持显式编号。使用时必须写类型名和成员名。不同枚举即使成员同名也不可互换。枚举只支持同类型的相等和不等比较，不能参与算术、排序或隐式整数转换。

```lemon
enum Kind { Empty, Id, Number }
class Example {
    struct Token { Kind kind; int offset; }
    Kind classify(Token t) { return t.kind; }
    void main() {
        Token t;
        t.kind = Kind.Id;
        if (classify(t) == Kind.Id) printf("identifier");
    }
}
```

**EXPR-01** 下表从高到低排列。同级二元操作左结合，关系比较不可串联。一元运算右结合。括号改变分组。

| 操作 | 约束及结果 |
|---|---|
| `-`（一元）、`!` | 数值取负，char 先提升为 int。逻辑非只接受 bool |
| `* / %` | 乘除按数值提升。余数只接受可转为 int 的整数型操作数，结果为 int |
| `+ -` | 数值加减。两个 String 用加号连接 |
| `< <= > >=` | 数值比较，结果为 bool。拒绝 `a < b < c` |
| `== !=` | 两个数值、两个 bool、两个 String 或同一枚举类型的两个值。字符串按内容比较 |
| `&&` | 两个 bool，左侧为 false 时不求右侧 |
| `||` | 两个 bool，左侧为 true 时不求右侧 |

**EXPR-02** 数值二元运算和比较先统一类型。任一侧为 double 则用 double，否则有 float 用 float，否则用 int。整数加、减、乘及取负保留低 32 位。整数除法向零截断，余数与被除数同号或为零。例如 `-7 / 3` 为 -2，`-7 % 3` 为 -1。最小 int 除以 -1 仍为最小 int。整数除零或取余零是运行错误。浮点除零可产生无穷或 NaN。正负零相等。与 NaN 比较仅 `!=` 为真。

**EXPR-03** 先求左操作数，再求需要执行的右操作数。方法实参从左到右求值，之后进入方法体。短路不豁免右侧的名称和类型检查。优化器不得重复、删除或调换可观察的读写。格式化输出有单独的求值顺序，见 IO-03。

## 6. 语句、控制流和确定赋值

- **STMT-01** 赋值、后缀更新和复合赋值都是语句操作。`x += e` 按 `x = x + e` 检查，其余同理。`x++`、`x--` 分别加减整数 1。更新须先有可读的旧值。没有前缀更新、赋值表达式或空语句。空操作使用 `{}`。
- **STMT-02** 普通元素赋值按从左到右的顺序计算各下标一次，检查边界，成功后才求右值并写入。下标越界时不执行右值中的输出、输入或其他副作用。该顺序也适用于矩阵和记录数组的字段。复合赋值和后缀更新会展开为读写两次定位，所以下标只允许简单变量或整数字面量，二维时两轴都须满足。使用复杂下标时先存入局部 int。
- **FLOW-01** 条件必须为 bool。`else` 归最近尚未匹配的 `if`。`while` 在每轮开始测试条件。`for` 顺序为初始化一次、检查条件、执行循环体、执行更新、回到条件。省略条件等价于 true。初始化可用一个简单语句或一个标量声明（如 `int i = 0`）。变量作用域限于该循环，结束后可重新声明同名变量。更新只允许一个简单语句。
- **FLOW-02** `break` 退出最内层循环。`continue` 在 while 中转到条件，在 for 中转到更新。两者只能出现在循环体内。`return` 结束当前调用。void 方法允许空返回或自然结束。非 void 方法的 return 必须带兼容值，且方法末尾不可经正常路径到达。
- **FLOW-03** 参数进入方法即已赋值。无初值的局部标量只能在所有可达的到达路径均已赋值后读取。分支汇合时排除已返回、跳出或继续的路径。循环可能执行零次，除非条件可证明恒真。恒真循环的正常出口来自 break。检查器识别布尔字面量，不承诺证明任意条件恒真。

例如 `int x; if (b) x = 1; printf("%d", x);` 在 b 为普通 bool 参数时非法。加入 `else return;` 后，到达输出位置的路径都已给 x 赋值，在 void 方法中合法。

## 7. 字符串、数组、矩阵与结构体

### 7.1 字符串

**STR-01** 对 String 变量 s，`s.length` 是 int，等于 UTF-16 单元数。`s[i]` 返回 char，i 必须为 int 且满足 `0 <= i < s.length`。例如一个补充平面字符通常占两个单元。字符串不可逐字符写入。可以把连接结果重新赋给 String 变量。

### 7.2 一维数组

**ARR-01** `int a[n];` 在执行到声明时按长度分配。元素类型仅限 int、float、double、char、bool 和枚举。枚举元素默认取第一个成员。长度与下标须为 int。数值和字符初始值为零，布尔元素为 false。下标从 0 开始，必须小于只读属性 `a.length`。负长度和越界是运行错误。

**ARR-02** 数组不得声明时整体初始化、整体赋值、比较或作为方法返回值。形参写作 `int a[]`，不写长度。实参与形参共享元素存储，方法内写入在返回后可见。

**ARR-03** 允许零长度数组。`int a[0];`、`int a[1-1];` 和 `int n=0; int a[n];` 均分配空数组，长度为 0，任何元素访问都越界。

### 7.3 矩形二维数组

**MAT-01** `int m[r][c];` 先求行数再求列数，各一次。两个维度均须为非负 int，乘积不得超过 2147483647，允许空矩阵。形参写作 `int m[][]`，传递时保留形状并共享元素。矩阵与一维数组不可混传。

**MAT-02** `m.rows` 和 `m.length` 均为行数，`m.cols` 为列数。访问 `m[i][j]` 分别检查两轴边界，再按行优先确定位置 `i * m.cols + j`。即使线性位置合法，列越界仍报错。不支持取整行、交错数组和更高维数组。

### 7.4 结构体

**REC-01** 结构体在类之前或类内首个方法之前定义，末尾分号可省略。类型名不得重复。至少有一个字段，字段在同一类型内名称唯一，只能是标量，允许 String。字段相同但名称不同的结构体类型不可互换。

**REC-02** `Student s;` 自动分配记录，`Student list[n];` 分配一维记录数组，长度表达式求值一次。字段默认值与数组元素相同，String 字段为空串。通过 `s.name`、`list[i].name` 读写字段。`list.length` 返回记录数。记录没有方法、嵌套记录或数组字段。

**REC-03** 记录变量或记录数组元素可传给同型记录形参，整个数组可传给相应数组形参。传入元素时须在进入方法体之前检查边界。传参共享字段存储，允许继续转传。整条记录只能作为直接实参使用，不支持整体复制、比较或返回。内部字段列、偏移及隐藏参数不属于源语言接口。

## 8. 标准输入输出

**IO-01** 下列四个读取函数无参数。未限定的调用先查同名用户方法，未找到才查内置函数。定义同名方法会遮住内置函数，即便参数不匹配也不会回退。用 `std.io.readInt()`、`std.io.readDouble()`、`std.io.readChar()` 或 `std.io.readLine()` 可直接调用内置版本。限定写法无需 import，`std.io` 仅提供这四个函数。std 和 io 仍可用作普通标识符。

| 调用 | 返回类型 | 成功条件 |
|---|---|---|
| `readInt()` | int | 可带正负号的十进制数字串，在 32 位有符号范围内。输入 010 读作 10 |
| `readDouble()` | double | 可带符号、小数点和十进制指数，至少一位尾数数字，结果有限，不带类型后缀 |
| `readChar()` | char | 整个输入词恰好是一个非空白 UTF-16 单元 |
| `readLine()` | String | 取得一行，不含行结束符，空行产生空串 |

**IO-02** 命令行输入为 UTF-8。前三项按词读取，分隔符为空格、制表符、CR、LF 和换页符。按词读取后紧接 readLine 时，先越过空格及制表符，如果紧接换行则越过一次行结束符，再读取一行。连续 readLine 保留空行。输入耗尽或无效时报运行错误。Studio 可以在输入耗尽时请求补充输入。

**IO-03** `printf` 的首参必须是字符串字面量。每个占位符恰好对应一个类型匹配的参数，按格式从左到右先输出前置文本，再求对应表达式的值并输出，最后输出剩余文本。因而表达式自身的输出可能穿插其中。printf 不自动换行，`printLine();` 输出一个换行。

| 占位符 | 精确类型 | 输出规则 |
|---|---|---|
| `%d` | int | 有符号十进制 |
| `%f` | float 或 double | 按对应浮点值的默认文本形式输出，如 2.5，不固定六位小数 |
| `%c` | char | 字符 |
| `%s` | String | 字符串内容 |

没有 bool 占位符，不支持宽度、精度、`%%` 或末尾孤立的百分号。输出百分号可用 `printf("%c", '%');`。

### 8.1 文件和字符串函数

- `std.file.readText(String path)` 返回 String。命令行按 UTF-8 严格解码，相对路径以进程工作目录为基准，读取失败或编码错误会终止程序。Studio 只允许读取以当前类名命名的虚拟源文件，内容是当前编辑器文本。嵌入 LemonVM 时须显式配置读取函数。
- `std.str.substring(String text, int start, int end)` 返回 UTF-16 左闭右开区间内的字符串，要求 `0 <= start <= end <= text.length`，不满足时运行报错。
- `std.str.isLetter(char c)` 和 `std.str.isDigit(char c)` 返回 bool，分别判断单个 UTF-16 单元对应的 Unicode 字母和十进制数字属性。

## 9. 错误、实现限制与版本边界

| 阶段 | 示例 | 要求 |
|---|---|---|
| 词法 | `0x`、`08`、未闭合的注释 | 拒绝该源程序 |
| 语法 | 缺分号、链式关系比较、类名不匹配 | 拒绝，可继续收集诊断 |
| 静态语义 | 未赋值读取、类型不符、缺少入口、循环外 break | 拒绝，不运行程序 |
| 运行 | 越界、整数除零、输入耗尽、非法尺寸 | 停止当前执行，允许已产生的输出保留 |
| 资源 | 宿主内存耗尽、栈或工具步数限制 | 由实现报告，不承诺具体阈值一致 |

当前解析器的递归构造深度限制为 128，收集模式最多记录 100 条语法诊断。语义分析深度限制为 256。上述数值不等于用户方法递归次数。调试器的追踪窗口也不定义语言的执行上限。

本版没有 import、多文件链接、文件写入 API、异常捕获、泛型、指针、继承、线程或原生 ABI。独立的教学前端、实验性机器码生成工具、IDE 文件菜单及 Java 宿主能力均不能扩展本规范的语法。未来引入运行时接口时，必须另行定义路径基准、编码、错误和副作用。

## 10. 一致性验证与维护

以下路径相对于仓库。检查范围涵盖 Git 跟踪和未忽略的新源码。语言规则取自主编译链，交叉参考测试和示例。自动生成的测试文件、构建产物和外部依赖不作为语言定义。

| 规则 | 主要实现（Java 包以 site.ilemon 为根） | 回归入口（测试类） |
|---|---|---|
| LEX、UNIT、语法 | lexer/Lexer、IntegerLiterals、parser/Parser、compiler/LemonC | LexerRegressionTest、ParserRobustnessTest、ParseRecoveryTest |
| NAME、TYPE、FLOW | semantic/SemanticVisitor、typedast/TypedAst | SemanticTest、LocalDeclarationTest、FrontendFlowRegressionTest、ReturnStatementTest |
| EXPR、STMT | optimizer/AstOptimizer、ir/AstToIrTranslator、IrVerifier | AstOptimizerTest、BackendEquivalenceTest、IrVerifierTest |
| ARR、MAT、REC | parser/Parser、runtime/LemonMatrix、LemonRecords、vm/VmHeap | MatrixDebugTest、RecordMappingTest、BackendEquivalenceTest |
| STR、IO | runtime/LemonInput、ir/IrToJvmTranslator、IrToVmTranslator、vm/LemonVm | StringInputTest、BackendEquivalenceTest |
| 两后端与工具限制 | codegen、vm、studio/StudioEngine | AllExamplesJvmTest、AllExamplesVmTest、CompilerDepthLimitTest、StudioEngineTest |

在项目根目录执行 `mvn test` 运行全量测试。执行 `mvn package` 后，可用 PowerShell 复核[结构体示例](../studio-native/Students.lemon)。

```powershell
$jar = "target/LemonC-0.1-beta-jar-with-dependencies.jar"
java -jar $jar studio-native/Students.lemon --run-vm
java -jar $jar studio-native/Students.lemon
java -cp target/lemonc Students
```

给两条编译器命令分别追加 `--no-optimize` 后重复。四种组合都应输出 `Lemon 18 172.5`。同样检查[矩阵示例](../studio-native/Matrix.lemon)应得到 `2 x 3 = 18`。第 1 节示例应得到 `Lemon 42`。这些结果按单次执行比较。

修改语言行为时，先标明受影响的规则编号及兼容性，再补正例、拒绝用例和边界测试。涉及求值或运行时的变更须比较两后端及优化开关。发现冲突时记录最小复现和版本，区分规范修订与实现缺陷。草案不承诺冻结所有当前实现细节。
