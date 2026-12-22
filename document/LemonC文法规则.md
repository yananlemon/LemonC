# LemonC 前端实现与文法笔记

语言规则以 [Lemon 语言规范 · 0.1 草案](../docs/LEMON_LANGUAGE_SPEC.md) 为准。以下保留解析器实现笔记和历史文法供参考。

代码依据：

- `src/main/java/site/ilemon/lexer/Lexer.java`
- `src/main/java/site/ilemon/lexer/TokenKind.java`
- `src/main/java/site/ilemon/parser/Parser.java`
- `src/main/java/site/ilemon/ast/Ast.java`
- `src/main/java/site/ilemon/source/SourceSpan.java`
- `src/main/java/site/ilemon/semantic/SemanticVisitor.java`（作用域与静态语义边界）

## 1. 说明

本文使用接近 EBNF 的记号：

```text
*      重复 0 次或多次
+      重复 1 次或多次
?      可选
|      或
"..."  固定 lexeme
```

本文中的“语法支持”只表示 Parser 可以构建 AST。变量是否声明、类型是否兼容、`main` 是否合法、`break` 是否在循环中、非 `void` 方法是否覆盖所有返回路径等规则，属于语义分析阶段，不属于本文的纯语法规则。

Lexer token 与 parser AST 使用 end-exclusive
`SourceSpan(startLine, startColumn, endLine, endColumn)`；该范围会继续传播到 Typed-AST、
优化结果和 LemonIR 指令。

## 2. 词法规则

### 2.1 空白与注释

```ebnf
whitespace ::= " " | "\t" | "\r" | "\n"
lineComment ::= "//" anyCharExceptNewline*
blockComment ::= "/*" anyChar* "*/"
```

规则：

- 空白会被跳过。
- `//` 单行注释会被跳过，直到换行或 EOF。
- `/* ... */` 多行注释会被跳过。
- 未闭合的多行注释会抛出词法错误。
- 未闭合字符串会抛出词法错误。

### 2.2 标识符

```ebnf
identifier ::= identifierStart identifierPart*
identifierStart ::= JavaLetter | "_"
identifierPart ::= JavaLetterOrDigit | "_"
```

说明：

- `JavaLetter` 与 `JavaLetterOrDigit` 对应 Java `Character.isLetter` 和 `Character.isLetterOrDigit`。
- 因此当前实现支持下划线，也支持 Java 认为合法的 Unicode 字母。

### 2.3 关键字

```text
class
main
true
false
void
String
int
bool
float
double
if
else
while
for
printf
printLine
return
break
continue
```

注意：当前实现里 `String` 关键字记为 `TokenKind.StringType`，字符串字面量记为 `TokenKind.StringLiteral`。Parser 因此可以区分类型关键字和 `"..."` 字符串字面量。

### 2.4 字面量

```ebnf
intLiteral ::= decimalInt | octalInt | hexadecimalInt
decimalInt ::= "0" | nonZeroDigit digit*
octalInt ::= "0" octalDigit+
hexadecimalInt ::= "0" ("x" | "X") hexDigit+
floatLiteral ::= (digit+ "." digit* | "." digit+) "f"? | digit+ exponent "f" | digit+ "f"
doubleLiteral ::= (digit+ ("." digit*)? | "." digit+) exponent "d"? | (digit+ "." digit* | "." digit+ | digit+) "d"
exponent ::= ("e" | "E") ("+" | "-")? digit+
stringLiteral ::= "\"" anyCharExceptQuoteOrNewline* "\""
charLiteral ::= "'" singleUtf16CodeUnitOrEscape "'"
boolLiteral ::= "true" | "false"
```

说明：

- `.5` 属于当前浮点字面量。
- `1.` 属于当前浮点字面量。
- 整数字面量支持十进制、八进制（如 `077`）和十六进制（如 `0x2A`）。`089`、空的 `0x`、非法十六进制字符和超过 Java `int` 范围的值会报词法错误。
- 当前有独立的 `double` 字面量 token，支持科学计数法如 `1e2`，也支持 `d`/`D` 后缀。
- 数字拼写只使用 ASCII 数字；标识符仍支持 Unicode 字母和数字。`1abc`、`1.0ff`、
  `1e2x`、`1.2.3` 属于非法数值拼写，在词法阶段报错。
- 整数字面量表示非负的 int 值，范围为 0..2147483647（各进制相同）。负号是独立的一元运算符；
  最小 int 可直接写为 `-2147483648`，该十进制幅值仅允许直接跟在一元负号后。整数运算按 32 位补码回绕。
