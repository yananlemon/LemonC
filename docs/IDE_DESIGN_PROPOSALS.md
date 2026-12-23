# LemonC 现代桌面端教学 Studio (v2.0 深度升级版)

针对您提出的**“让抽象语法树（Typed-AST）和虚拟机（LemonVM）更加真实好看”**，我们对方案 C（**LemonC Teaching Studio**）进行了深度视觉与架构重设计，彻底告别呆板的文件夹折叠树和纯文本日志，直接将 `LemonC` 内核里的真实 Java 数据结构映射为高颜值可视化画布。

---

## 一、 升级版全局视图：LemonC Teaching Studio v2.0

* **高清原图路径**：[docs/ide-designs/option_c_studio_v2_overview.jpg](ide-designs/option_c_studio_v2_overview.jpg)

![LemonC Teaching Studio v2.0 全局视图](ide-designs/option_c_studio_v2_overview.jpg)

### 界面三大进化点
1. **左栏（源码 + 运行时内联气泡）**：
   * 在当前断点行（如第 14 行）直接在代码右侧渲染半透明内联变量胶囊 `n = 4`、`arr = @heap#0 (int[3])`。
2. **中栏（2D 无限缩放 Typed-AST 节点画布 + 右下角 Mini-map 缩略图）**：
   * 用带发光贝塞尔曲线的 **2D 节点卡片图（Node-Link Graph）** 替代传统树形列表；
   * 卡片头部按语法角色分色（紫色声明 `TypedAst.Program`/`Method`、蓝色控制流 `TypedAst.If`、青绿色带类型表达式 `TypedAst.LT [type: bool]` / `TypedAst.Add [type: int]`）；
   * 每个节点明确标注 `SourceSpan`（如 `span: 4:9..8:10`）、形参/局部变量符号表（`formals: [n: int]`）以及分支角色（`condition` / `thenStmt` / `elseStmt`）。
3. **右栏（LemonVM 硬件级寄存器 + 栈帧 + 堆指针拓扑图）**：
   * **顶部 CPU 解码器**：展示 `PC = 0014`、指令周期计数、绿色高亮的 `_RetVal Register = 3 (INT)` 以及当前执行的 `.lbc` 指令流 `▶ 0014: Call _fib`；
   * **中部 `RuntimeStack` 栈帧内存映射**：按 `Frame #2: fib(n=2) | FP=7` 与 `Frame #1: main() | FP=3` 分组，清晰展示每个槽位的 `FrameMarker(func=0, oldFP=3)`、`retAddr = PC:0019`、参数与局部变量；
   * **底部 `VmHeap` 动态数组与跨区指针线**：从栈槽 `Slot 2: local arr = @ArrayRef(#0)` 直接拉出一条**青色曲线指针箭头**指向堆内存中的 `Heap #0 [VmArray: INT_ARRAY, length=3]`，实时高亮数组格子 `[0]: 1 | [1]: 2 | [2]: 3`。

---

## 二、 核心面板特写：Typed-AST 优化折叠画布 & LemonVM 物理栈/堆检查器

* **高清原图路径**：[docs/ide-designs/option_c_ast_vm_closeup.jpg](ide-designs/option_c_ast_vm_closeup.jpg)

![Typed-AST 画布与 LemonVM 物理内存特写](ide-designs/option_c_ast_vm_closeup.jpg)

### 特写细节解析
1. **左侧：`Typed-AST` 交互式画布与 `AstOptimizer` 常量折叠动态透视**
   * **真实还原 `AstOptimizer` 的 `EvaluationEffect`**：在 `(2 + 3) * 4` 子树上，用半透明虚线框保留折叠前的原始表达式节点（标注 `EvaluationEffect: PURE`），并用金色闪电徽标 `⚡ Constant Folded` 指向折叠后的单节点 `TypedAst.IntLiteral (value = 20, type = int)`；
   * **真实还原无后缀浮点数的上下文定型**：展示 `TypedAst.Add [type: double]` 下挂载 `TypedAst.FloatLiteral (raw: "0.1" -> contextual double: 0.1d)`，把你在 `SemanticVisitor` 和 `AstToIrTranslator` 里精心设计的精度保持机制直观呈现出来。
2. **右侧：`LemonVM` 物理栈槽与堆内存调试引擎**
   * **五大核心状态寄存器栏**：`[PC: 0x001A (26)]` | `[FP (FrameIndex): 8]` | `[SP (TopIndex): 9]` | `[_RetVal: 144 (INT)]` | `[Instruction: ArrSet -3, #2, -1]`；
   * **`RuntimeStack` 双坐标物理槽位表**：同时显示**绝对栈下标（`Abs Index 00..09`）**与**相对当前栈帧偏移（`Rel Offset -3, -2, -1, FP`）**、值类型标签（`FRAME_MARKER` / `INSTR_INDEX` / `ARRAY_REF` / `INT`）以及左侧的调用帧括号分组（`main()` → `fib(4)` → `fib(3)`）；
   * **底部时间旅行控制条（Time-Travel Scrubber）**：`Step 42 / 186 [⏮] [◀ Step Back] [▶ Step Into] [⏭ Step Over]`，支持在教学演示时随时往前倒退一步看栈帧是怎么压入和弹出的。
