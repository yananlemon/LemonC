package site.ilemon.ir;

/** Deterministic DOT view of the final, fully patched control-flow graph. */
public final class IrGraphPrinter {
    private IrGraphPrinter() { }

    public static String print(IrProgram program) {
        StringBuilder text = new StringBuilder("digraph LemonIR {\n");
        int functionId = 0;
        for (IrFunction function : program.getFunctions()) {
            String prefix = "f" + functionId++ + ":";
            text.append("  subgraph cluster_").append(functionId).append(" {\n    label=")
                    .append(quote(function.getName())).append(";\n");
            for (IrBlock block : function.getBlocks()) {
                String from = quote(prefix + block.getLabel());
                text.append("    ").append(from).append(" [label=")
                        .append(quote(block.getLabel())).append("];\n");
                boolean conditional = false;
                for (IrInstruction instruction : block.getInstructions()) {
                    IrOpcode opcode = instruction.getOpcode();
                    if (opcode != IrOpcode.JMP && opcode != IrOpcode.BR_TRUE && opcode != IrOpcode.BR_FALSE) continue;
                    String edge = opcode == IrOpcode.JMP ? (conditional ? "otherwise" : "next")
                            : opcode == IrOpcode.BR_TRUE ? "true" : "false";
                    text.append("    ").append(from).append(" -> ")
                            .append(quote(prefix + instruction.getLabelTarget()))
                            .append(" [label=").append(quote(edge)).append("];\n");
                    conditional = opcode != IrOpcode.JMP;
                }
            }
            text.append("  }\n");
        }
        return text.append("}\n").toString();
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n") + "\"";
    }
}
