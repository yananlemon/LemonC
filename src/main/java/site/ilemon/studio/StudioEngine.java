package site.ilemon.studio;

import site.ilemon.ast.Ast;
import site.ilemon.codegen.ByteCodeGenerator;
import site.ilemon.codegen.ast.Label;
import site.ilemon.exception.CompilerException;
import site.ilemon.exception.LexException;
import site.ilemon.ir.AstToIrTranslator;
import site.ilemon.ir.IrBlock;
import site.ilemon.ir.IrFunction;
import site.ilemon.ir.IrGraphPrinter;
import site.ilemon.ir.IrInstruction;
import site.ilemon.ir.IrOpcode;
import site.ilemon.ir.IrProgram;
import site.ilemon.ir.IrToJvmTranslator;
import site.ilemon.ir.IrToVmTranslator;
import site.ilemon.ir.IrValue;
import site.ilemon.ir.IrVerifier;
import site.ilemon.lexer.Lexer;
import site.ilemon.lexer.Token;
import site.ilemon.lexer.TokenKind;
import site.ilemon.optimizer.AstOptimizer;
import site.ilemon.parser.ParseDiagnostic;
import site.ilemon.parser.ParseResult;
import site.ilemon.parser.Parser;
import site.ilemon.semantic.SemanticResult;
import site.ilemon.semantic.SemanticVisitor;
import site.ilemon.source.SourceSpan;
import site.ilemon.typedast.TypedAst;
import site.ilemon.vm.Instruction;
import site.ilemon.vm.LemonVm;
import site.ilemon.vm.RuntimeStack;
import site.ilemon.vm.Script;
import site.ilemon.vm.Value;
import site.ilemon.vm.VmArray;
import site.ilemon.vm.VmBytecodeWriter;
import site.ilemon.vm.VmException;
import site.ilemon.vm.VmFunction;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * In-memory compiler pipeline and LemonVM time-travel execution tracer for LemonC Teaching Studio.
 *
 * <p>Produces a single self-contained JSON payload containing:</p>
 * <ul>
 *   <li>Lexer tokens with exact {@link SourceSpan} coordinates</li>
 *   <li>Structured diagnostics across Lexer, Parser, Semantic Analyzer, and Runtime</li>
 *   <li>2D Node-Graph ready {@link TypedAst} (both unoptimized and optimized, with constant-folding diff metadata)</li>
 *   <li>Control-Flow Graph (CFG blocks &amp; edges + DOT source) and Backpatcher step trace</li>
 *   <li>Side-by-side JVM Jasmin assembly (with dataflow stack/locals limits) and LemonVM {@code .lbc} bytecode</li>
 *   <li>Step-by-step LemonVM time-travel snapshots (Registers {@code PC/FP/SP/_RetVal}, dual-coordinate {@code RuntimeStack} frames with variable names, and {@code VmHeap} arrays)</li>
 * </ul>
 */
public final class StudioEngine {

    private static final Pattern CLASS_NAME_PATTERN =
            Pattern.compile("\\bclass\\s+([A-Za-z_][A-Za-z0-9_]*)");

    public static final int DEFAULT_MAX_TRACE_STEPS = 1200;

    private StudioEngine() {
    }