- **无后缀小数字面量默认类型为 float**，但直接用于 double 上下文时按源码十进制原文定型，
  保留既有规则，例如 `double a = 3.14159265358979;`。这个规则适用于赋值、初始化、
  实参、返回值、数组元素、混合数值运算和比较。
- 显式 `f/F` 后缀先确定 float 精度，再展宽；科学计数法（无 f 后缀）及 d/D 后缀确定 double 精度。
- **计算结果不再作为源码字面量重新定型**。`double a = -0.1;` 先执行 float 取负再展宽，
  得到 `-0.10000000149011612`；`double b = 0.1 + 0.2;` 先执行 float 加法再展宽，
  得到 `0.30000001192092896`。优化必须保持这些结果，不能重新解析折叠常量的文本。
  `TypedAst.FloatLiteral.getDoubleValue()` 集中区分源码无后缀小数与已经确定精度的 float 常量。
- 浮点溢出得到正负 Infinity，下溢按对应精度舍入（可得到带符号零）；运行时运算可产生 NaN。
  JVM 和 VM 对这些值采用一致的表示和运算结果。
- 字符串字面量在词法阶段解析 `\n`、`\t`、`\r`、`\"`、`\\`。
- 字符串中不能直接包含换行。
- 字符串中可以通过 `\"` 表示双引号。

### 2.5 运算符与界符

```text
+  -  *  /  %
++  --
=  +=  -=  *=  /=  %=
<  >  <=  >=  ==  !=
&&  ||  !
{  }  (  )  [  ]  ;  ,  .
```

说明：

- 单个 `&` 和单个 `|` 会抛出词法错误。
- `/` 是除法 token；`//` 是单行注释，`/*` 是块注释开始，`/=` 是复合赋值。
  三者共享 `/` 前缀，注释由 trivia 阶段先行处理，因此不会与 `/=` 冲突。
- 采用**最长匹配**：`++`、`--` 以及各复合赋值符号优先于对应的单字符运算符。
  因此 `a - -b`（中间有空白或括号）仍是两个减号，而 `a--b` 会被切成 `a`、`--`、`b`。

## 3. 顶层语法

### 3.1 程序

```ebnf
program ::= "class" classNameToken "{" methodList "}" "EOF"
methodList ::= method*
```

当前实现细节：

- `classNameToken` 必须是普通 `identifier`，不能使用关键字。
- Parser 会检查类名 lexeme 与源文件名去掉 `.lemon` 后是否一致。
- 当前只支持单 class。
- 当前不支持字段声明。

## 4. 方法语法

### 4.1 方法声明

```ebnf
method ::= methodReturnType methodNameToken "(" formalParams? ")" methodBody
methodReturnType ::= "void" | "int" | "char" | "float" | "double" | "bool" | "String"
methodBody ::= "{" blockItem* "}"
blockItem ::= localVarDecl | stmt
```

当前实现细节：

- `methodNameToken` 必须是普通 `identifier`，或专门的 `main` 关键字 token。
- 方法体按 `blockItem` 顺序解析，局部声明可以与普通语句穿插。
- 嵌套块同样接受 `blockItem*`，因此支持块内局部声明。

### 4.2 形参

```ebnf
formalParams ::= formalParam ("," formalParam)*
formalParam ::= valueParam | arrayParam
valueParam ::= paramType identifier
arrayParam ::= paramType identifier "[" "]"
paramType ::= "int" | "char" | "float" | "double" | "bool" | "String"
```

当前实现细节：

- 形参不支持 `void`。
- 形参支持 `String`，不支持字符串数组。
- 数组形参只能写 `int a[]`、`float a[]`、`double a[]`、`bool a[]`、`char a[]`。
- 数组形参不能写固定大小，例如 `int a[3]` 会在 Parser 阶段失败。

## 5. 局部变量声明

```ebnf
localVarDecl ::= scalarDecl | arrayDecl
scalarDecl ::= localType identifier ("=" expr)? ";"
arrayDecl ::= localType identifier "[" expr "]" ";"
localType ::= "int" | "char" | "float" | "double" | "bool" | "String"
```

当前实现细节：

