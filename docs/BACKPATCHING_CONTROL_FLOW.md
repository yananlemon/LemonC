# LemonIR 控制流拉链回填

更新于 2026-09-09。本文描述当前实现。

## 设计约束与入口

Typed-AST → LemonIR 的所有跳转均先生成目标为空的指令，通过 `makelist`、`merge`、
`backpatch` 完成目标绑定。适用范围包括 if/else、while、for、短路逻辑、语句顺序连接、
break/continue，以及布尔表达式在值上下文中的物化。return 保持 RET 终止指令。

- `src/main/java/site/ilemon/ir/Backpatcher.java`：真正的单链表、链头/链尾与回填检查。
- `src/main/java/site/ilemon/ir/AstToIrTranslator.java`：按 Typed-AST 结构综合与回填控制流属性。
- `src/main/java/site/ilemon/ir/IrGraphPrinter.java`：最终控制流图的 DOT 输出。
- `TranslatorVisitor`：旧调用方式的兼容适配器，委托给相同的 Typed-AST → IR → JVM 管线。
  保留构造器、`visit(program)`、`program.accept(visitor)` 和 `prog`；孤立语句/表达式翻译不再支持。

“100%”指此处的控制流构造阶段。JVM/VM 后端将已确定的 IR 跳转降低成目标指令，
其中比较运算的机器指令展开、地址重定位属于后端实现，不属于另一个语法制导翻译入口。
CLI 默认先优化 Typed-AST；被优化器删除的源码结构自然不会进入翻译。演示原始结构请加 `--no-optimize`。

## 链的数据结构与所有权

一个待回填节点保存跳转指令引用和下一节点。`PatchList` 保存链头、链尾、所属函数回填器、
链编号及是否已消费。目标标签在回填前保持 null，不以提前生成标签假装回填。

| 操作 | 语义 | 复杂度 |
|---|---|---|
| `makelist(jump, location)` | 为新生成的无目标跳转建单节点链 | O(1) |
| `empty()` | 建立空链 | O(1) |
| `merge(a, b)` | 将 a 的尾节点连接到 b 的头节点，返回新链句柄，消费两个输入 | O(1) |
| `backpatch(list, target)` | 为链上每条指令填入目标，消费链 | O(链长) |

禁止跨函数混链、同链自合并、合并后使用旧句柄、重复回填及重复登记指令。
每个方法结束时 `verifyComplete` 核对全部 IR 跳转：必须登记过、已回填、目标存在且未被修改。
通过登记集合与实际指令集合的双向核对，还能发现绕过建链的跳转或游离指令。
随后 `IrVerifier` 验证寄存器、类型、基本块和可达路径上的定义使用关系。

## 语法制导规则

条件表达式综合 `truelist` 和 `falselist`，语句综合 `nextlist`。
每一层循环另外保存自己的 `breaks` 和 `continues` 链。

| 结构 | 翻译动作 |
|---|---|
| 一般布尔原子 E | 求得 bool 值；生成 `BR_TRUE value, ?` 和 `JMP ?`，分别建真假链 |
| true / false | 生成一条 `JMP ?`，只建立对应方向的链，另一个方向为空 |
| `!E` | 交换 E 的真假链，无须生成 NOT 指令 |
| `E1 && E2` | 回填 E1 真链至 E2 入口；结果真链取 E2 真链，假链合并两者假链 |
| `E1 || E2` | 回填 E1 假链至 E2 入口；结果假链取 E2 假链，真链合并两者真链 |
| `S1; S2` | 回填 S1.nextlist 到 S2 入口；结果取 S2.nextlist |
| `if(E) S` | 回填真链到 S；结果合并 E 假链与 S.nextlist |
| `if(E) S1 else S2` | 回填真假链到对应分支；结果合并两分支 nextlist |
| `while(E) S` | 入口链回填到条件；真链进入 S；S.nextlist 与 continues 合并回填到条件；假链与 breaks 合并为循环 nextlist |
| `for(I; E; U) S` | I 后继进入条件；真链进入 S；S.nextlist 与 continues 进入 U；U.nextlist 回填条件；假链与 breaks 为出口链 |
| break / continue | 当前指令建链，合并到最近循环对应链；语句 nextlist 为空 |
| return | 生成 RET，语句 nextlist 为空 |

普通语句和空块的正常后继也生成待回填跳转，使顺序连接采用相同规则。
这会产生较多基本块与显式跳转，是当前教学 IR 的有意取舍；本次没有增加 IR 跳转消除优化。

空链表示没有该方向的可达路径：不生成对应分支或短路右侧。例如 `false && x` 不读取 x，
`side() && false` 仍执行 side()。恒真循环没有假链；若也没有可达 break，循环 nextlist 为空，
后续语句不生成，非 void 方法也不添加虚假的末尾返回。

## 值上下文的布尔表达式

布尔初始化、赋值、数组元素、实参、返回值与比较操作数都通过相同真假链翻译：

1. 为表达式生成真假链。
2. 真链回填到结果寄存器赋 true 的块，假链回填到赋 false 的块。
3. 合并两个赋值块的后继链，回填到汇合块。
4. 后续指令使用结果寄存器。

只有一个可达方向时只生成该方向的赋值块。不会为了物化 bool 而提前执行被短路的调用。

## 可复现演示

示例：[`BackpatchDemo.lemon`](../examples/BackpatchDemo.lemon)。它包含嵌套 for/while、
break、两种 continue 目标、短路调用、布尔数组、布尔实参与返回值。

```sh
mvn clean package -DargLine=-Dfile.encoding=UTF-8
java -jar target/LemonC-0.1-beta-jar-with-dependencies.jar examples/BackpatchDemo.lemon --run-vm --no-optimize --dump-backpatch --dump-ir --dump-cfg
```

完整检查管线可用 `--pipeline --no-optimize`，包含 tokens、Typed-AST、回填、CFG、IR、VM 字节码和输出。
`--dump-cfg` 输出 DOT 文本，可以交给 Graphviz 渲染；它不是应用内交互图。
版本号仍保持 0.1-beta；完成这一阶段不等于已经发布 1.0。

日志中每条链带方法名和编号，单节点建链还带基本块、块内指令下标（从 0 开始）与源码范围：

```text
makelist L... = [block#0 @... JMP -> ?]
merge L... + L... -> L...
backpatch L... -> target_block
complete main: ... jumps patched exactly once
```

上面的省略号是格式说明；实际命令输出真实编号、源码范围和目标。配合最终 IR，可以逐条核对跳转。
正常运行的输出必须是：

```text
1 3 total=12
```

2 和 4 对应的调用被短路跳过；两个循环对 total 的累加结果为 12。
默认编译不收集或打印回填日志，只有显式 dump 或 pipeline 模式启用日志。

## 验收证据

- `BackpatcherTest`：漏填、重复填、混链、自合并、旧句柄、绕过回填、修改目标、无效目标等防护。
- `BackpatchTranslationTest`：每条跳转与建链事件一一对应、常量单边链、不可达读取、无限循环、日志重置。
- `BackendEquivalenceTest`：完整真值表、各类布尔值上下文、嵌套循环、副作用顺序，优化开关与双后端对照。
- `LemonVmCliTest`：演示参数、真实回填日志、CFG/IR 输出和程序结果。
- 示例输出 manifest 为演示保存独立的预期结果，全体根目录示例均在 JVM 与 VM 上校验。
