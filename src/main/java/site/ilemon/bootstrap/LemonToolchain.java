package site.ilemon.bootstrap;

import site.ilemon.runtime.LemonFiles;
import site.ilemon.vm.LemonVm;
import site.ilemon.vm.Script;
import site.ilemon.vm.VmBytecodeParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

/** Runs two already compiled Lemon programs. No Java source frontend or IR translator. */
public final class LemonToolchain {
    private final Script frontend;
    private final Script backend;

    public LemonToolchain(String frontendCode, String backendCode) {
        frontend = VmBytecodeParser.parse(frontendCode);
        backend = VmBytecodeParser.parse(backendCode);
    }

    private static String run(Script script, String file, String input) {
        LemonVm vm = new LemonVm(script);
        vm.setTextReader(path -> {
            if (!file.equals(path)) throw new IllegalArgumentException("Unexpected input: " + path);
            return input;
        });
        return vm.run();
    }

    public String compile(String source) {
        String ir = run(frontend, "GenerateIR.lemon", source);
        if (!ir.startsWith("CLASS ") || !ir.endsWith("DONE\n"))
            throw new IllegalArgumentException(ir.trim());
        String code = run(backend, "input.ir", ir);
        if (!code.endsWith(".end\n"))
            throw new IllegalArgumentException(code.substring(Math.max(0, code.lastIndexOf('\n', code.length()-2) + 1)));
        VmBytecodeParser.parse(code);
        return code;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException(
                "LemonToolchain <GenerateIR.lbc> <EmitLbc.lbc> <source.lemon> <new-output.lbc|--run>");
        LemonToolchain toolchain = new LemonToolchain(LemonFiles.readText(args[0]), LemonFiles.readText(args[1]));
        String source = LemonFiles.readText(args[2]);
        String code = toolchain.compile(source);
        if ("--run".equals(args[3])) {
            String name = Paths.get(args[2]).getFileName().toString();
            String output = run(VmBytecodeParser.parse(code), name, source);
            System.out.write(output.getBytes(StandardCharsets.UTF_8));
            System.out.flush();
        } else {
            Files.write(Paths.get(args[3]), code.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
        }
    }
}