- 长度可为零，负长度在运行时拒绝。
- 运行时长度表达式须为 int，每次执行声明时求值一次。运行时长度为零可创建空数组，负数触发运行时错误。
- 当前支持 `int[]`、`float[]`、`double[]`、`bool[]`、`char[]`。
- 标量支持可选初始化，例如 `int x = 1;`。
- 数组声明不支持初始化表达式。
- 局部声明可位于方法体或嵌套块中的任意 block-item 位置。
- 不支持全局变量。
- `String` 变量使用前必须赋值。
- 支持平面结构体，不支持指针及带方法的对象。

## 6. 语句

```ebnf
stmt ::= printfStmt
       | printLineStmt
       | breakStmt
       | continueStmt
       | whileStmt
       | forStmt
       | callStmt
       | assignStmt
       | arrayAssignStmt
       | blockStmt
       | returnStmt
       | ifStmt
```

### 6.1 输出语句

```ebnf
printfStmt ::= "printf" "(" formatToken printfArgs? ")" ";"
printfArgs ::= "," expr ("," expr)*
formatToken ::= stringLiteralToken

printLineStmt ::= "printLine" "(" ")" ";"
```

当前实现细节：

- `printf` 的第一个参数要求 token kind 为 `StringLiteral`。
- `String` 类型关键字是 `StringType`，不会被 Parser 当作格式串 token 接受。
- 格式串占位符数量和类型由语义阶段检查。

### 6.2 控制流语句

```ebnf
ifStmt ::= "if" "(" expr ")" stmt ("else" stmt)?

whileStmt ::= "while" "(" expr ")" stmt

forStmt ::= "for" "(" forInit? ";" forCondition? ";" forUpdate? ")" stmt
forInit ::= simpleStmtWithoutTerminator | (localType | enumName) identifier ("=" expr)?
forCondition ::= expr
forUpdate ::= simpleStmtWithoutTerminator

breakStmt ::= "break" ";"
continueStmt ::= "continue" ";"

blockStmt ::= "{" blockItem* "}"
```

当前实现细节：

- `for (;;)` 支持，省略 condition 时 Parser 会生成 `true` 条件。
- `for` 初始化可用一个简单语句或一个标量声明（如 `int i = 0`）。变量作用域限于该循环，结束后可重新声明同名变量。更新只允许一个简单语句。
- `break` 与 `continue` 是否位于循环内部由语义阶段检查。
- block 里可以穿插普通语句和局部变量声明。
- 当前没有空语句 `;`。
- 当前没有 `do while`、`switch`。

### 6.3 赋值、调用与返回

```ebnf
exprStmt ::= callStmt
           | assignTarget assignOp expr ";"
           | assignTarget ("++" | "--") ";"

assignTarget ::= identifier | identifier "[" expr "]"
assignOp     ::= "=" | "+=" | "-=" | "*=" | "/=" | "%="

callStmt   ::= methodCall ";"
returnStmt ::= "return" expr? ";"
```

当前实现细节：

- Parser 接受 `return;`；语义阶段只允许它出现在 `void` 方法中。
- 赋值语句、复合赋值、自增自减共用同一个入口：先解析赋值目标（`assignTarget`），
  再根据后续运算符分派。目标只能是普通变量或数组元素，其他形式报「不是左值」。
- 复合赋值与自增自减在**解析阶段脱糖**：`a op= b` 变为 `a = a op b`，`a++` 变为 `a = a + 1`。
  因此语义分析、LemonIR 和两个后端都不需要新增节点或指令。
- 脱糖会让数组下标被求值两次，而 AST 层没有临时变量可用来只求值一次。所以当目标是
  数组元素时，下标被限制为**变量或整数字面量**（重复求值安全）；`a[f()] += 1` 会被拒绝，
  诊断提示改写为 `a[i] = a[i] + ...`。这是一处有意的语言限制。
- 只支持后缀 `i++` / `i--` 作为语句；不支持前缀 `++i`，也不支持自增作为表达式使用；
  表达式中的函数调用仍可能有副作用，优化器必须保留求值顺序。
- 当前不支持整个数组赋值的专门语法；`a = b;` 可以被 Parser 接受为普通赋值，但语义阶段会拒绝数组整体赋值。

### 6.4 for 头部简单语句

`for` 的 init/update 复用上面的 `exprStmt` 规则（不含末尾分号），因此
`for (i = 0; i < n; i++)` 与 `for (i = 0; i < n; i += 2)` 都可以写。分号由 `forStmt` 消费。

## 7. 表达式

当前 Parser 的表达式优先级从低到高如下：

