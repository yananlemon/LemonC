package site.ilemon.bootstrap;

import site.ilemon.ir.*;
import site.ilemon.lexer.IntegerLiterals;
import java.util.HashMap;
import java.util.Map;

/** Decode the line format emitted by GenerateIR.lemon. Never lower a source AST here. */
public final class BootstrapIrReader {
    private final IrProgram program = new IrProgram();
    private final Map<String, IrValue> values = new HashMap<>();
    private IrFunction function;
    private IrBlock block;
    private int registers;
    private boolean done;

    private BootstrapIrReader() {}

    public static IrProgram read(String text) {
        BootstrapIrReader reader = new BootstrapIrReader();
        int line = 0;
        for (String row : text.split("\\r?\\n")) {
            line++;
            try {
                reader.accept(row);
            } catch (RuntimeException error) {
                throw new IllegalArgumentException("IR line " + line + ": " + row, error);
            }
        }
        require(reader.done, "Missing DONE");
        IrVerifier.verify(reader.program);
        return reader.program;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }

    private IrValue register(String name, IrType type) {
        IrValue value = values.get(name);
        if (value == null) {
            value = IrValue.vreg(registers++, type);
            function.updateMaxVReg(value);
            values.put(name, value);
        }
        require(value.getKind() == IrValue.Kind.VREG && value.getType() == type, "Conflicting value " + name);
        return value;
    }

    private void accept(String row) {
        require(!done, "Data after DONE");
        if (row.startsWith("CONST ")) {
            String[] parts = row.split(" ", 4);
            require(block != null && parts.length == 4 && !values.containsKey(parts[1]), "Invalid constant");
            values.put(parts[1], constant(IrType.valueOf(parts[2]), parts[3]));
            return;
        }
        String[] parts = row.split(" ");
        if (program.getClassName() == null) {
            require(parts.length == 2 && "CLASS".equals(parts[0]), "Expected CLASS");
            program.setClassName(parts[1]);
            return;
        }
        switch (parts[0]) {
            case "FUNC":
                require(function == null && parts.length == 3, "Invalid FUNC");
                function = new IrFunction(parts[1]);
                function.setReturnType(IrType.valueOf(parts[2]));
                program.addFunction(function);
                values.clear();
                registers = 0;
                return;
            case "PARAM":
                require(function != null && block == null && parts.length == 3 && !values.containsKey(parts[1]), "Invalid PARAM");
                function.addParameter(register(parts[1], IrType.valueOf(parts[2])));
                return;
            case "LABEL":
                require(function != null && parts.length == 2, "Invalid LABEL");
                block = new IrBlock(parts[1]);
                function.addBlock(block);
                return;
            case "END":
                require(block != null && parts.length == 1, "Invalid END");
                function = null;
                block = null;
                return;
            case "DONE":
                require(function == null && parts.length == 1 && !program.getFunctions().isEmpty(), "Invalid DONE");
                done = true;
                return;
            default:
                require(block != null, "Expected LABEL");
                instruction(parts);
        }
    }

    private void instruction(String[] fields) {
        IrOpcode opcode = IrOpcode.valueOf(fields[0]);
        IrInstruction ins = new IrInstruction(opcode);
        int from = 1;
        int end = fields.length;
        switch (opcode) {
            case BR_TRUE: case BR_FALSE: case JMP:
                ins.setLabelTarget(fields[--end]);
                break;
            case PRINT: case PRINT_CHAR: case PRINT_NL: case ARR_SET: case RET:
                break;
            default:
                IrType type = IrType.valueOf(fields[2]);
                ins.setType(type);
                if (!fields[1].equals("-")) ins.setResult(register(fields[1], type));
                from = 3;
                if (opcode == IrOpcode.CALL) ins.setFuncTarget(fields[from++]);
        }
        for (int i = from; i < end; i++) {
            IrValue value = values.get(fields[i]);
            require(value != null, "Unknown value " + fields[i]);
            ins.addOperand(value);
        }
        block.addInstruction(ins);
    }

    private static IrValue constant(IrType type, String text) {
        switch (type) {
            case INT: return IrValue.constInt(IntegerLiterals.parse(text));
            case DOUBLE: return IrValue.constDouble(Double.parseDouble(text));
            case FLOAT: return IrValue.constFloat(Float.parseFloat(text));
            case BOOL:
                require("true".equals(text) || "false".equals(text), "Invalid bool");
                return IrValue.constBool(Boolean.parseBoolean(text));
            case STRING:
                StringBuilder value = new StringBuilder();
                for (int i = 0; i < text.length(); i++) {
                    char ch = text.charAt(i);
                    if (ch != '\\') value.append(ch);
                    else switch (text.charAt(++i)) {
                        case 'n': value.append('\n'); break;
                        case 't': value.append('\t'); break;
                        case 'r': value.append('\r'); break;
                        case '\\': value.append('\\'); break;
                        default: throw new IllegalArgumentException("Invalid string escape");
                    }
                }
                return IrValue.constString(value.toString());
            default: throw new IllegalArgumentException("Invalid constant type " + type);
        }
    }
}
