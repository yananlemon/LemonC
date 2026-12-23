package site.ilemon.codegen;

import site.ilemon.codegen.ast.Ast;
import site.ilemon.ast.Ast.Type.TypeKind;

import java.io.IOException;
import site.ilemon.exception.CompilerException;

public class ByteCodeGenerator implements Visitor {

    public static final String DEFAULT_OUTPUT_DIR = "target/lemonc";

    private String currClassId;
    private boolean usesInput;

    private void installRuntime(Class<?> helper) {
        String runtime = helper.getName().replace('.', '/');
        java.nio.file.Path target = outputDir.toPath().resolve(runtime + ".class");
        try (java.io.InputStream bytes = helper.getResourceAsStream(helper.getSimpleName() + ".class")) {
            java.nio.file.Files.createDirectories(target.getParent());
            java.nio.file.Path staged = java.nio.file.Files.createTempFile(target.getParent(), "input-", ".tmp");
            try {
                java.nio.file.Files.copy(bytes, staged, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                java.nio.file.Files.move(staged, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally { java.nio.file.Files.deleteIfExists(staged); }
        } catch (IOException ex) { throw new CompilerException("Cannot install Lemon input runtime: " + ex.getMessage()); }
    }

    private void emitInputRuntime() {
        String runtime = "site/ilemon/runtime/LemonInput";
        installRuntime(site.ilemon.runtime.LemonInput.class);
        writeln(".field private static $input L" + runtime + ";");
        emitReader(runtime, "Int", "I", "ireturn");
        emitReader(runtime, "Double", "D", "dreturn");
        emitReader(runtime, "Line", "Ljava/lang/String;", "areturn");
        emitReader(runtime, "Char", "I", "ireturn");
    }

    private void emitReader(String runtime, String kind, String descriptor, String result) {
        writeln(".method private static $lemonRead" + kind + "(II)" + descriptor);
        writeln(".limit stack 3"); writeln(".limit locals 2");
        iwriteln("getstatic " + currClassId + "/$input L" + runtime + ";");
        iwriteln("iload 0"); iwriteln("iload 1");
        iwriteln("invokevirtual " + runtime + "/read" + kind + "(II)" + descriptor);
        iwriteln(result); writeln(".end method");
    }

    private java.io.BufferedWriter writer;

    private final java.io.File outputDir;

    private java.io.File outputFile;

    public ByteCodeGenerator() {
        this(new java.io.File(DEFAULT_OUTPUT_DIR));
    }

    public ByteCodeGenerator(java.io.File outputDir) {
        this.outputDir = outputDir;
    }

    public java.io.File getOutputDir() {
        return this.outputDir;
    }

    public java.io.File getOutputFile() {
        return this.outputFile;
    }

    public java.io.File getClassFile(String classId) {
        return new java.io.File(this.outputDir, classId + ".class");
    }

    private int outputLine = 1;
    private final java.util.Map<Integer,site.ilemon.source.SourceSpan> sourceLines = new java.util.LinkedHashMap<>();
    public java.util.Map<Integer,site.ilemon.source.SourceSpan> getSourceLines() {
        return java.util.Collections.unmodifiableMap(sourceLines);
    }

    private void emitMapped(Ast.Stmt.T stmt) {
        int first = outputLine;
        visit(stmt);
        if (stmt.origin.isKnown())
            for (int i=first; i<outputLine; i++) sourceLines.put(i, stmt.origin);
    }

    private void writeln(String s)
    {
        write(s + "\n");
    }

    private void write(String s)
    {
        try
        {
            this.writer.write(s);
            for (int i=0; i<s.length(); ++i) if (s.charAt(i)=='\n') ++outputLine;
        } catch (IOException e)
        {
            throw new CompilerException("IO Exception writing to file: " + e.getMessage());
        }
    }

    private void iwriteln(String s)
    {
        write("    " + s + "\n");
    }


    @Override
    public void visit(Ast.Program.ProgramSingle program) {
        this.visit(program.mainClass);
    }

    @Override
    public void visit(Ast.MainClass.MainClassSingle mainClassSingle) {
        sourceLines.clear(); outputLine = 1;
        this.currClassId = mainClassSingle.id;
        try {
            if (!this.outputDir.exists() && !this.outputDir.mkdirs()) {
                throw new IOException("Failed to create output directory: " + this.outputDir.getPath());
            }
            if (!this.outputDir.isDirectory()) {
                throw new IOException("Output path is not a directory: " + this.outputDir.getPath());
            }
            this.outputFile = new java.io.File(this.outputDir, mainClassSingle.id + ".il");
            this.writer = new java.io.BufferedWriter(new java.io.OutputStreamWriter(
                    new java.io.FileOutputStream(this.outputFile), "UTF-8"));
        } catch (Exception e)
        {
            throw new CompilerException("Failed to open output file for " + mainClassSingle.id + ": " + e.getMessage());
        }

        try
        {
            this.writeln("; This file is automatically generated by the compiler");
            this.writeln("; Do Not Modify!\n");

            this.writeln(".class public " + mainClassSingle.id);
            this.writeln(".super java/lang/Object");
            usesInput = false;
            boolean matrix = false, records = false, files = false;
            for (Ast.Method.MethodSingle method : mainClassSingle.methods)
                for (Ast.Stmt.T stmt : method.stms)
                    if (stmt instanceof Ast.Stmt.Newarray && ((Ast.Stmt.Newarray)stmt).elementType instanceof Ast.Type.Str)
                        records = true;
                    else if (stmt instanceof Ast.Stmt.Invokestatic) {
                        String name = ((Ast.Stmt.Invokestatic)stmt).name;
                        usesInput |= name.startsWith("$lemonRead");
                        files |= "$READ_TEXT".equals(name);
                        matrix |= name.startsWith("$MATRIX_") || "$ARR_INDEX".equals(name);
                    }
            if (files) installRuntime(site.ilemon.runtime.LemonFiles.class);
            if (records) installRuntime(site.ilemon.runtime.LemonRecords.class);
            if (matrix) installRuntime(site.ilemon.runtime.LemonMatrix.class);
            if (usesInput) emitInputRuntime();
            for( int i = 0; i < mainClassSingle.methods.size(); i++ ){
                this.visit(mainClassSingle.methods.get(i));
            }
        } finally {
            try
            {
                this.writer.close();
            } catch (IOException e)
            {
                throw new CompilerException("Failed to close output file: " + e.getMessage());
            }
        }
    }

    public static int calculateMaxStack(java.util.List<Ast.Stmt.T> stmts) {
        if (stmts == null || stmts.isEmpty()) {
            return 0;
        }

        java.util.Map<String, Integer> labels = new java.util.HashMap<String, Integer>();
        for (int i = 0; i < stmts.size(); i++) {
            Ast.Stmt.T stmt = stmts.get(i);
            if (stmt instanceof Ast.Stmt.LabelJ) {
                Ast.Stmt.LabelJ label = (Ast.Stmt.LabelJ) stmt;
                labels.put(label.label.toString(), i);
            }
        }

        int[] inHeights = new int[stmts.size()];
        java.util.Arrays.fill(inHeights, -1);
        java.util.ArrayDeque<Integer> worklist = new java.util.ArrayDeque<Integer>();
        inHeights[0] = 0;
        worklist.add(0);

        int max = 0;
        while (!worklist.isEmpty()) {
            int index = worklist.removeFirst();
            Ast.Stmt.T stmt = stmts.get(index);
            int current = inHeights[index];
            int localMax = current;
            int[] deltas = stackDeltas(stmt);

            for (int delta : deltas) {
                current += delta;
                if (current < 0) {
                    throw new CompilerException("Operand stack underflow after "
                            + stmt.getClass().getSimpleName() + " at IR index " + index);
                }
                if (current > localMax) {
                    localMax = current;
                }
            }
            if (localMax > max) {
                max = localMax;
            }

            for (Integer successor : successors(stmt, index, stmts.size(), labels)) {
                if (successor == null || successor < 0 || successor >= stmts.size()) {
                    continue;
                }
                int oldHeight = inHeights[successor];
                if (oldHeight == -1) {
                    inHeights[successor] = current;
                    worklist.add(successor);
                } else if (oldHeight != current) {
                    throw new CompilerException("Inconsistent operand stack height at IR index "
                            + successor + ": expected " + oldHeight + ", got " + current);
                }
            }
        }

        return max;
    }

    public static int calculateMaxLocals(Ast.Method.MethodSingle methodSingle) {
        if (methodSingle == null) {
            return 0;
        }

        int max = "main".equals(methodSingle.id) ? 1 : formalSlots(methodSingle.formals);
        if (methodSingle.stms != null) {
            for (Ast.Stmt.T stmt : methodSingle.stms) {
                int limit = localLimit(stmt);
                if (limit > max) {
                    max = limit;
                }
            }
        }
        return max;
    }

    private static java.util.List<Integer> successors(Ast.Stmt.T stmt, int index, int size,
                                                      java.util.Map<String, Integer> labels) {
        java.util.ArrayList<Integer> result = new java.util.ArrayList<Integer>(2);
        if (stmt instanceof Ast.Stmt.Goto) {
            result.add(labelIndex(((Ast.Stmt.Goto) stmt).l, labels));
            return result;
        }
        if (isReturn(stmt)) {
            return result;
        }
        if (isConditionalBranch(stmt)) {
            result.add(labelIndex(branchLabel(stmt), labels));
        }
        if (index + 1 < size) {
            result.add(index + 1);
        }
        return result;
    }

    private static Integer labelIndex(site.ilemon.codegen.ast.Label label,
                                      java.util.Map<String, Integer> labels) {
        Integer target = labels.get(label.toString());
        if (target == null) {
            throw new CompilerException("Missing label target: " + label);
        }
        return target;
    }

    private static boolean isConditionalBranch(Ast.Stmt.T stmt) {
        return stmt instanceof Ast.Stmt.Ifgt
                || stmt instanceof Ast.Stmt.Ificmplt
                || stmt instanceof Ast.Stmt.Ificmpgt
                || stmt instanceof Ast.Stmt.Ificmpge
                || stmt instanceof Ast.Stmt.Ificmple
                || stmt instanceof Ast.Stmt.Ificmpeq
                || stmt instanceof Ast.Stmt.Ificmpne;
    }

    private static site.ilemon.codegen.ast.Label branchLabel(Ast.Stmt.T stmt) {
        if (stmt instanceof Ast.Stmt.Ifgt) return ((Ast.Stmt.Ifgt) stmt).l;
        if (stmt instanceof Ast.Stmt.Ificmplt) return ((Ast.Stmt.Ificmplt) stmt).l;
        if (stmt instanceof Ast.Stmt.Ificmpgt) return ((Ast.Stmt.Ificmpgt) stmt).l;
        if (stmt instanceof Ast.Stmt.Ificmpge) return ((Ast.Stmt.Ificmpge) stmt).l;
        if (stmt instanceof Ast.Stmt.Ificmple) return ((Ast.Stmt.Ificmple) stmt).l;
        if (stmt instanceof Ast.Stmt.Ificmpeq) return ((Ast.Stmt.Ificmpeq) stmt).l;
        if (stmt instanceof Ast.Stmt.Ificmpne) return ((Ast.Stmt.Ificmpne) stmt).l;
        throw new CompilerException("Internal error: not a conditional branch "
                + stmt.getClass().getSimpleName());
    }

    private static boolean isReturn(Ast.Stmt.T stmt) {
        return stmt instanceof Ast.Stmt.Vreturn
                || stmt instanceof Ast.Stmt.Ireturn
                || stmt instanceof Ast.Stmt.Freturn
                || stmt instanceof Ast.Stmt.Dreturn
                || stmt instanceof Ast.Stmt.Areturn;
    }

    private static int[] stackDeltas(Ast.Stmt.T stmt) {
        if (stmt instanceof Ast.Stmt.LabelJ || stmt instanceof Ast.Stmt.Goto) return deltas();
        if (stmt instanceof Ast.Stmt.Ldc) return deltas(valueSlots(((Ast.Stmt.Ldc) stmt).i));
        if (stmt instanceof Ast.Stmt.Iload || stmt instanceof Ast.Stmt.Fload
                || stmt instanceof Ast.Stmt.Aload) return deltas(1);
        if (stmt instanceof Ast.Stmt.Dload) return deltas(2);
        if (stmt instanceof Ast.Stmt.Istore || stmt instanceof Ast.Stmt.Fstore
                || stmt instanceof Ast.Stmt.Astore) return deltas(-1);
        if (stmt instanceof Ast.Stmt.Dstore) return deltas(-2);

        if (stmt instanceof Ast.Stmt.Iadd || stmt instanceof Ast.Stmt.Isub
                || stmt instanceof Ast.Stmt.Imul || stmt instanceof Ast.Stmt.Idiv
                || stmt instanceof Ast.Stmt.Irem
                || stmt instanceof Ast.Stmt.Fadd || stmt instanceof Ast.Stmt.Fsub
                || stmt instanceof Ast.Stmt.Fmul || stmt instanceof Ast.Stmt.Fdiv
                || stmt instanceof Ast.Stmt.Fcmpl || stmt instanceof Ast.Stmt.Fcmpg) return deltas(-2, 1);
        if (stmt instanceof Ast.Stmt.Dadd || stmt instanceof Ast.Stmt.Dsub
                || stmt instanceof Ast.Stmt.Dmul || stmt instanceof Ast.Stmt.Ddiv) return deltas(-4, 2);
        if (stmt instanceof Ast.Stmt.Dcmpl || stmt instanceof Ast.Stmt.Dcmpg) return deltas(-4, 1);
        // 取负是原地操作：消耗与产生的槽位数相同，栈深度不变。
        if (stmt instanceof Ast.Stmt.Ineg || stmt instanceof Ast.Stmt.Fneg
                || stmt instanceof Ast.Stmt.Dneg) return deltas();
        if (stmt instanceof Ast.Stmt.F2d) return deltas(-1, 2);
        if (stmt instanceof Ast.Stmt.I2f) return deltas();
        if (stmt instanceof Ast.Stmt.I2d) return deltas(-1, 2);

        if (stmt instanceof Ast.Stmt.Ifgt) return deltas(-1);
        if (stmt instanceof Ast.Stmt.Ificmplt || stmt instanceof Ast.Stmt.Ificmpgt
                || stmt instanceof Ast.Stmt.Ificmpge || stmt instanceof Ast.Stmt.Ificmple
                || stmt instanceof Ast.Stmt.Ificmpeq || stmt instanceof Ast.Stmt.Ificmpne) return deltas(-2);

        if (stmt instanceof Ast.Stmt.Vreturn) return deltas();
        if (stmt instanceof Ast.Stmt.Ireturn || stmt instanceof Ast.Stmt.Freturn
                || stmt instanceof Ast.Stmt.Areturn) return deltas(-1);
        if (stmt instanceof Ast.Stmt.Dreturn) return deltas(-2);

        if (stmt instanceof Ast.Stmt.Invokestatic) {
            Ast.Stmt.Invokestatic call = (Ast.Stmt.Invokestatic) stmt;
            return deltas(-argumentTypeSlots(call.at), emittedReturnSlots(call.rt));
        }
        if (stmt instanceof Ast.Stmt.Printf) {
            return printfDeltas(((Ast.Stmt.Printf) stmt).exprType);
        }
        if (stmt instanceof Ast.Stmt.PrintLine) return deltas(1, -2);
        if (stmt instanceof Ast.Stmt.Pop) return deltas(-1);
        if (stmt instanceof Ast.Stmt.Pop2) return deltas(-2);

        if (stmt instanceof Ast.Stmt.Newarray) return deltas(-1, 1);
        if (stmt instanceof Ast.Stmt.Iaload || stmt instanceof Ast.Stmt.Faload
                || stmt instanceof Ast.Stmt.Baload) return deltas(-2, 1);
        if (stmt instanceof Ast.Stmt.Daload) return deltas(-2, 2);
        if (stmt instanceof Ast.Stmt.Iastore || stmt instanceof Ast.Stmt.Fastore
                || stmt instanceof Ast.Stmt.Bastore) return deltas(-3);
        if (stmt instanceof Ast.Stmt.Dastore) return deltas(-4);
        if (stmt instanceof Ast.Stmt.Arraylength) return deltas(-1, 1);

        throw new CompilerException("Missing stack effect for IR statement: "
                + stmt.getClass().getName());
    }

    private static int[] printfDeltas(Ast.Type.T type) {
        if (type != null && type.getKind() == TypeKind.DOUBLE) {
            return deltas(1, 1, -1, -3);
        }
        return deltas(1, -2);
    }

    private static int argumentTypeSlots(java.util.List<Ast.Type.T> types) {
        int slots = 0;
        if (types != null) {
            for (Ast.Type.T type : types) {
                slots += typeSlots(type);
            }
        }
        return slots;
    }

    private static int formalSlots(java.util.List<Ast.Declare.DeclareSingle> declares) {
        int slots = 0;
        if (declares != null) {
            for (Ast.Declare.DeclareSingle declare : declares) {
                slots += typeSlots(declare.type);
            }
        }
        return slots;
    }

    private static int localLimit(Ast.Stmt.T stmt) {
        if (stmt instanceof Ast.Stmt.Iload) return localLimit(((Ast.Stmt.Iload) stmt).index, 1);
        if (stmt instanceof Ast.Stmt.Fload) return localLimit(((Ast.Stmt.Fload) stmt).index, 1);
        if (stmt instanceof Ast.Stmt.Aload) return localLimit(((Ast.Stmt.Aload) stmt).index, 1);
        if (stmt instanceof Ast.Stmt.Dload) return localLimit(((Ast.Stmt.Dload) stmt).index, 2);
        if (stmt instanceof Ast.Stmt.Istore) return localLimit(((Ast.Stmt.Istore) stmt).index, 1);
        if (stmt instanceof Ast.Stmt.Fstore) return localLimit(((Ast.Stmt.Fstore) stmt).index, 1);
        if (stmt instanceof Ast.Stmt.Astore) return localLimit(((Ast.Stmt.Astore) stmt).index, 1);
        if (stmt instanceof Ast.Stmt.Dstore) return localLimit(((Ast.Stmt.Dstore) stmt).index, 2);
        return 0;
    }

    private static int localLimit(int index, int slots) {
        if (index < 0) {
            throw new CompilerException("Negative local variable index: " + index);
        }
        return index + slots;
    }

    private static int emittedReturnSlots(Ast.Type.T type) {
        if (type == null || type.getKind() == TypeKind.VOID) return 0;
        if (type != null && type.getKind() == TypeKind.DOUBLE) return 2;
        return 1;
    }

    private static int typeSlots(Ast.Type.T type) {
        if (type == null || type.getKind() == TypeKind.VOID) return 0;
        if (type != null && type.getKind() == TypeKind.DOUBLE) return 2;
        return 1;
    }

    private static String typeDescriptor(Ast.Type.T type) {
        if (type == null) {
            throw new CompilerException("Missing JVM type descriptor for null type");
        }
        switch (type.getKind()) {
            case INT:
            case BOOL:
                return "I";
            case FLOAT:
                return "F";
            case DOUBLE:
                return "D";
            case VOID:
                return "V";
            case STRING:
                return "Ljava/lang/String;";
            case INT_ARRAY:
                return "[I";
            case FLOAT_ARRAY:
                return "[F";
            case DOUBLE_ARRAY:
                return "[D";
            case STRING_ARRAY: return "[Ljava/lang/String;";
            case BOOL_ARRAY:
                return "[Z";
            default:
                throw new CompilerException("Unsupported JVM type descriptor: " + type);
        }
    }

    private static int valueSlots(Object value) {
        return value instanceof java.lang.Double ? 2 : 1;
    }

    private static int[] deltas(int... values) {
        return values;
    }

    @Override
    public void visit(Ast.Method.MethodSingle methodSingle) {
        int localsLimit = calculateMaxLocals(methodSingle);
        int stackLimit = calculateMaxStack(methodSingle.stms);
        
        if (methodSingle.id.equals("main")) {
            this.writeln(".method public static main([Ljava/lang/String;)V");
            this.writeln(".limit stack " + (usesInput ? Math.max(stackLimit, 3) : stackLimit));
            this.writeln(".limit locals " + localsLimit);
            if (usesInput) {
                iwriteln("new site/ilemon/runtime/LemonInput"); iwriteln("dup");
                iwriteln("getstatic java/lang/System/in Ljava/io/InputStream;");
                iwriteln("invokespecial site/ilemon/runtime/LemonInput/<init>(Ljava/io/InputStream;)V");
                iwriteln("putstatic " + currClassId + "/$input Lsite/ilemon/runtime/LemonInput;");
            }
            for (int i = 0; i < methodSingle.stms.size(); i++) {
                emitMapped(methodSingle.stms.get(i));
            }
            this.writeln("return");
        } else {
            this.write(".method static " + methodSingle.id + "(");
            if (methodSingle.formals != null) {
                for (int i = 0; i < methodSingle.formals.size(); i++) {
                    this.write(typeDescriptor(methodSingle.formals.get(i).type));
                }
            }
            this.write(")" + typeDescriptor(methodSingle.retType));
            this.writeln("");
            this.writeln(".limit stack " + stackLimit);
            this.writeln(".limit locals " + localsLimit);
            for (int i = 0; i < methodSingle.stms.size(); i++) {
                emitMapped(methodSingle.stms.get(i));
            }
            if (methodSingle.retType != null && methodSingle.retType.getKind() == TypeKind.VOID) {
                this.writeln("return");
            }
        }
        this.writeln(".end method");
    }

    @Override
    public void visit(Ast.Type type) {

    }

    @Override
    public void visit(Ast.Declare.DeclareSingle declareSingle) {

    }

    @Override
    public void visit(Ast.Stmt.T stmt) {
        if (stmt != null) {
            stmt.accept(this);
        }
    }

    @Override
    public void visit(Ast.Stmt.Aload s) {
        this.iwriteln("aload " + s.index);
    }

    @Override
    public void visit(Ast.Stmt.Areturn s) {
        this.iwriteln("areturn " );
    }

    @Override
    public void visit(Ast.Stmt.Astore s) {
        this.iwriteln("astore " + s.index);
    }

    @Override
    public void visit(Ast.Stmt.Goto s) {
        this.iwriteln("goto " + s.l.toString());
    }

    @Override
    public void visit(Ast.Stmt.Iadd s) {
        this.iwriteln("iadd");
    }

    @Override
    public void visit(Ast.Stmt.Isub s) {
        this.iwriteln("isub");
    }

    @Override
    public void visit(Ast.Stmt.Imul s) {
        this.iwriteln("imul");
    }

    @Override
    public void visit(Ast.Stmt.Idiv s) {
        this.iwriteln("idiv");
    }

    @Override
    public void visit(Ast.Stmt.Irem s) {
        this.iwriteln("irem");
    }

    @Override
    public void visit(Ast.Stmt.Ineg s) {
        this.iwriteln("ineg");
    }

    @Override
    public void visit(Ast.Stmt.Fneg s) {
        this.iwriteln("fneg");
    }

    @Override
    public void visit(Ast.Stmt.Dneg s) {
        this.iwriteln("dneg");
    }

    @Override
    public void visit(Ast.Stmt.Fadd s) {
        this.iwriteln("fadd");
    }

    @Override
    public void visit(Ast.Stmt.Fsub s) {
        this.iwriteln("fsub");
    }

    @Override
    public void visit(Ast.Stmt.Fmul s) {
        this.iwriteln("fmul");
    }

    @Override
    public void visit(Ast.Stmt.Fdiv s) {
        this.iwriteln("fdiv");
    }

    @Override
    public void visit(Ast.Stmt.Ificmplt s) {

        this.iwriteln("if_icmplt " + s.l.toString());
    }

    @Override
    public void visit(Ast.Stmt.Ifgt s) {

        this.iwriteln("ifgt " + s.l.toString());
    }

    @Override
    public void visit(Ast.Stmt.Fcmpl s) {

        this.iwriteln("fcmpl ");
    }

    @Override
    public void visit(Ast.Stmt.Fcmpg s) {
        this.iwriteln("fcmpg ");
    }

    @Override
    public void visit(Ast.Stmt.Ificmpgt s) {

        this.iwriteln("if_icmpgt " + s.l.toString());
    }

    @Override
    public void visit(Ast.Stmt.Ificmpge s) {
        this.iwriteln("if_icmpge " + s.l.toString());
    }

    @Override
    public void visit(Ast.Stmt.Ificmple s) {
        this.iwriteln("if_icmple " + s.l.toString());
    }

    @Override
    public void visit(Ast.Stmt.Ificmpeq s) {
        this.iwriteln("if_icmpeq " + s.l.toString());
    }

    @Override
    public void visit(Ast.Stmt.Ificmpne s) {
        this.iwriteln("if_icmpne " + s.l.toString());
    }

    @Override
    public void visit(Ast.Stmt.Iload s) {
        this.iwriteln("iload " + s.index);
    }

    @Override
    public void visit(Ast.Stmt.Invokestatic s) {
        switch (s.name) {
            case "$ARR_INDEX": iwriteln("invokestatic site/ilemon/runtime/LemonMatrix/checkedIndex(II)I"); return;
                case "$MATRIX_SIZE": iwriteln("invokestatic site/ilemon/runtime/LemonMatrix/size(II)I"); return;
            case "$MATRIX_INDEX": iwriteln("invokestatic site/ilemon/runtime/LemonMatrix/index(IIII)I"); return;
            case "$STR_CAT": iwriteln("invokevirtual java/lang/String/concat(Ljava/lang/String;)Ljava/lang/String;"); return;
            case "$STR_EQ": iwriteln("invokevirtual java/lang/String/equals(Ljava/lang/Object;)Z"); return;
            case "$READ_TEXT": iwriteln("invokestatic site/ilemon/runtime/LemonFiles/readText(Ljava/lang/String;)Ljava/lang/String;"); return;
            case "$STR_SLICE": iwriteln("invokevirtual java/lang/String/substring(II)Ljava/lang/String;"); return;
            case "$IS_LETTER": iwriteln("invokestatic java/lang/Character/isLetter(C)Z"); return;
            case "$IS_DIGIT": iwriteln("invokestatic java/lang/Character/isDigit(C)Z"); return;
            case "$STR_AT": iwriteln("invokevirtual java/lang/String/charAt(I)C"); return;
            case "$STR_LEN": iwriteln("invokevirtual java/lang/String/length()I"); return;
        }
        this.write("    invokestatic " + currClassId + "/" + s.name + "(");
        for( int i = 0; i< s.at.size(); i++){
            this.write(typeDescriptor(s.at.get(i)));
        }
        this.write(")" + typeDescriptor(s.rt));

        this.writeln("");
    }

    @Override
    public void visit(Ast.Stmt.Ireturn s) {
        this.iwriteln("ireturn");
    }

    @Override
    public void visit(Ast.Stmt.Vreturn s) {
        this.iwriteln("return");
    }

    @Override
    public void visit(Ast.Stmt.Istore s) {
        this.iwriteln("istore " + s.index);
    }

    @Override
    public void visit(Ast.Stmt.LabelJ s) {
        this.writeln(s.label.toString() + ":");
    }

    @Override
    public void visit(Ast.Stmt.Ldc s) {
        // Jasmin does not encode Infinity/NaN tokens as floating constants.
        if (s.i instanceof Float || s.i instanceof Double) {
            double value = ((Number) s.i).doubleValue();
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                String owner = s.i instanceof Double ? "Double" : "Float";
                String field = Double.isNaN(value) ? "NaN"
                        : value > 0 ? "POSITIVE_INFINITY" : "NEGATIVE_INFINITY";
                this.iwriteln("getstatic java/lang/" + owner + "/" + field
                        + (s.i instanceof Double ? " D" : " F"));
                return;
            }
        }
        // double类型需要使用ldc2_w指令
        if (s.i instanceof java.lang.Double) {
            // 添加d后缀明确指定double类型
            this.iwriteln("ldc2_w " + s.i + "d");
        } else {
            this.iwriteln("ldc " + s.i);
        }
    }

    @Override
    public void visit(Ast.Stmt.Printf obj) {
        if( obj.exprType.getKind() == TypeKind.INT){
            this.iwriteln("getstatic java/lang/System/out Ljava/io/PrintStream;");
            this.iwriteln("swap");
            this.iwriteln("%c".equals(obj.v) ? "invokevirtual java/io/PrintStream/print(C)V" : "invokevirtual java/io/PrintStream/print(I)V");
        }
        else if( obj.exprType.getKind() == TypeKind.FLOAT){
            this.iwriteln("getstatic java/lang/System/out Ljava/io/PrintStream;");
            this.iwriteln("swap");
            this.iwriteln("invokevirtual java/io/PrintStream/print(F)V");
        }
        else if( obj.exprType.getKind() == TypeKind.DOUBLE){
            this.iwriteln("getstatic java/lang/System/out Ljava/io/PrintStream;");
            this.iwriteln("dup_x2");
            this.iwriteln("pop");
            this.iwriteln("invokevirtual java/io/PrintStream/print(D)V");
        }
        else if( obj.exprType.getKind() == TypeKind.STRING){
            this.iwriteln("getstatic java/lang/System/out Ljava/io/PrintStream;");
            this.iwriteln("swap");
            this.iwriteln("invokevirtual java/io/PrintStream/print(Ljava/lang/String;)V");
        }
    }

    @Override
    public void visit(Ast.Stmt.PrintLine obj) {
        /*this.iwriteln("ldc \"\\n\"");
        this.iwriteln("astore 100 ");
        this.iwriteln("aload 100 ");*/
        this.iwriteln("getstatic java/lang/System/out Ljava/io/PrintStream;");
        this.iwriteln("swap");
        this.iwriteln("invokevirtual java/io/PrintStream/print(Ljava/lang/String;)V");
    }

    @Override
    public void visit(Ast.Stmt.Pop s) {
        this.iwriteln("pop");
    }

    @Override
    public void visit(Ast.Stmt.Pop2 s) {
        this.iwriteln("pop2");
    }

    @Override
    public void visit(Ast.Stmt.Freturn s) {
        this.iwriteln("freturn");
    }

    @Override
    public void visit(Ast.Stmt.Fstore s) {
        this.iwriteln("fstore " + s.index);
    }

    @Override
    public void visit(Ast.Stmt.Fload s) {
        this.iwriteln("fload " + s.index);
    }

    public void visit(Ast.Stmt.Dadd s) {
        this.iwriteln("dadd");
    }

    public void visit(Ast.Stmt.Dsub s) {
        this.iwriteln("dsub");
    }

    public void visit(Ast.Stmt.Dmul s) {
        this.iwriteln("dmul");
    }

    public void visit(Ast.Stmt.Ddiv s) {
        this.iwriteln("ddiv");
    }

    public void visit(Ast.Stmt.Dload s) {
        this.iwriteln("dload " + s.index);
    }

    public void visit(Ast.Stmt.Dstore s) {
        this.iwriteln("dstore " + s.index);
    }

    public void visit(Ast.Stmt.Dreturn s) {
        this.iwriteln("dreturn");
    }

    public void visit(Ast.Stmt.Dcmpl s) {
        this.iwriteln("dcmpl");
    }

    public void visit(Ast.Stmt.Dcmpg s) {
        this.iwriteln("dcmpg");
    }

    public void visit(Ast.Stmt.F2d s) {
        this.iwriteln("f2d");
    }

    public void visit(Ast.Stmt.I2f s) {
        this.iwriteln("i2f");
    }

    public void visit(Ast.Stmt.I2d s) {
        this.iwriteln("i2d");
    }

    @Override
    public void visit(Ast.Type.T obj) {
        if (obj != null) {
            obj.accept(this);
        }
    }

    @Override
    public void visit(Ast.Type.Int obj) {
        this.write("I");
    }

    @Override
    public void visit(Ast.Type.Float obj) {
        this.write("F");
    }

    public void visit(Ast.Type.Double obj) {
        this.write("D");
    }

    @Override
    public void visit(Ast.Type.Str obj) {

    }

    @Override
    public void visit(Ast.Type.Bool obj) {

    }

    // ========== 数组相关指令 ==========

    public void visit(Ast.Stmt.Newarray s) {
        String type;
        if (s.elementType instanceof Ast.Type.Str) {
            this.iwriteln("invokestatic site/ilemon/runtime/LemonRecords/strings(I)[Ljava/lang/String;");
            return;
        }
        if (s.elementType instanceof Ast.Type.Int) {
            type = "int";
        } else if (s.elementType instanceof Ast.Type.Float) {
            type = "float";
        } else if (s.elementType instanceof Ast.Type.Double) {
            type = "double";
        } else if (s.elementType instanceof Ast.Type.Bool) {
            type = "boolean";
        } else {
            type = "int"; // 默认
        }
        this.iwriteln("newarray " + type);
    }

    public void visit(Ast.Stmt.Iaload s) {
        this.iwriteln(s.reference ? "aaload" : "iaload");
    }

    public void visit(Ast.Stmt.Iastore s) {
        this.iwriteln(s.reference ? "aastore" : "iastore");
    }

    public void visit(Ast.Stmt.Faload s) {
        this.iwriteln("faload");
    }

    public void visit(Ast.Stmt.Fastore s) {
        this.iwriteln("fastore");
    }

    public void visit(Ast.Stmt.Daload s) {
        this.iwriteln("daload");
    }

    public void visit(Ast.Stmt.Dastore s) {
        this.iwriteln("dastore");
    }

    public void visit(Ast.Stmt.Baload s) {
        this.iwriteln("baload");
    }

    public void visit(Ast.Stmt.Bastore s) {
        this.iwriteln("bastore");
    }

    public void visit(Ast.Stmt.Arraylength s) {
        this.iwriteln("arraylength");
    }
}