```ebnf
expr ::= orExpr

orExpr ::= andExpr ("||" andExpr)*

andExpr ::= equalityExpr ("&&" equalityExpr)*

equalityExpr ::= relationalExpr (eqOp relationalExpr)*
eqOp ::= "==" | "!="

relationalExpr ::= additiveExpr (relOp additiveExpr)?
relOp ::= ">" | "<" | ">=" | "<="

additiveExpr ::= term (("+" | "-") term)*

term ::= factor (("*" | "/" | "%") factor)*

factor ::= "(" expr ")"
         | "-" factor
         | charLiteral
         | intLiteral
         | floatLiteral
         | doubleLiteral
         | methodCall
         | arrayAccess
         | arrayLength
         | identifier
         | stringToken
         | "!" factor
         | "true"
         | "false"

methodCall ::= methodNameToken "(" callArgs? ")"
callArgs ::= expr ("," expr)*

arrayAccess ::= identifier "[" expr "]"
arrayLength ::= identifier "." "length"
```

当前实现细节：

- `||` 和 `&&` 左结合。
- 相等运算符 `==`、`!=` 左结合，且优先级**低于**关系运算符（与 C 一致）。因此
  `a < b == c < d` 解析为 `(a < b) == (c < d)`，这在 Lemon 中是合法的 `bool == bool` 比较。
- 关系运算符 `>`、`<`、`>=`、`<=` 是**非结合**的：`a < b < c` 在语法阶段即被拒绝，
  诊断为「关系运算符不可连用」。这是对 C 的有意偏离——Lemon 的 `bool` 是独立类型且
  没有 `int`/`bool` 隐式转换，`a < b < c` 永远无法通过类型检查，在语法阶段给出准确诊断
  优于让它漂到语义阶段报「左侧为 bool」。
  在错误收集模式下，剩余的比较链会按左结合就地消费掉，因此一条链只产生一条诊断，
  不会触发恐慌模式同步而产生连带错误。
- `+`、`-` 左结合。
- `*`、`/`、`%` 左结合。
- 一元负号支持，例如 `-x`、`-(a + b)`。
- 逻辑非递归作用于下一个 factor，因此 `!x`、`!(expr)` 和 `!!x` 都可解析。
- 方法调用既可作为表达式，也可作为语句。
- 表达式中的方法调用只接受普通 `identifier`；`main` 关键字 token 只用于入口方法定义，不能作为普通方法调用。
- `arrayLength` 只接受 `.length`，其他属性名会在 Parser 阶段报错。
- `StringLiteral` token 可以作为表达式构建 `Ast.Expr.Str`，裸 `String` 关键字不会被当作字符串表达式接受。

## 8. 当前不属于语法规则的检查

以下规则由语义分析阶段负责，不应写进 Parser 文法：

- 必须存在 `void main()`。
- `main` 不能有参数。
- 非 `void` 方法不能正常落到方法末尾：路径应返回值或不终止。字面量 true/false 条件
  参与可达性分析；一般运行时条件保守地视为两个方向均可执行。
- 确定赋值只合并可达的正常后继。return 不参加后续合流；break 进入所属循环出口；
  for 的 continue 进入更新语句，while 的 continue 回到条件。循环嵌套分别记录这些路径。
- 不可达语句仍进行名称和类型检查，但不会建立后续可达路径，也不报告无实际读取的未赋值。
- `void` 调用不能作为表达式使用。
- 变量必须先声明后使用。
- 块内变量离开块后不可见。禁止遮蔽：只要名字在任一尚未关闭的作用域中可见，
  再次声明即为重复声明（与 Java 一致，形参也参与判定）。作用域关闭后名字随之消失，
  因此**并列的兄弟块可以复用同一个名字**，且各自类型可以不同：
  `{ int v; } { double v; }` 合法，而 `int v; { int v; }` 是重复声明。
  重复声明只报一次——重复的符号仍会进入当前作用域，避免后续引用级联报「未定义的变量」。
- 局部变量必须先赋值后读取。
- 赋值类型必须兼容。
- `if`、`while`、`for` 条件必须是 `bool`。
- 方法实参数量与类型必须匹配。
- 数组下标必须是 `int`。
- 数组元素赋值类型必须兼容。
- `.length` 只能用于数组。
- `break` 和 `continue` 只能在循环中使用。
- `printf` 占位符数量与参数类型必须匹配。

## 9. 当前不支持的语法

```text
String 数组、字符串元素赋值
指针
嵌套结构体 / 类字段 / 多 class
全局变量
数组初始化：int a[3] = ...
数组字面量
空语句：;
do while
switch
前缀自增自减与表达式中的自增自减
位运算
三目运算符
函数重载
泛型
import / package
```

