package site.ilemon.bootstrap;

import site.ilemon.ir.*;
import site.ilemon.lexer.Lexer;
import site.ilemon.optimizer.AstOptimizer;
import site.ilemon.parser.Parser;
import site.ilemon.runtime.LemonFiles;
import site.ilemon.semantic.SemanticVisitor;
import site.ilemon.vm.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** The Java frontend is used only when creating the initial compiler from source. */
public final class Bootstrap {
    private Bootstrap() {}

    public static Script loadCompiler(Path path) throws Exception {
        String name = path.getFileName().toString();
        if (name.endsWith(".lbc")) return VmBytecodeParser.parse(LemonFiles.readText(path.toString()));
        if (name.endsWith(".ir")) return translate(BootstrapIrReader.read(LemonFiles.readText(path.toString())));
        if (!name.equals("GenerateIR.lemon")) throw new IllegalArgumentException("Expected GenerateIR.lemon, .ir or .lbc");
        SemanticVisitor visitor = new SemanticVisitor();
        visitor.visit(new Parser(new Lexer(path.toFile())).parse());
        return translate(new AstToIrTranslator().translate(new AstOptimizer().optimize(visitor.getTypedProgram())));
    }

    public static Script translate(IrProgram ir) {
        return new IrToVmTranslator(ir).translate();
    }

    public static String generate(Script compiler, String source) {
        LemonVm vm = new LemonVm(compiler);
        vm.setTextReader(path -> {
            if (!"GenerateIR.lemon".equals(path)) throw new IllegalArgumentException("Unexpected source path " + path);
            return source;
        });
        String text = vm.run();
        if (!text.startsWith("CLASS ")) throw new IllegalArgumentException(text.trim());
        return text;
    }

    public static String bytecode(IrProgram ir) {
        return VmBytecodeWriter.write(translate(ir), ir.getClassName());
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3 || args.length > 4 ||
                !(args[2].equals("--ir") || args[2].equals("--lbc") || args[2].equals("--run")) ||
                (args[2].equals("--run") && args.length != 3)) {
            throw new IllegalArgumentException("Bootstrap <GenerateIR.lemon|compiler.ir|compiler.lbc> <source.lemon> --ir|--lbc|--run [new-output-file]");
        }
        String source = LemonFiles.readText(args[1]);
        String text = generate(loadCompiler(Paths.get(args[0])), source);
        IrProgram ir = BootstrapIrReader.read(text);
        if (args[2].equals("--run")) {
            LemonVm vm = new LemonVm(translate(ir));
            vm.setTextReader(path -> {
                if (!path.equals(ir.getClassName() + ".lemon"))
                    throw new IllegalArgumentException("Only the current source is available");
                return source;
            });
            text = vm.run();
        } else if (args[2].equals("--lbc")) text = bytecode(ir);
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        if (args.length == 4) Files.write(Paths.get(args[3]), data, StandardOpenOption.CREATE_NEW);
        else {
            System.out.write(data);
            System.out.flush();
        }
    }
}
