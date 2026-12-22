package site.ilemon.studio;

import site.ilemon.ir.*;
import java.util.*;

/** Per-function register definitions reaching each operand, including loop back edges.
 * Negative one denotes a formal parameter. Array references do not imply heap alias analysis. */
final class IrDependencies {
    private final Map<String,List<String>> predecessors = new LinkedHashMap<>();
    private final Map<String,Map<Integer,Integer>> last = new HashMap<>();
    private final Map<IrInstruction,List<List<Integer>>> inputs = new IdentityHashMap<>();
    private final Map<IrInstruction,Integer> ids = new IdentityHashMap<>();
    private final Set<Integer> parameters = new HashSet<>();
    private final String entry;

    IrDependencies(IrFunction fn) {
        entry = fn.getBlocks().isEmpty() ? "" : fn.getBlocks().get(0).getLabel();
        for (IrValue v : fn.getParameters()) parameters.add(v.getId());
        for (IrBlock b : fn.getBlocks()) {
            Map<Integer,Integer> defs = new HashMap<>();
            last.put(b.getLabel(),defs);
            for (IrInstruction ins : b.getInstructions()) {
                int id = ids.size();
                ids.put(ins,id);
                if (ins.getResult()!=null) defs.put(ins.getResult().getId(),id);
                if (ins.getLabelTarget()!=null)
                    predecessors.computeIfAbsent(ins.getLabelTarget(), k -> new ArrayList<>()).add(b.getLabel());
            }
        }
        for (IrBlock b : fn.getBlocks()) {
            Map<Integer,List<Integer>> current = new HashMap<>();
            for (IrInstruction ins : b.getInstructions()) {
                List<List<Integer>> operands = new ArrayList<>();
                for (IrValue arg : ins.getOperands()) {
                    operands.add(arg.getKind()==IrValue.Kind.VREG
                            ? current.computeIfAbsent(arg.getId(), r -> reaching(b.getLabel(),r))
                            : Collections.emptyList());
                }
                inputs.put(ins,operands);
                if (ins.getResult()!=null)
                    current.put(ins.getResult().getId(), Collections.singletonList(ids.get(ins)));
            }
        }
    }

    private List<Integer> reaching(String block,int register) {
        Set<Integer> found = new TreeSet<>();
        Set<String> visited = new HashSet<>();
        Deque<String> work = new ArrayDeque<>();
        work.add(block);
        while (!work.isEmpty()) {
            String here = work.removeFirst();
            if (!visited.add(here)) continue;
            if (here.equals(entry) && parameters.contains(register)) found.add(-1);
            for (String parent : predecessors.getOrDefault(here,Collections.emptyList())) {
                Integer def = last.get(parent).get(register);
                if (def==null) work.addLast(parent);
                else found.add(def);
            }
        }
        return new ArrayList<>(found);
    }

    void write(JsonBuilder json,IrInstruction ins) {
        json.field("id",ids.get(ins));
        json.field("result",ins.getResult()==null ? "" : ins.getResult().toString());
        json.field("type",ins.getType()==null ? "" : ins.getType().name());
        json.key("operands").beginArray();
        int i=0;
        for (IrValue arg : ins.getOperands()) {
            json.beginObject().field("value",arg.toString()).field("kind",arg.getKind().name());
            json.field("type",arg.getType()==null ? "" : arg.getType().name());
            json.key("definitions").beginArray();
            for (int id : inputs.get(ins).get(i++)) json.value(id);
            json.endArray().endObject();
        }
        json.endArray();
    }
}