## 10. Parser 与文法的已知不理想实现点

这些不是本文档错误，而是当前代码事实：

1. 字符串变量、字符串参数和字符串返回值仍未作为完整语言特性开放。
2. 语句层已统一到 `assignTarget` 入口，Parser 只用 `lookahead(1)` 区分「方法调用语句」和
   「赋值目标」这一处。表达式层的 `factor` 仍用 `lookahead(1)` 区分 `f(`、`a[`、`a.length`。
   要做成通用的 postfix 链（`f()[0]`、`a[i][j]`），需要先把 `Expr.ArrayAccess`／`Expr.ArrayLength`
   从「持有数组名字符串」改为「持有基表达式」，这会连带改动语义分析、Typed-AST 与 IR 翻译。
   在语言引入嵌套数组之前，这个改动没有对应的类型可表达，因此暂未进行。
3. 方法级 locals 清单仍然存在，但已改为**从语句树派生**（`MethodSingle` 构造时按源码顺序
   遍历收集），Parser 不再在解析过程中把声明提升到方法级。语义分析完全不使用这张清单，
   作用域可见性只由作用域栈决定；后端使用 Typed-AST 的符号与局部变量列表分配槽位；
   `TranslatorVisitor` 也委托给共享 LemonIR 管线。被遮蔽或同名的声明各自是独立符号，因此会得到独立槽位。
4. `String` 可以作为变量、形参和返回类型。

## 字符串和输入

字符串不可变。两个 String 可用 `+` 拼接，`==` 和 `!=` 比较内容。对 String 变量，`s.length` 返回 UTF-16 代码单元数，`s[i]` 从零开始读取 char，越界时报运行时错误。用 `%s` 输出字符串，用 `%c` 输出字符。格式串本身仍须为字面量。

`readInt()`、`readDouble()` 和 `readChar()` 按空白分隔读取。小数支持十进制和科学计数法，必须有限。字符须为单个非空白 UTF-16 代码单元。`readLine()` 读取整行并保留空行。紧跟按词读取时，先跳过分隔空格及制表符，若已到行尾则读取下一行。输入编码为 UTF-8。

示例见 [Greeting.lemon](../studio-native/Greeting.lemon)。先输入 Andy Lee，再输入 98.5 A，输出 `Hello Andy Lee 8 A 98.5 A`。

## 矩形二维数组

```ebnf
matrixDecl ::= elementType id "[" expr "]" "[" expr "]" ";"
matrixParam ::= elementType id "[" "]" "[" "]"
matrixAccess ::= id "[" expr "]" "[" expr "]"
elementType ::= "int" | "double" | "float" | "bool" | "char"
```

尺寸与下标均要求 int。声明时先求行数再求列数，各求值一次，允许空矩阵。尺寸为负或元素总数超出有符号 32 位整数范围时报错。行列从 0 开始，分别检查边界。`m.length` 和 `m.rows` 表示行数，`m.cols` 表示列数。传参共享元素存储。暂不支持整行赋值、交错数组和 String 数组。复合赋值与自增要求下标为变量或整数常量。

编译器使用按行排列的一维数组和两个隐藏尺寸参数。MATRIX_SIZE 检查元素总数，MATRIX_INDEX 分别检查行列并计算偏移。JVM 生成目录中的 site/ilemon/runtime/LemonMatrix.class 需随程序一起保留。示例见 [Matrix.lemon](../studio-native/Matrix.lemon)。

## 结构体

```ebnf
structDecl ::= "struct" id "{" fieldDecl fieldDecl* "}" ";"?
fieldDecl ::= ("int" | "float" | "double" | "bool" | "char" | "String") id ";"
recordLocal ::= structName id ("[" expr "]")? ";"
recordParam ::= structName id ("[" "]")?
fieldAccess ::= id ("[" expr "]")? "." id
```

结构体定义写在 class 之前或类内首个方法之前。类型按名称区分，字段布局相同的不同类型不能互传。局部结构体自动分配，数值和 char 初值为零，bool 为 false，String 为空串。结构体数组只支持一维，长度表达式只求值一次，可通过 .length 查询。

调用时可以传单个变量、数组元素或整个数组。参数按引用共享字段存储，传入某个元素时先验证下标。只支持逐字段读写，不支持整条记录赋值、结构体返回值、嵌套结构体或数组字段。结构体内部按字段分列存储，字符串列仅用于结构体，不开放普通 String 数组声明。