    public static String inferClassName(String sourceCode, String fallback) {
        if (sourceCode != null) {
            Matcher matcher = CLASS_NAME_PATTERN.matcher(sourceCode);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return (fallback == null || fallback.trim().isEmpty()) ? "LemonProgram" : fallback.trim();
    }

    public static String analyzeAndTraceJson(String sourceCode, boolean optimize, int maxTraceSteps) {
        return analyzeAndTraceJson(sourceCode, optimize, maxTraceSteps, "");
    }

    public static String analyzeAndTraceJson(String sourceCode, boolean optimize, int maxTraceSteps, String input) {
        return analyzeAndTraceJson(sourceCode, optimize, maxTraceSteps, input, null);
    }

    public static String analyzeAndTraceJson(String sourceCode, boolean optimize, int maxTraceSteps,
                                             String input, site.ilemon.runtime.LemonInput.Prompt prompt) {
        return analyzeAndTraceJson(sourceCode, optimize, maxTraceSteps, input, prompt, null, false);
    }

    public static String analyzeAndTraceJson(String sourceCode, boolean optimize, int maxTraceSteps,
            String input, site.ilemon.runtime.LemonInput.Prompt prompt,
            java.util.function.Consumer<String> outputListener, boolean finishExecution) {
        return analyze(sourceCode, optimize, maxTraceSteps, input, prompt, outputListener, finishExecution, false);
    }

    public static String diagnosticsJson(String source) {
        return analyze(source, false, 0, "", null, null, false, true);
    }

    private static String analyze(String sourceCode, boolean optimize, int maxTraceSteps,
            String input, site.ilemon.runtime.LemonInput.Prompt prompt,
            java.util.function.Consumer<String> outputListener, boolean finishExecution, boolean checkOnly) {
        String safeSource = sourceCode == null ? "" : sourceCode;
        String className = inferClassName(safeSource, "StudioDemo");
        int stepCap = maxTraceSteps <= 0 ? DEFAULT_MAX_TRACE_STEPS : Math.min(maxTraceSteps, 5000);

        JsonBuilder json = new JsonBuilder();
        json.beginObject();
        json.field("className", className);
        json.field("optimizeEnabled", optimize);

        List<StudioDiagnostic> diagnostics = new ArrayList<StudioDiagnostic>();
        Label.resetCounter();

        Lexer lexer = new Lexer(className, safeSource);
        boolean lexSuccess = true;
        try {
            lexer.lexicalAnalysis();
        } catch (LexException e) {
            lexSuccess = false;
            diagnostics.add(parseLexDiagnostic(e.getMessage()));
        }

        // 1. Serialize Tokens
        json.key("tokens").beginArray();
        for (Token token : lexer.getTokens()) {
            json.beginObject();
            json.field("kind", token.getKind().name());
            json.field("lexeme", token.getLexeme());
            writeSpanFields(json, token.getSourceSpan());
            json.endObject();
        }
        json.endArray();

        ParseResult parseResult = null;
        if (lexSuccess) {
            try {
                Lexer parserLexer = new Lexer(className, safeSource);
                Parser parser = new Parser(parserLexer);
                parseResult = parser.parseCollecting();
                for (ParseDiagnostic pd : parseResult.getDiagnostics()) {
                    diagnostics.add(new StudioDiagnostic(
                            "PARSER", pd.getLine(), pd.getColumn(),
                            pd.getLine(), pd.getColumn() + 1,
                            stripFirstLineMessage(pd.getMessage())));
                }
            } catch (Exception e) {
                diagnostics.add(new StudioDiagnostic("PARSER", 1, 1, 1, 2, e.getMessage()));
            }
        }

        SemanticVisitor semantic = null;
        SemanticResult semanticResult = null;
        TypedAst.Program rawTypedProgram = null;
        TypedAst.Program optTypedProgram = null;

        if (lexSuccess && parseResult != null && !parseResult.hasErrors() && parseResult.getProgram() != null) {
            semantic = SemanticVisitor.collecting();
            semanticResult = semantic.analyze(parseResult.getProgram());
            rawTypedProgram = semanticResult.getProgram();
            if (!semantic.passOrNot()) {
                for (SemanticResult.Diagnostic diagnostic : semanticResult.getLocatedDiagnostics()) {
                    SourceSpan span = diagnostic.span;
                    diagnostics.add(new StudioDiagnostic("SEMANTIC", span.getStartLine(), span.getStartColumn(),
                            span.getEndLine(), span.getEndColumn(), diagnostic.message));
                }
            } else if (!checkOnly) {
                optTypedProgram = new AstOptimizer().optimize(rawTypedProgram);
            }
        }

        boolean compileSuccess = lexSuccess
                && parseResult != null && !parseResult.hasErrors()
                && semantic != null && semantic.passOrNot()
                && rawTypedProgram != null;

        if (checkOnly) return finishJson(json, diagnostics, compileSuccess);

        // 2. Serialize AST graphs (Raw Typed-AST, Optimized Typed-AST with folding diffs)
        int[] nodeCounter = new int[]{1};
        if (rawTypedProgram != null) {
            TypedAst.Program activeAst = (optimize && optTypedProgram != null)
                    ? optTypedProgram : rawTypedProgram;
            json.key("typedAst").beginObject();
            serializeProgramNode(json, activeAst, rawTypedProgram, optimize, nodeCounter);
            json.endObject();

            json.key("rawTypedAst").beginObject();
            serializeProgramNode(json, rawTypedProgram, null, false, new int[]{10000});
            json.endObject();
        } else {
            json.key("typedAst").nullValue();
            json.key("rawTypedAst").nullValue();
        }

        // 3. Build IR, Backpatch trace, CFG, JVM Jasmin, LemonVM .lbc, and Time-Travel VM Trace
        if (compileSuccess) {
            TypedAst.Program programForIr = (optimize && optTypedProgram != null)
                    ? optTypedProgram : rawTypedProgram;
            try {
                AstToIrTranslator astToIr = new AstToIrTranslator(true);
                IrProgram irProgram = astToIr.translate(programForIr);
                IrVerifier.verify(irProgram);
                json.field("irVerified", true);

                // Backpatch events
                json.key("backpatchTrace").beginArray();
                List<String> bpEvents = astToIr.getBackpatchTrace();
                for (int i = 0; i < bpEvents.size(); i++) {
                    String ev = bpEvents.get(i);
                    json.beginObject();
                    json.field("step", i + 1);
                    json.field("text", ev);
                    json.field("kind", classifyBackpatchEvent(ev));
                    writeSpanFields(json, astToIr.getPatchSpan(i));
                    json.endObject();
                }
                json.endArray();

                // LemonIR text & structured functions/blocks/CFG
                json.field("cfgDot", IrGraphPrinter.print(irProgram));
                serializeIrAndCfg(json, "irFunctions", irProgram);
                // The comparison is compiled only; it cannot consume input or repeat side effects.
                IrProgram alternative = new AstToIrTranslator().translate(optimize ? rawTypedProgram : optTypedProgram);
                IrVerifier.verify(alternative);
                serializeIrAndCfg(json, "alternateIr", alternative);

                // Slot naming map per function (maps relative stack offset -> variable/param/temp name)
                Map<String, Map<Integer, SlotMeta>> funcSlotMeta =
                        buildFunctionSlotMetadata(programForIr, irProgram);

                // JVM Backend (Jasmin .il + stack/local limits)
                serializeJvmBackend(json, irProgram);

                // LemonVM Backend (.lbc + instruction stream + time-travel execution trace)
                IrToVmTranslator irToVm = new IrToVmTranslator(irProgram);
                Script script = irToVm.translate();
                Map<Integer,SourceSpan> lines = new java.util.LinkedHashMap<>();
                String lbcText = VmBytecodeWriter.write(script, irProgram.getClassName(), lines);
                writeLineMap(json, "lbcLines", lines);
                json.field("lbcText", lbcText);
                serializeVmInstructions(json, script);
                traceVmExecution(json, script, funcSlotMeta, className, safeSource, stepCap, diagnostics, input, prompt, outputListener, finishExecution);

            } catch (CompilerException e) {
                json.field("irVerified", false);
                diagnostics.add(new StudioDiagnostic("IR_CODEGEN", 1, 1, 1, 2, e.getMessage()));
                compileSuccess = false;
            }
        } else {
            json.field("irVerified", false);
            json.key("backpatchTrace").beginArray().endArray();
            json.field("cfgDot", "");
            json.key("irFunctions").beginArray().endArray();
            json.field("jasminText", "");
            json.key("jvmMethods").beginArray().endArray();
            json.field("lbcText", "");
            json.key("vmInstructions").beginArray().endArray();
            json.key("vmTrace").beginObject()
                    .field("completed", false)
                    .field("stepCount", 0)
                    .field("output", "")
                    .key("lineHits").beginObject().endObject()
                    .key("steps").beginArray().endArray()
                    .endObject();
        }

        return finishJson(json, diagnostics, compileSuccess);
    }

    private static String finishJson(JsonBuilder json, List<StudioDiagnostic> diagnostics, boolean compileSuccess) {
        json.field("success", compileSuccess);

        // Diagnostics array
        json.key("diagnostics").beginArray();
        for (StudioDiagnostic d : diagnostics) {
            json.beginObject();
            json.field("stage", d.stage);
            json.field("startLine", d.startLine);
            json.field("startColumn", d.startCol);
            json.field("endLine", d.endLine);
            json.field("endColumn", d.endCol);
            json.field("message", d.message);
            json.endObject();
        }
        json.endArray();

        json.endObject();
        return json.toString();
    }

    // =========================================================================
    // Typed-AST Serializer with AstOptimizer Constant-Folding Ghost Diff
    // =========================================================================

    private static void serializeProgramNode(JsonBuilder json,
                                             TypedAst.Program active,
                                             TypedAst.Program unoptimized,
                                             boolean withDiff,
                                             int[] idGen) {
        json.field("id", "n" + (idGen[0]++));
        json.field("kind", "TypedAst.Program");
        json.field("category", "DECL");
        json.field("label", "class " + active.getClassName());
        json.field("type", "program");
        json.field("detail", "methods: " + active.getMethods().size());
        writeSpanFields(json, active.getSourceSpan());
        json.field("folded", false);

        json.key("children").beginArray();
        List<TypedAst.Method> activeMethods = active.getMethods();
        List<TypedAst.Method> rawMethods = unoptimized != null
                ? unoptimized.getMethods() : Collections.<TypedAst.Method>emptyList();
        for (int i = 0; i < activeMethods.size(); i++) {
            TypedAst.Method m = activeMethods.get(i);
            TypedAst.Method rawM = (withDiff && i < rawMethods.size()) ? rawMethods.get(i) : null;
            json.beginObject();
            serializeMethodNode(json, m, rawM, withDiff, idGen);
            json.endObject();
        }
        json.endArray();
    }

    private static void serializeMethodNode(JsonBuilder json,
                                            TypedAst.Method method,
                                            TypedAst.Method rawMethod,
                                            boolean withDiff,
                                            int[] idGen) {
        json.field("id", "n" + (idGen[0]++));
        json.field("kind", "TypedAst.Method");
        json.field("category", "DECL");
        StringBuilder sig = new StringBuilder();
        sig.append(method.getReturnType()).append(' ').append(method.getName()).append('(');
        for (int i = 0; i < method.getFormals().size(); i++) {
            if (i > 0) sig.append(", ");
            TypedAst.Declaration d = method.getFormals().get(i);
            sig.append(d.getType()).append(' ').append(d.getName());
        }
        sig.append(')');
        json.field("label", sig.toString());
        json.field("type", method.getReturnType().toString());

        StringBuilder localsInfo = new StringBuilder();
        localsInfo.append("formals: ").append(method.getFormals().size())
                .append(" | locals: ").append(method.getLocals().size());
        if (!method.getLocals().isEmpty()) {
            localsInfo.append(" [");
            for (int i = 0; i < method.getLocals().size(); i++) {
                if (i > 0) localsInfo.append(", ");
                TypedAst.Declaration l = method.getLocals().get(i);
                localsInfo.append(l.getName()).append(':').append(l.getType());
            }
            localsInfo.append(']');
        }
        json.field("detail", localsInfo.toString());
        writeSpanFields(json, method.getSourceSpan());
        json.field("folded", false);

        json.key("children").beginArray();
        List<TypedAst.Stmt> stmts = method.getStatements();
        List<TypedAst.Stmt> rawStmts = rawMethod != null
                ? rawMethod.getStatements() : Collections.<TypedAst.Stmt>emptyList();
        for (int i = 0; i < stmts.size(); i++) {
            TypedAst.Stmt s = stmts.get(i);
            TypedAst.Stmt rawS = (withDiff && i < rawStmts.size()) ? rawStmts.get(i) : null;
            json.beginObject();
            serializeStmtNode(json, s, rawS, "stmt[" + i + "]", withDiff, idGen);
            json.endObject();
        }
        json.endArray();
    }

    private static void serializeStmtNode(JsonBuilder json,
                                          TypedAst.Stmt stmt,
                                          TypedAst.Stmt rawStmt,
                                          String edgeLabel,
                                          boolean withDiff,
                                          int[] idGen) {
        json.field("id", "n" + (idGen[0]++));
        json.field("edgeLabel", edgeLabel == null ? "" : edgeLabel);
        String simple = "TypedAst." + stmt.getClass().getSimpleName();
        json.field("kind", simple);
        json.field("category", "STMT");
        writeSpanFields(json, stmt.getSourceSpan());

        boolean stmtFolded = withDiff && rawStmt != null && !stmt.getClass().equals(rawStmt.getClass());
        json.field("folded", stmtFolded);
        if (stmtFolded) {
            json.field("foldSummary", "⚡ Branch Simplified from TypedAst." + rawStmt.getClass().getSimpleName());
        }

        if (stmt instanceof TypedAst.VarDecl) {
            TypedAst.VarDecl vd = (TypedAst.VarDecl) stmt;
            TypedAst.Declaration decl = vd.getDeclaration();
            json.field("label", decl.getType() + " " + decl.getName());
            json.field("type", decl.getType().toString());
            json.field("detail", "Symbol: " + decl.getSymbol().getKind()
                    + (decl.getType().hasKnownArraySize() ? " [size=" + decl.getType().getArraySize() + "]" : ""));
            json.key("children").beginArray();
            if (vd.length != null) {
                TypedAst.Expr rawLength = rawStmt instanceof TypedAst.VarDecl ? ((TypedAst.VarDecl) rawStmt).length : null;
                json.beginObject();
                serializeExprNode(json, vd.length, rawLength, "length", withDiff, idGen);
                json.endObject();
            }
            if (vd.getInitializer() != null) {
                TypedAst.Expr rawInit = (rawStmt instanceof TypedAst.VarDecl)
                        ? ((TypedAst.VarDecl) rawStmt).getInitializer() : null;
                json.beginObject();
                serializeExprNode(json, vd.getInitializer(), rawInit, "init", withDiff, idGen);
                json.endObject();
            }
            json.endArray();
        } else if (stmt instanceof TypedAst.Assign) {
            TypedAst.Assign as = (TypedAst.Assign) stmt;
            json.field("label", as.getTarget().getName() + " = ...");
            json.field("type", as.getTarget().getType().toString());
            json.field("detail", "target: " + as.getTarget().getKind() + " " + as.getTarget().getName());
            TypedAst.Expr rawExpr = (rawStmt instanceof TypedAst.Assign)
                    ? ((TypedAst.Assign) rawStmt).getExpression() : null;
            json.key("children").beginArray();
            json.beginObject();
            serializeExprNode(json, as.getExpression(), rawExpr, "rhs", withDiff, idGen);
            json.endObject();
            json.endArray();
        } else if (stmt instanceof TypedAst.ArrayAssign) {
            TypedAst.ArrayAssign aa = (TypedAst.ArrayAssign) stmt;
            json.field("label", aa.getArray().getName() + "[...] = ...");
            json.field("type", aa.getArray().getType().elementType().toString());
            json.field("detail", "array: " + aa.getArray().getType());
            TypedAst.Expr rawIdx = (rawStmt instanceof TypedAst.ArrayAssign)
                    ? ((TypedAst.ArrayAssign) rawStmt).getIndex() : null;
            TypedAst.Expr rawVal = (rawStmt instanceof TypedAst.ArrayAssign)
                    ? ((TypedAst.ArrayAssign) rawStmt).getExpression() : null;
            json.key("children").beginArray();
            json.beginObject();
            serializeExprNode(json, aa.getIndex(), rawIdx, "index", withDiff, idGen);
            json.endObject();
            json.beginObject();
            serializeExprNode(json, aa.getExpression(), rawVal, "value", withDiff, idGen);
            json.endObject();
            json.endArray();
        } else if (stmt instanceof TypedAst.If) {
            TypedAst.If ifs = (TypedAst.If) stmt;
            json.field("label", "if (...)");
            json.field("type", "control");
            json.field("detail", ifs.getElseStatement() != null ? "then + else branches" : "then branch only");
            TypedAst.If rawIf = (rawStmt instanceof TypedAst.If) ? (TypedAst.If) rawStmt : null;
            json.key("children").beginArray();
            json.beginObject();
            serializeExprNode(json, ifs.getCondition(), rawIf != null ? rawIf.getCondition() : null, "condition", withDiff, idGen);
            json.endObject();
            json.beginObject();
            serializeStmtNode(json, ifs.getThenStatement(), rawIf != null ? rawIf.getThenStatement() : null, "thenStmt", withDiff, idGen);
            json.endObject();
            if (ifs.getElseStatement() != null) {
                json.beginObject();
                serializeStmtNode(json, ifs.getElseStatement(), rawIf != null ? rawIf.getElseStatement() : null, "elseStmt", withDiff, idGen);
                json.endObject();
            }
            json.endArray();
        } else if (stmt instanceof TypedAst.While) {
            TypedAst.While ws = (TypedAst.While) stmt;
            json.field("label", "while (...)");
            json.field("type", "loop");
            json.field("detail", "while loop");
            TypedAst.While rawW = (rawStmt instanceof TypedAst.While) ? (TypedAst.While) rawStmt : null;
            json.key("children").beginArray();
            json.beginObject();
            serializeExprNode(json, ws.getCondition(), rawW != null ? rawW.getCondition() : null, "condition", withDiff, idGen);
            json.endObject();
            json.beginObject();
            serializeStmtNode(json, ws.getBody(), rawW != null ? rawW.getBody() : null, "body", withDiff, idGen);
            json.endObject();
            json.endArray();
        } else if (stmt instanceof TypedAst.For) {
            TypedAst.For fs = (TypedAst.For) stmt;
            json.field("label", "for (...; ...; ...)");
            json.field("type", "loop");
            json.field("detail", "for loop");
            TypedAst.For rawF = (rawStmt instanceof TypedAst.For) ? (TypedAst.For) rawStmt : null;
            json.key("children").beginArray();
            if (fs.getInitializer() != null) {
                json.beginObject();
                serializeStmtNode(json, fs.getInitializer(), rawF != null ? rawF.getInitializer() : null, "init", withDiff, idGen);
                json.endObject();
            }
            json.beginObject();
            serializeExprNode(json, fs.getCondition(), rawF != null ? rawF.getCondition() : null, "condition", withDiff, idGen);
            json.endObject();
            if (fs.getUpdate() != null) {
                json.beginObject();
                serializeStmtNode(json, fs.getUpdate(), rawF != null ? rawF.getUpdate() : null, "update", withDiff, idGen);
                json.endObject();
            }
            json.beginObject();
            serializeStmtNode(json, fs.getBody(), rawF != null ? rawF.getBody() : null, "body", withDiff, idGen);
            json.endObject();
            json.endArray();
        } else if (stmt instanceof TypedAst.Return) {
            TypedAst.Return rs = (TypedAst.Return) stmt;
            json.field("label", rs.getExpression() == null ? "return;" : "return <expr>");
            json.field("type", rs.getExpression() == null ? "void" : rs.getExpression().getType().toString());
            json.field("detail", "method return");
            json.key("children").beginArray();
            if (rs.getExpression() != null) {
                TypedAst.Expr rawRet = (rawStmt instanceof TypedAst.Return)
                        ? ((TypedAst.Return) rawStmt).getExpression() : null;
                json.beginObject();
                serializeExprNode(json, rs.getExpression(), rawRet, "value", withDiff, idGen);
                json.endObject();
            }
            json.endArray();
        } else if (stmt instanceof TypedAst.Printf) {
            TypedAst.Printf pf = (TypedAst.Printf) stmt;
            json.field("label", "printf(\"" + escapeDisplay(pf.getFormat()) + "\")");
            json.field("type", "io");
            json.field("detail", "args: " + pf.getExpressions().size());
            List<TypedAst.Expr> rawArgs = (rawStmt instanceof TypedAst.Printf)
                    ? ((TypedAst.Printf) rawStmt).getExpressions() : Collections.<TypedAst.Expr>emptyList();
            json.key("children").beginArray();
            for (int i = 0; i < pf.getExpressions().size(); i++) {
                TypedAst.Expr arg = pf.getExpressions().get(i);
                TypedAst.Expr rawArg = i < rawArgs.size() ? rawArgs.get(i) : null;
                json.beginObject();
                serializeExprNode(json, arg, rawArg, "arg[" + i + "]", withDiff, idGen);
                json.endObject();
            }
            json.endArray();
        } else if (stmt instanceof TypedAst.CallStmt) {
            TypedAst.CallStmt cs = (TypedAst.CallStmt) stmt;
            json.field("label", cs.getMethod().getName() + "(...)");
            json.field("type", cs.getMethod().getReturnType().toString());
            json.field("detail", "call statement");
            List<TypedAst.Expr> rawArgs = (rawStmt instanceof TypedAst.CallStmt)
                    ? ((TypedAst.CallStmt) rawStmt).getArguments() : Collections.<TypedAst.Expr>emptyList();
            json.key("children").beginArray();
            for (int i = 0; i < cs.getArguments().size(); i++) {
                json.beginObject();
                serializeExprNode(json, cs.getArguments().get(i),
                        i < rawArgs.size() ? rawArgs.get(i) : null, "arg[" + i + "]", withDiff, idGen);
                json.endObject();
            }
            json.endArray();
        } else if (stmt instanceof TypedAst.Block) {
            TypedAst.Block blk = (TypedAst.Block) stmt;
            json.field("label", "{ Block }");
            json.field("type", "block");
            json.field("detail", "statements: " + blk.getStatements().size());
            List<TypedAst.Stmt> rawList = (rawStmt instanceof TypedAst.Block)
                    ? ((TypedAst.Block) rawStmt).getStatements() : Collections.<TypedAst.Stmt>emptyList();
            json.key("children").beginArray();
            for (int i = 0; i < blk.getStatements().size(); i++) {
                json.beginObject();
                serializeStmtNode(json, blk.getStatements().get(i),
                        i < rawList.size() ? rawList.get(i) : null, "stmt[" + i + "]", withDiff, idGen);
                json.endObject();
            }
            json.endArray();
        } else {
            json.field("label", stmt.getClass().getSimpleName());
            json.field("type", "control");
            json.field("detail", "");
            json.key("children").beginArray().endArray();
        }
    }

    private static void serializeExprNode(JsonBuilder json,
                                          TypedAst.Expr expr,
                                          TypedAst.Expr rawExpr,
                                          String edgeLabel,
                                          boolean withDiff,
                                          int[] idGen) {
        json.field("id", "n" + (idGen[0]++));
        json.field("edgeLabel", edgeLabel == null ? "" : edgeLabel);
        String simple = "TypedAst." + expr.getClass().getSimpleName();
        json.field("kind", simple);
        boolean isLit = expr instanceof TypedAst.CharLiteral || expr instanceof TypedAst.IntLiteral
                || expr instanceof TypedAst.FloatLiteral
                || expr instanceof TypedAst.DoubleLiteral
                || expr instanceof TypedAst.BoolLiteral
                || expr instanceof TypedAst.StringLiteral;
        json.field("category", isLit ? "LITERAL" : "EXPR");
        json.field("type", expr.getType().toString());
        writeSpanFields(json, expr.getSourceSpan());

        boolean folded = withDiff && rawExpr != null && !sameExprShape(expr, rawExpr);
        json.field("folded", folded);
        if (folded) {
            String rawSummary = summarizeExpr(rawExpr);
            String newSummary = summarizeExpr(expr);
            json.field("foldSummary", "⚡ Folded: " + rawSummary + " → " + newSummary);
            json.key("foldedFrom").beginObject();
            serializeExprNode(json, rawExpr, null, "original", false, idGen);
            json.endObject();
        }

        if (expr instanceof TypedAst.CharLiteral) {
            json.field("label", "'" + ((TypedAst.CharLiteral)expr).value + "'");
            json.key("children").beginArray().endArray();
        } else if (expr instanceof TypedAst.IntLiteral) {
            TypedAst.IntLiteral lit = (TypedAst.IntLiteral) expr;
            json.field("label", lit.getType().getKind() == TypedAst.Type.Kind.ENUM
                    ? lit.getRawValue() : String.valueOf(lit.getValue()));
            json.field("detail", "raw: " + lit.getRawValue() + " | effect: PURE");
            json.key("children").beginArray().endArray();
        } else if (expr instanceof TypedAst.FloatLiteral) {
            TypedAst.FloatLiteral lit = (TypedAst.FloatLiteral) expr;
            json.field("label", String.valueOf(lit.getValue()) + "f");
            json.field("detail", "raw: \"" + lit.getRawValue() + "\" | doubleCtx: " + lit.getDoubleValue());
            json.key("children").beginArray().endArray();
        } else if (expr instanceof TypedAst.DoubleLiteral) {
            TypedAst.DoubleLiteral lit = (TypedAst.DoubleLiteral) expr;
            json.field("label", String.valueOf(lit.getValue()) + "d");
            json.field("detail", "raw: \"" + lit.getRawValue() + "\" | effect: PURE");
            json.key("children").beginArray().endArray();
        } else if (expr instanceof TypedAst.BoolLiteral) {
            TypedAst.BoolLiteral lit = (TypedAst.BoolLiteral) expr;
            json.field("label", String.valueOf(lit.getValue()));
            json.field("detail", "effect: PURE");
            json.key("children").beginArray().endArray();
        } else if (expr instanceof TypedAst.StringLiteral) {
            TypedAst.StringLiteral lit = (TypedAst.StringLiteral) expr;
            json.field("label", "\"" + escapeDisplay(lit.getValue()) + "\"");
            json.field("detail", "effect: PURE");
            json.key("children").beginArray().endArray();
        } else if (expr instanceof TypedAst.Id) {
            TypedAst.Id id = (TypedAst.Id) expr;
            json.field("label", id.getName());
            json.field("detail", id.getSymbol().getKind() + " " + id.getType());
            json.key("children").beginArray().endArray();
        } else if (expr instanceof TypedAst.BinaryExpr) {
            TypedAst.BinaryExpr bin = (TypedAst.BinaryExpr) expr;
            String op = operatorSymbol(bin);
            json.field("label", op + " [" + bin.getType() + "]");
            boolean promoted = !bin.getLeft().getType().equals(bin.getRight().getType());
            json.field("detail", promoted
                    ? "promoted: " + bin.getLeft().getType() + " " + op + " " + bin.getRight().getType() + " → " + bin.getType()
                    : "operands: " + bin.getLeft().getType());
            TypedAst.BinaryExpr rawBin = (rawExpr instanceof TypedAst.BinaryExpr)
                    ? (TypedAst.BinaryExpr) rawExpr : null;
            json.key("children").beginArray();
            json.beginObject();
            serializeExprNode(json, bin.getLeft(), rawBin != null ? rawBin.getLeft() : null, "left", withDiff, idGen);
            json.endObject();
            json.beginObject();
            serializeExprNode(json, bin.getRight(), rawBin != null ? rawBin.getRight() : null, "right", withDiff, idGen);
            json.endObject();
            json.endArray();
        } else if (expr instanceof TypedAst.UnaryMinus) {
            TypedAst.UnaryMinus um = (TypedAst.UnaryMinus) expr;
            json.field("label", "- (UnaryMinus)");
            json.field("detail", "IEEE-754 NEG (" + um.getType() + ")");
            TypedAst.Expr rawInner = (rawExpr instanceof TypedAst.UnaryMinus)
                    ? ((TypedAst.UnaryMinus) rawExpr).getExpression() : null;
            json.key("children").beginArray();
            json.beginObject();
            serializeExprNode(json, um.getExpression(), rawInner, "operand", withDiff, idGen);
            json.endObject();
            json.endArray();
        } else if (expr instanceof TypedAst.Not) {
            TypedAst.Not nt = (TypedAst.Not) expr;
            json.field("label", "! (Not)");
            json.field("detail", "boolean negation");
            TypedAst.Expr rawInner = (rawExpr instanceof TypedAst.Not)
                    ? ((TypedAst.Not) rawExpr).getExpression() : null;
            json.key("children").beginArray();
            json.beginObject();
            serializeExprNode(json, nt.getExpression(), rawInner, "operand", withDiff, idGen);
            json.endObject();
            json.endArray();
        } else if (expr instanceof TypedAst.Call) {
            TypedAst.Call call = (TypedAst.Call) expr;
            json.field("label", call.getMethod().getName() + "(...)");
            json.field("detail", "effect: HAS_SIDE_EFFECT | ret: " + call.getType());
            List<TypedAst.Expr> rawArgs = (rawExpr instanceof TypedAst.Call)
                    ? ((TypedAst.Call) rawExpr).getArguments() : Collections.<TypedAst.Expr>emptyList();
            json.key("children").beginArray();
            for (int i = 0; i < call.getArguments().size(); i++) {
                json.beginObject();
                serializeExprNode(json, call.getArguments().get(i),
                        i < rawArgs.size() ? rawArgs.get(i) : null, "arg[" + i + "]", withDiff, idGen);
                json.endObject();
            }
            json.endArray();
        } else if (expr instanceof TypedAst.ArrayAccess) {
            TypedAst.ArrayAccess aa = (TypedAst.ArrayAccess) expr;
            json.field("label", aa.getArray().getName() + "[...]");
            json.field("detail", "effect: MAY_TRAP | elem: " + aa.getType());
            TypedAst.Expr rawIdx = (rawExpr instanceof TypedAst.ArrayAccess)
                    ? ((TypedAst.ArrayAccess) rawExpr).getIndex() : null;
            json.key("children").beginArray();
            json.beginObject();
            serializeExprNode(json, aa.getIndex(), rawIdx, "index", withDiff, idGen);
            json.endObject();
            json.endArray();
        } else if (expr instanceof TypedAst.ArrayLength) {
            TypedAst.ArrayLength al = (TypedAst.ArrayLength) expr;
            json.field("label", al.getArray().getName() + ".length");
            json.field("detail", "array length (int)");
            json.key("children").beginArray().endArray();
        } else {
            json.field("label", expr.getClass().getSimpleName());
            json.field("detail", "");
            json.key("children").beginArray().endArray();
        }
    }

    private static boolean sameExprShape(TypedAst.Expr a, TypedAst.Expr b) {
        if (a == null || b == null) return a == b;
        if (!a.getClass().equals(b.getClass())) return false;
        if (a instanceof TypedAst.CharLiteral) return ((TypedAst.CharLiteral)a).value == ((TypedAst.CharLiteral)b).value;
        if (a instanceof TypedAst.IntLiteral) {
            return ((TypedAst.IntLiteral) a).getValue() == ((TypedAst.IntLiteral) b).getValue();
        }
        if (a instanceof TypedAst.BoolLiteral) {
            return ((TypedAst.BoolLiteral) a).getValue() == ((TypedAst.BoolLiteral) b).getValue();
        }
        if (a instanceof TypedAst.FloatLiteral) {
            return Float.compare(((TypedAst.FloatLiteral) a).getValue(),
                    ((TypedAst.FloatLiteral) b).getValue()) == 0;
        }
        if (a instanceof TypedAst.DoubleLiteral) {
            return Double.compare(((TypedAst.DoubleLiteral) a).getValue(),
                    ((TypedAst.DoubleLiteral) b).getValue()) == 0;
        }
        return true;
    }

    private static String summarizeExpr(TypedAst.Expr e) {
        if (e == null) return "";
        if (e instanceof TypedAst.CharLiteral) return "'" + ((TypedAst.CharLiteral)e).value + "'";
        if (e instanceof TypedAst.IntLiteral) return String.valueOf(((TypedAst.IntLiteral) e).getValue());
        if (e instanceof TypedAst.FloatLiteral) return ((TypedAst.FloatLiteral) e).getValue() + "f";
        if (e instanceof TypedAst.DoubleLiteral) return ((TypedAst.DoubleLiteral) e).getValue() + "d";
        if (e instanceof TypedAst.BoolLiteral) return String.valueOf(((TypedAst.BoolLiteral) e).getValue());
        if (e instanceof TypedAst.Id) return ((TypedAst.Id) e).getName();
        if (e instanceof TypedAst.UnaryMinus) return "-" + summarizeExpr(((TypedAst.UnaryMinus) e).getExpression());
        if (e instanceof TypedAst.Not) return "!" + summarizeExpr(((TypedAst.Not) e).getExpression());
        if (e instanceof TypedAst.BinaryExpr) {
            TypedAst.BinaryExpr b = (TypedAst.BinaryExpr) e;
            return "(" + summarizeExpr(b.getLeft()) + " " + operatorSymbol(b) + " " + summarizeExpr(b.getRight()) + ")";
        }
        if (e instanceof TypedAst.Call) {
            return ((TypedAst.Call) e).getMethod().getName() + "(...)";
        }
        return e.getClass().getSimpleName();
    }

    private static String operatorSymbol(TypedAst.BinaryExpr bin) {
        if (bin instanceof TypedAst.Add) return "+";
        if (bin instanceof TypedAst.Sub) return "-";
        if (bin instanceof TypedAst.Mul) return "*";
        if (bin instanceof TypedAst.Div) return "/";
        if (bin instanceof TypedAst.Mod) return "%";
        if (bin instanceof TypedAst.And) return "&&";
        if (bin instanceof TypedAst.Or) return "||";
        if (bin instanceof TypedAst.GT) return ">";
        if (bin instanceof TypedAst.LT) return "<";
        if (bin instanceof TypedAst.GTE) return ">=";
        if (bin instanceof TypedAst.LTE) return "<=";
        if (bin instanceof TypedAst.EQ) return "==";
        if (bin instanceof TypedAst.NEQ) return "!=";
        return "?";
    }

    // =========================================================================
    // LemonIR & CFG Serializer
    // =========================================================================

    private static void serializeIrAndCfg(JsonBuilder json, String key, IrProgram irProgram) {
        json.key(key).beginArray();
        for (IrFunction func : irProgram.getFunctions()) {
            json.beginObject();
            json.field("name", func.getName());
            json.field("returnType", func.getReturnType().name());
            json.field("vregCount", func.getUsedVRegCount());
            IrDependencies dependencies = new IrDependencies(func);

            json.key("blocks").beginArray();
            for (IrBlock block : func.getBlocks()) {
                json.beginObject();
                json.field("label", block.getLabel());
                json.key("instructions").beginArray();
                for (IrInstruction instr : block.getInstructions()) {
                    json.beginObject();
                    dependencies.write(json, instr);
                    json.field("opcode", instr.getOpcode().name());
                    json.field("text", instr.toString());
                    writeSpanFields(json, instr.getSourceSpan());
                    json.endObject();
                }
                json.endArray();
                json.endObject();
            }
            json.endArray();

            json.key("edges").beginArray();
            for (IrBlock block : func.getBlocks()) {
                boolean conditional = false;
                for (IrInstruction instr : block.getInstructions()) {
                    IrOpcode op = instr.getOpcode();
                    if (op != IrOpcode.JMP && op != IrOpcode.BR_TRUE && op != IrOpcode.BR_FALSE) {
                        continue;
                    }
                    String edgeKind = op == IrOpcode.JMP
                            ? (conditional ? "false" : "next")
                            : op == IrOpcode.BR_TRUE ? "true" : "false";
                    json.beginObject();
                    json.field("from", block.getLabel());
                    json.field("to", instr.getLabelTarget());
                    json.field("kind", edgeKind);
                    json.endObject();
                    conditional = op != IrOpcode.JMP;
                }
            }
            json.endArray();

            json.endObject();
        }
        json.endArray();
    }

    // =========================================================================
    // JVM Jasmin Backend Serializer
    // =========================================================================

    private static void writeLineMap(JsonBuilder json, String name, Map<Integer,SourceSpan> lines) {
        json.key(name).beginArray();
        for (Map.Entry<Integer,SourceSpan> entry : lines.entrySet()) {
            json.beginObject().field("row", entry.getKey());
            writeSpanFields(json, entry.getValue());
            json.endObject();
        }
        json.endArray();
    }

    private static void serializeJvmBackend(JsonBuilder json, IrProgram irProgram) {
        site.ilemon.codegen.ast.Ast.Program.ProgramSingle jvmProgram =
                new IrToJvmTranslator(irProgram).translate();

        json.key("jvmMethods").beginArray();
        for (site.ilemon.codegen.ast.Ast.Method.MethodSingle m : jvmProgram.mainClass.methods) {
            int maxStack = ByteCodeGenerator.calculateMaxStack(m.stms);
            int maxLocals = ByteCodeGenerator.calculateMaxLocals(m);
            json.beginObject();
            json.field("name", m.id);
            json.field("maxStack", maxStack);
            json.field("maxLocals", maxLocals);
            json.field("instructionCount", m.stms == null ? 0 : m.stms.size());
            json.endObject();
        }
        json.endArray();

        String jasminText = "";
        try {
            File tempDir = Files.createTempDirectory("lemonc_studio_il").toFile();
            try {
                ByteCodeGenerator generator = new ByteCodeGenerator(tempDir);
                generator.visit(jvmProgram);
                writeLineMap(json, "jvmLines", generator.getSourceLines());
                File ilFile = generator.getOutputFile();
                if (ilFile != null && ilFile.isFile()) {
                    jasminText = new String(Files.readAllBytes(ilFile.toPath()), StandardCharsets.UTF_8);
                    ilFile.delete();
                }
            } finally {
                // The JVM backend may also have installed helper classes for input and arrays.
                try (java.util.stream.Stream<java.nio.file.Path> files = Files.walk(tempDir.toPath())) {
                    files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
                }
            }
        } catch (IOException ignored) {
        }
        json.field("jasminText", jasminText);
    }

    // =========================================================================
    // LemonVM Time-Travel Execution Tracer
    // =========================================================================

    private static String displayName(String id) {
        String[] parts = id.split("\\$", -1);
        return parts.length==3 ? parts[0]+"."+parts[2] : id;
    }

    private static final class SlotMeta {
        final String label;
        final String role;

        SlotMeta(String label, String role) {
            this.label = label;
            this.role = role;
        }
    }

    /**
     * Maps each function's relative stack offset to its source parameter/local variable name
     * or temporary vreg name, following {@link IrToVmTranslator} and {@link AstToIrTranslator}.
     */
    private static Map<String, Map<Integer, SlotMeta>> buildFunctionSlotMetadata(
            TypedAst.Program typedProgram, IrProgram irProgram) {
        Map<String, TypedAst.Method> methodsByName = new HashMap<String, TypedAst.Method>();
        for (TypedAst.Method m : typedProgram.getMethods()) {
            methodsByName.put(m.getName(), m);
        }

        Map<String, Map<Integer, SlotMeta>> result = new HashMap<String, Map<Integer, SlotMeta>>();
        for (IrFunction irFunc : irProgram.getFunctions()) {
            Map<Integer, SlotMeta> slotMap = new HashMap<Integer, SlotMeta>();
            TypedAst.Method tm = methodsByName.get(irFunc.getName());
            int paramCount = irFunc.getParameters().size();
            int totalVRegs = irFunc.getUsedVRegCount();
            int localDataSize = Math.max(0, totalVRegs - paramCount);
            int declaredLocalCount = tm != null ? tm.getLocals().size() : 0;

            slotMap.put(0, new SlotMeta("FrameMarker", "MARKER"));
            slotMap.put(-(localDataSize + 1), new SlotMeta("ReturnAddr", "RET_ADDR"));

            for (int vregId = 0; vregId < totalVRegs; vregId++) {
                if (vregId < paramCount) {
                    int relOffset = -(localDataSize + 1 + paramCount - vregId);
                    String pName = (tm != null && vregId < tm.getFormals().size())
                            ? tm.getFormals().get(vregId).getName() : ("p" + vregId);
                    slotMap.put(relOffset, new SlotMeta("param " + displayName(pName) + " (v" + vregId + ")", "PARAM"));
                } else {
                    int localId = vregId - paramCount;
                    int relOffset = -(localDataSize - localId);
                    if (tm != null && localId < declaredLocalCount) {
                        String lName = tm.getLocals().get(localId).getName();
                        slotMap.put(relOffset, new SlotMeta("local " + displayName(lName) + " (v" + vregId + ")", "LOCAL"));
                    } else {
                        slotMap.put(relOffset, new SlotMeta("temp v" + vregId, "TEMP"));
                    }
                }
            }
            result.put(irFunc.getName(), slotMap);
        }
        return result;
    }

    private static void serializeVmInstructions(JsonBuilder json, Script script) {
        Instruction[] stream = script.getInstrStream();
        Map<Integer, String> entryNames = new HashMap<Integer, String>();
        for (int i = 0; i < script.getFuncCount(); i++) {
            VmFunction f = script.getFunc(i);
            entryNames.put(f.getEntryPoint(), f.getName());
        }

        String currentFunc = "main";
        json.key("vmInstructions").beginArray();
        for (int pc = 0; pc < stream.length; pc++) {
            if (entryNames.containsKey(pc)) {
                currentFunc = entryNames.get(pc);
            }
            Instruction ins = stream[pc];
            json.beginObject();
            json.field("pc", pc);
            json.field("function", currentFunc);
            json.field("block", ins.getBlockLabel());
            json.field("mnemonic", ins.getOpcode().getMnemonic());
            json.field("text", ins.toString());
            writeSpanFields(json, ins.getSourceSpan());
            json.endObject();
        }
        json.endArray();
    }

    /** Synchronous stops occur before dispatch. Only a resume command releases the VM. */
    public interface DebugPrompt extends site.ilemon.runtime.LemonInput.Prompt {
        boolean shouldStop(int step, int pc, int line, int fp);
        void suspended(String snapshot, String instructions);
    }

    private static void traceVmExecution(JsonBuilder json,
                                         Script script,
                                         Map<String, Map<Integer, SlotMeta>> funcSlotMeta,
                                         String className, String sourceText, int maxSteps,
                                         List<StudioDiagnostic> diagnostics, String input, site.ilemon.runtime.LemonInput.Prompt prompt,
                                         java.util.function.Consumer<String> outputListener, boolean finishExecution) {
        StringBuilder transcript = new StringBuilder(input);
        site.ilemon.runtime.LemonInput.Prompt record = prompt == null ? null : new site.ilemon.runtime.LemonInput.Prompt() {
            public String read(int line, int ordinal) { return read(line, ordinal, "readInt"); }
            public String read(int line, int ordinal, String kind) {
                String value = prompt.read(line, ordinal, kind);
                if (value != null) {
                    if (transcript.length() > 0 && transcript.charAt(transcript.length()-1) != '\n') transcript.append('\n');
                    transcript.append(value).append('\n');
                }
                return value;
            }
        };
        LemonVm vm = new LemonVm(script, new java.io.ByteArrayInputStream(input.getBytes(java.nio.charset.StandardCharsets.UTF_8)), record);
        vm.setInstructionLimit(finishExecution ? LemonVm.DEFAULT_INSTRUCTION_LIMIT : maxSteps);
        vm.setOutputListener(outputListener);
        // Studio can read its own unsaved buffer, never arbitrary host files.
        vm.setTextReader(path -> {
            if (!path.equals(className + ".lemon"))
                throw new IllegalArgumentException("Studio only exposes " + className + ".lemon");
            return sourceText;
        });

        Map<Integer, Integer> lineHits = new TreeMap<Integer, Integer>();
        // Reuse the exact compilation data on the first live stop, without compiling or executing twice.
        int compiledEnd = json.length();
        json.key("vmTrace").beginObject();

        json.key("steps").beginArray();

        DebugPrompt debug = prompt instanceof DebugPrompt ? (DebugPrompt) prompt : null;
        boolean sentInstructions = false;
        int[] entries = new int[script.getInstrStream().length];
        // Every emitted control transfer has a fixed basic block destination.
        int[] edgeHits = new int[entries.length], destinations = new int[entries.length];
        int stepIndex = 0;
        String runtimeError = null;
        boolean completed = false;

        try {
            vm.initForStepping();
            // Record Step 0 (Initial state at main entry)
            writeVmSnapshot(json, vm, funcSlotMeta, stepIndex, "Entry: void main()", false);

            while (script.isRunning() && (stepIndex < maxSteps || finishExecution)) {
                int pcBefore = script.getPc();
                Instruction currentInstr = script.getCurrentInstr();
                SourceSpan span = currentInstr.getSourceSpan();
                int sourceLine = span != null && span.isKnown() ? span.getStartLine() : 0;
                if (debug != null && debug.shouldStop(stepIndex, pcBefore, sourceLine, script.getStack().getFrameIndex())) {
                    JsonBuilder frame = new JsonBuilder();
                    writeVmSnapshot(frame, vm, funcSlotMeta, stepIndex, "断点或单步 · PC=" + pcBefore, true);
                    debug.suspended(frame.toString(), sentInstructions ? "{}" : json.closedObjectPrefix(compiledEnd));
                    sentInstructions = true;
                }
                if (currentInstr.isBlockEntry()) entries[pcBefore]++;
                String executedDesc = stepIndex < maxSteps ? String.format("PC=%04d %s", pcBefore, currentInstr.toString()) : "";
                vm.step();
                if (script.isRunning() && script.getCurrentInstr().isBlockEntry()
                        && currentInstr.getOpcode()!=site.ilemon.vm.Opcode.CALL
                        && currentInstr.getOpcode()!=site.ilemon.vm.Opcode.RET
                        && currentInstr.getFunctionName().equals(script.getCurrentInstr().getFunctionName())) {
                    edgeHits[pcBefore]++;
                    destinations[pcBefore] = script.getPc();
                }
                if (stepIndex >= maxSteps) { stepIndex++; continue; }
                if (sourceLine > 0) lineHits.merge(sourceLine,1,Integer::sum);
                if (currentInstr.getOpcode().name().startsWith("READ_")) executedDesc += " · " + vm.lastRead();
                stepIndex++;
                writeVmSnapshot(json, vm, funcSlotMeta, stepIndex, executedDesc, false);
            }
            completed = !script.isRunning();
        } catch (VmException e) {
            runtimeError = e.getDiagnostic();
            int errLine = 1;
            int errCol = 1;
            if (script.getInstrStream() != null
                    && script.getPc() >= 0
                    && script.getPc() < script.getInstrStream().length) {
                SourceSpan span = script.getInstrStream()[script.getPc()].getSourceSpan();
                if (span != null && span.isKnown()) {
                    errLine = span.getStartLine();
                    errCol = span.getStartColumn();
                }
            }
            diagnostics.add(new StudioDiagnostic("RUNTIME", errLine, errCol, errLine, errCol + 1, runtimeError));
        }

        // Preserve the faulting PC even when the contiguous replay buffer is full.
        if (runtimeError != null && stepIndex > maxSteps)
            writeVmSnapshot(json, vm, funcSlotMeta, stepIndex, runtimeError, true);
        json.endArray(); // end steps
        json.key("flowCounts").beginArray();
        for (int pc=0; pc<entries.length; pc++) {
            Instruction ins = script.getInstrStream()[pc];
            if (entries[pc]>0) json.beginObject().field("function",ins.getFunctionName())
                    .field("from",ins.getBlockLabel()).field("count",entries[pc]).endObject();
            if (edgeHits[pc]>0) json.beginObject().field("function",ins.getFunctionName())
                    .field("from",ins.getBlockLabel()).field("to",script.getInstrStream()[destinations[pc]].getBlockLabel())
                    .field("count",edgeHits[pc]).endObject();
        }
        json.endArray();
        json.field("input", transcript.toString());
        json.field("completed", completed);
        json.field("stepCount", Math.min(stepIndex, maxSteps));
        json.field("executedSteps", stepIndex);
        json.field("traceTruncated", vm.getInstructionCount() > Math.min(stepIndex, maxSteps));
        json.field("output", vm.getOutput());
        if (runtimeError != null) {
            json.field("runtimeError", runtimeError);
        } else {
            json.key("runtimeError").nullValue();
        }

        json.key("lineHits").beginObject();
        for (Map.Entry<Integer, Integer> entry : lineHits.entrySet()) {
            json.field(String.valueOf(entry.getKey()), entry.getValue());
        }
        json.endObject();

        json.endObject(); // end vmTrace
    }

    private static void writeVmSnapshot(JsonBuilder json,
                                        LemonVm vm,
                                        Map<String, Map<Integer, SlotMeta>> funcSlotMeta,
                                        int stepIndex,
                                        String eventDesc, boolean standalone) {
        Script script = vm.getScript();
        RuntimeStack stack = script.getStack();
        int pc = script.getPc();
        int fp = stack.getFrameIndex();
        int sp = stack.getTopIndex();
        Instruction nextInstr = (script.isRunning() && pc >= 0 && pc < script.getInstrStream().length)
                ? script.getInstrStream()[pc] : null;
        SourceSpan nextSpan = nextInstr != null ? nextInstr.getSourceSpan() : SourceSpan.UNKNOWN;

        json.beginObject();
        json.field("step", stepIndex);
        json.field("running", script.isRunning());
        json.field("event", eventDesc);
        json.field("pc", pc);
        json.field("fp", fp);
        json.field("sp", sp);
        json.field("nextInstruction", nextInstr != null ? nextInstr.toString() : "HALT");
        writeSpanFields(json, nextSpan);

        // _RetVal register
        Value retVal = script.getRetVal();
        json.key("retVal").beginObject();
        json.field("type", retVal.type.name());
        json.field("value", formatRuntimeValue(retVal));
        json.endObject();

        json.field("stdout", vm.getOutput());

        // Reconstruct Call Stack Frames by walking FrameMarker chain from current FP down to 0
        List<FrameWindow> frames = reconstructFrames(script, stack);
        Map<Integer, FrameWindow> slotToFrame = new HashMap<Integer, FrameWindow>();
        for (FrameWindow fw : frames) {
            for (int idx = fw.lowSlot; idx <= fw.highSlot; idx++) {
                slotToFrame.put(idx, fw);
            }
        }

        json.key("frames").beginArray();
        for (FrameWindow fw : frames) {
            json.beginObject();
            json.field("funcName", fw.funcName);
            json.field("callStep", stack.getValue(fw.frameIndex).callStep);
            json.field("frameIndex", fw.frameIndex);
            json.field("oldFrameIndex", fw.oldFrameIndex);
            json.field("lowSlot", fw.lowSlot);
            json.field("highSlot", fw.highSlot);
            json.endObject();
        }
        json.endArray();

        // Physical stack slots [0 .. sp-1]
        json.key("stack").beginArray();
        int maxSlotsToSerialize = Math.min(sp, 96);
        for (int absIdx = 0; absIdx < maxSlotsToSerialize; absIdx++) {
            Value v = stack.getValue(absIdx);
            FrameWindow owner = slotToFrame.get(absIdx);
            int relOffset = owner != null ? (absIdx - owner.frameIndex) : (absIdx - fp);
            SlotMeta meta = null;
            if (owner != null && funcSlotMeta.containsKey(owner.funcName)) {
                meta = funcSlotMeta.get(owner.funcName).get(relOffset);
            }
            json.beginObject();
            json.field("absIndex", absIdx);
            json.field("relOffset", relOffset);
            json.field("frameFunc", owner != null ? owner.funcName : "push_arg");
            json.field("frameFp", owner != null ? owner.frameIndex : fp);
            json.field("label", meta != null ? meta.label : (relOffset > 0 ? "pushed arg" : "slot"));
            json.field("role", meta != null ? meta.role : "STACK");
            json.field("type", v.type.name());
            json.field("value", formatRuntimeValue(v));
            if (v.type == Value.Type.ARRAY_REF) {
                json.field("arrayRef", v.arrayRef);
            } else {
                json.key("arrayRef").nullValue();
            }
            json.endObject();
        }
        json.endArray();

        // Heap arrays
        json.key("heap").beginArray();
        Map<Integer, VmArray> arraysView = new TreeMap<Integer, VmArray>(script.getHeap().getArraysView());
        for (Map.Entry<Integer, VmArray> entry : arraysView.entrySet()) {
            int ref = entry.getKey();
            VmArray arr = entry.getValue();
            json.beginObject();
            json.field("ref", ref);
            json.field("elementType", arr.getElementType().name());
            json.field("length", arr.getLength());
            // Beyond the 64-element preview, a contiguous trace only needs write deltas.
            // A live stop may skip millions of writes, so send an independent bounded page set.
            if (standalone && arr.getLength() > 64) {
                json.key("tail").beginArray();
                for (int i = 64; i < Math.min(arr.getLength(), 16384); ++i)
                    json.value(formatRuntimeValue(arr.get(i)));
                json.endArray();
            }
            if (vm.getAccessIndex() >= 0 && vm.getAccessRef() == ref) {
                json.field("access", vm.getAccessIndex());
                json.field("write", vm.isAccessWrite());
                json.field("accessValue", formatRuntimeValue(arr.get(vm.getAccessIndex())));
            }
            json.key("elements").beginArray();
            int limit = Math.min(arr.getLength(), 64);
            for (int i = 0; i < limit; i++) {
                Value elem = arr.get(i);
                json.beginObject();
                json.field("index", i);
                json.field("type", elem.type.name());
                json.field("value", formatRuntimeValue(elem));
                json.endObject();
            }
            json.endArray();
            json.endObject();
        }
        json.endArray();

        json.endObject();
    }

    private static final class FrameWindow {
        final String funcName;
        final int frameIndex;
        final int oldFrameIndex;
        final int lowSlot;
        final int highSlot;

        FrameWindow(String funcName, int frameIndex, int oldFrameIndex, int lowSlot, int highSlot) {
            this.funcName = funcName;
            this.frameIndex = frameIndex;
            this.oldFrameIndex = oldFrameIndex;
            this.lowSlot = lowSlot;
            this.highSlot = highSlot;
        }
    }

    private static List<FrameWindow> reconstructFrames(Script script, RuntimeStack stack) {
        List<FrameWindow> frames = new ArrayList<FrameWindow>();
        int sp = stack.getTopIndex();
        int cursorFp = stack.getFrameIndex();
        int safety = 0;
        while (cursorFp >= 0 && cursorFp < sp && safety++ < 64) {
            Value marker = stack.getValue(cursorFp);
            if (marker.type != Value.Type.STACK_FRAME_MARKER) {
                break;
            }
            VmFunction fn = script.getFunc(marker.funcIndex);
            int low = Math.max(0, cursorFp - fn.getLocalDataSize() - 1 - fn.getParamCount());
            frames.add(new FrameWindow(fn.getName(), cursorFp, marker.oldFrameIndex, low, cursorFp));
            if (marker.oldFrameIndex == cursorFp || low == 0) {
                break;
            }
            cursorFp = marker.oldFrameIndex;
        }
        Collections.reverse(frames);
        return frames;
    }

    private static String formatRuntimeValue(Value v) {
        if (v == null) return "null";
        switch (v.type) {
            case NULL:
                return "<uninit>";
            case INT:
                return String.valueOf(v.intValue);
            case FLOAT:
                return v.floatValue + "f";
            case DOUBLE:
                return v.doubleValue + "d";
            case BOOL:
                return String.valueOf(v.boolValue);
            case STRING:
                // Do not serialize an entire source buffer for every slot in every step.
                String text = v.stringValue;
                if (text.length() <= 256) return "\"" + escapeDisplay(text) + "\"";
                int end = Character.isHighSurrogate(text.charAt(255)) ? 255 : 256;
                return "\"" + escapeDisplay(text.substring(0, end)) + "…\" (length=" + text.length() + ")";
            case ARRAY_REF:
                return "@Heap#" + v.arrayRef;
            case INSTR_INDEX:
                return v.instrIndex < 0 ? "HALT(-1)" : ("PC:" + String.format("%04d", v.instrIndex));
            case FUNC_INDEX:
                return "Func#" + v.funcIndex;
            case STACK_FRAME_MARKER:
                return "FP_Mark(fn=" + v.funcIndex + ", prevFP=" + v.oldFrameIndex + ")";
            default:
                return v.toString();
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private static void writeSpanFields(JsonBuilder json, SourceSpan span) {
        SourceSpan s = span == null ? SourceSpan.UNKNOWN : span;
        json.field("startLine", s.getStartLine());
        json.field("startColumn", s.getStartColumn());
        json.field("endLine", s.getEndLine());
        json.field("endColumn", s.getEndColumn());
    }

    private static String classifyBackpatchEvent(String event) {
        if (event.contains(": makelist ")) return "MAKELIST";
        if (event.contains(": merge ")) return "MERGE";
        if (event.contains(": backpatch ")) return "BACKPATCH";
        if (event.contains(": complete ")) return "COMPLETE";
        return "EMPTY";
    }

    private static StudioDiagnostic parseLexDiagnostic(String raw) {
        String firstLine = stripFirstLineMessage(raw);
        Pattern p = Pattern.compile("line\\s+(\\d+),\\s+column\\s+(\\d+):\\s*(.*)");
        Matcher m = p.matcher(firstLine);
        if (m.find()) {
            int line = Integer.parseInt(m.group(1));
            int col = Integer.parseInt(m.group(2));
            return new StudioDiagnostic("LEXER", line, col, line, col + 1, firstLine);
        }
        return new StudioDiagnostic("LEXER", 1, 1, 1, 2, firstLine);
    }

    private static String stripFirstLineMessage(String msg) {
        if (msg == null) return "";
        int nl = msg.indexOf('\n');
        int cr = msg.indexOf('\r');
        int cut = -1;
        if (nl >= 0 && cr >= 0) cut = Math.min(nl, cr);
        else if (nl >= 0) cut = nl;
        else if (cr >= 0) cut = cr;
        return cut >= 0 ? msg.substring(0, cut).trim() : msg.trim();
    }

    private static String escapeDisplay(String s) {
        if (s == null) return "";
        return s.replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private static final class StudioDiagnostic {
        final String stage;
        final int startLine;
        final int startCol;
        final int endLine;
        final int endCol;
        final String message;

        StudioDiagnostic(String stage, int startLine, int startCol, int endLine, int endCol, String message) {
            this.stage = stage;
            this.startLine = startLine;
            this.startCol = startCol;
            this.endLine = endLine;
            this.endCol = endCol;
            this.message = message;
        }
    }
}
