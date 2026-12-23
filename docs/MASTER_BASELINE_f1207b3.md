# LemonC 合并前记录 · JVM 单后端基线

核验日期为 2026-12-23（北京时间）。本记录固定比较两个提交，不包含工作区尚未提交的 README、Logo、演示和发布说明。尚未创建标签、合并或发布。

## 1. 可恢复的版本坐标

| 项目 | 核验结果 |
|---|---|
| [GitHub master](https://github.com/yananlemon/LemonC/commit/f1207b3b493f1cb867e2a01d2080e63e8071b8bd) | `f1207b3b493f1cb867e2a01d2080e63e8071b8bd`，网页最新提交与本地 master、origin/master 一致，页面状态为 success |
| 提交时间与主题 | 2026-06-02 15:58:02 +08:00，完善 LemonC 诊断与数组语义能力 |
| Git 树 | `12378ad73399340cacfad62d42f27edd6b15e9dd` |
| [开发基线](https://github.com/yananlemon/LemonC/commit/266612f50cebd2f3840e00a992f010a539dcf160) | 本地 feature/lemon-vm 与远程跟踪引用均为 `266612f50cebd2f3840e00a992f010a539dcf160`。本次 Git 命令行 DNS 失败，未实时刷新开发分支 |
| [提交差异](https://github.com/yananlemon/LemonC/compare/f1207b3...266612f) | master 独有 0 个提交，开发分支独有 15 个。212 个文件，增加 35,161 行，删除 4,795 行。旧提交是开发提交的祖先 |
| [历史标签](https://github.com/yananlemon/LemonC/tags) | `v0.1` → `d8de671`，`v0.2_20190811` → `a47e427`。两个标签均保留，无标签指向本次旧基线 |

## 2. 功能边界

| 范围 | master · f1207b3 | feature/lemon-vm · 266612f |
|---|---|---|
| 编译链 | Java 词法、递归下降解析、语义检查、AST 优化、控制流回填、Jasmin 生成 JVM class | 增加独立 Typed AST、共享 LemonIR、LemonVM 字节码、C++ 运行时和 Lemon 自举工具链 |
| 类型和数据 | int、float、double、bool、固定长度一维数值数组、数组传参和 length，printf 使用字符串字面量 | 增加 char、String 变量、运行时定长数组、矩阵、结构体和枚举 |
| 控制流 | 分支、while、for、break、continue、函数与递归。for 初始化可给已有变量赋值 | 增加循环头局部声明、作用域检查、复合赋值和自增自减 |
| 交互 | printf、printLine、错误上下文、CLI 的 tokens、AST、IR 和 verbose 输出 | 增加标准输入、受限文件读取、桌面 Studio、执行回放和栈堆查看 |
| 构建 | Maven 0.1-beta，JUnit 4.11 | Maven 仍为 0.1-beta，JUnit 4.13.2。发布前核对版本及脚本引用 |

旧版的实验性原生工具不计作生产后端。上表综合源码和测试，以下列出单独复现的行为。

## 3. 验证证据

- 旧版从指定提交导出到独立目录，在 Windows x64、JDK 21、Maven 离线缓存上执行 package。204 项通过，失败、错误、跳过均为 0。AllExamplesJvmTest 覆盖 85 个根目录示例，逐个核对真实 JVM 输出。旧 README 的 176 项、82 个示例已过期。
- 开发版沿用当日独立构建记录，457 项通过，失败、错误、跳过均为 0。原生端 87 个示例通过，两代自举产物一致。两套测试的覆盖范围不同。上述本机记录不能替代最终 PR 的 Linux/JDK 8 CI。
- 对比两个提交的 example-output-manifest.tsv，按名称解码 Base64。85 个旧示例源码全部保留，84 个预期输出逐字节相同。新增 BackpatchDemo 和 CompoundAssign。
- 唯一预期输出变化为 ArrayTest02。旧 JVM 实跑得到 `10.010000228881836 20.020000457763672 30.030000686645508`，新原生版得到 `10.01 20.02 30.03`。清单变化来自数值语义修复 `f580fef`。依赖旧文本的快照需更新。
- 单独运行下列 Scope.lemon，旧版在初始化的 int 处报语法错误，退出码 1。新原生版输出 `012`。使用 i=i+1 避免同时测试自增语法。

```lemon
class Scope {void main(){for(int i=0;i<3;i=i+1){printf("%d",i);}}}
```

### 复现旧版

在仓库根目录执行。使用唯一临时目录，不切换当前分支。若依赖未缓存，联网后去掉 Maven 的 -o。

```powershell
$base = 'f1207b3b493f1cb867e2a01d2080e63e8071b8bd'
$out = Join-Path $env:TEMP ("lemon-" + [guid]::NewGuid())
git archive --format=zip -o "$out.zip" $base
if ($LASTEXITCODE) { throw 'archive failed' }
Expand-Archive -LiteralPath "$out.zip" -DestinationPath $out
Push-Location $out
try {
    New-Item -ItemType Directory -Force target | Out-Null
    mvn -o package "-DargLine=-Djava.io.tmpdir=$pwd\target"
    if ($LASTEXITCODE) { throw 'baseline failed' }
    java -jar target/LemonC-0.1-beta-jar-with-dependencies.jar examples/ArrayTest02.lemon
    if ($LASTEXITCODE) { throw 'compile failed' }
    java -cp target/lemonc ArrayTest02
} finally { Pop-Location }
```

## 4. 标签及合并决策

建议创建附注标签 `baseline/jvm-f1207b3`，只标记旧版历史节点，不发布旧版 Release。Git 已保留祖先提交，标签方便定位、复现实验和对照教学。新发行号 `v0.2.0` 留给最终验证过的合并结果。避免给旧版补造版本号或移动历史标签。

以下为待执行操作，推送会公开标签。必须核对远端主分支，不能在开发分支直接对 HEAD 打旧标签。

```powershell
$base = 'f1207b3b493f1cb867e2a01d2080e63e8071b8bd'
$tag = 'baseline/jvm-f1207b3'
git fetch origin --tags
if ($LASTEXITCODE -or (git rev-parse origin/master) -ne $base) { throw 'Recheck master' }
git tag -a $tag $base -m 'JVM baseline before LemonVM and self-hosting. 204 tests, 85 JVM examples.'
if ($LASTEXITCODE -or (git rev-parse "refs/tags/$tag^{commit}") -ne $base) { throw 'Check tag' }
git push origin "refs/tags/$tag"
if ($LASTEXITCODE) { throw 'Tag push failed' }
git ls-remote origin "refs/tags/$tag^{}"
```

最后一条输出的提交应与 $base 一致。若标签已存在，先检查其目标，禁止强制覆盖。

### 合并前待办

- [ ] 确认远端标签、主分支与开发分支的最新提交。若 master 变化，刷新本记录并重新测试。
- [ ] 将文档和品牌素材纳入最终提交，复核根目录临时重构脚本及 `git diff --check master HEAD` 的 23 处空白提示，保留必要的 Markdown 换行。
- [ ] 在 PR 中列明 ArrayTest02 输出变化、语言新增项以及原生执行边界。检查最终 CI，复跑原生自举和桌面包测试。
- [ ] 合并后记录 PR、合并提交、测试结果和发布包校验值。正式标签指向实际验证的合并提交。

查阅旧源码可用 `git archive`。如需恢复线上主分支，按实际合并方式另开回退 PR 并重新测试，避免强推改写历史。
