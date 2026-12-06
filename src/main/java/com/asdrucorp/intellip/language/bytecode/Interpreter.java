package com.asdrucorp.intellip.language.bytecode;

import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.ArrayLoadInstruction;
import java.lang.classfile.instruction.ArrayStoreInstruction;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.ConvertInstruction;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.MonitorInstruction;
import java.lang.classfile.instruction.NewMultiArrayInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewPrimitiveArrayInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.OperatorInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.classfile.instruction.StackInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.classfile.instruction.ThrowInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads one method's bytecode with a symbolic operand stack: every value is the {@link Value expression} that made it.
 * Control flow is followed in order and not merged: a jump target reached only by a jump gets the stack the jump left.
 * That is exact for the straight-line code that declares codecs and registrations, and degrades to
 * {@link Value#UNKNOWN} elsewhere; it never throws on odd code.
 */
public final class Interpreter {

    /**
     * What a method does, in order.
     *
     * @param calls   every call and constructor call, void ones included
     * @param statics the last value written to each static field, by {@code owner.name}
     * @param returns every value returned
     * @param fields  the last value written to each field of {@code this} ({@code this.name = …}), by name
     * @param special the calls made with {@code invokespecial} other than constructors ({@code super.load(input)},
     *                private methods), by identity: they run the named owner's method, not an override
     */
    public record Facts(List<Value> calls, Map<String, Value> statics, List<Value> returns, Map<String, Value> fields,
                        Set<Value> special) {

        public static final Facts EMPTY = new Facts(List.of(), Map.of(), List.of());

        public Facts(List<Value> calls, Map<String, Value> statics, List<Value> returns) {
            this(calls, statics, returns, Map.of(), Set.of());
        }

        /** Whether {@code call} runs exactly the method it names ({@code super.x()}), not whatever overrides it. */
        public boolean isSpecial(Value call) {
            return special.contains(call);
        }
    }

    private static final String LAMBDA_FACTORY = "java/lang/invoke/LambdaMetafactory";

    private final Deque<Value> stack = new ArrayDeque<>();
    private final Map<Integer, Value> locals = new HashMap<>();
    private final Map<Label, List<Value>> saved = new HashMap<>();
    private final Set<Label> handlers = new HashSet<>();
    private final List<Value> calls = new ArrayList<>();
    private final Map<String, Value> statics = new LinkedHashMap<>();
    private final List<Value> returns = new ArrayList<>();
    private final Map<String, Value> fields = new LinkedHashMap<>();
    private final Set<Value> special = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean reachable = true;

    private Interpreter() {
    }

    public static Facts run(MethodModel method) {
        CodeModel code = method.code().orElse(null);
        if (code == null) {
            return Facts.EMPTY;
        }
        Interpreter interpreter = new Interpreter();
        MethodTypeDesc type = method.methodTypeSymbol();
        int slot = 0;
        int param = 0;
        if (!method.flags().has(AccessFlag.STATIC)) {
            interpreter.locals.put(slot++, new Value.Param(param++));
        }
        for (ClassDesc parameter : type.parameterList()) {
            interpreter.locals.put(slot, new Value.Param(param++));
            slot += TypeKind.from(parameter).slotSize();
        }
        for (CodeElement element : code) {
            if (element instanceof ExceptionCatch handler) {
                interpreter.handlers.add(handler.handler());
            }
        }
        for (CodeElement element : code) {
            interpreter.step(element);
        }
        return new Facts(List.copyOf(interpreter.calls), Collections.unmodifiableMap(interpreter.statics),
                List.copyOf(interpreter.returns), Collections.unmodifiableMap(interpreter.fields),
                Collections.unmodifiableSet(interpreter.special));
    }

    private Value pop() {
        Value value = stack.poll();
        return value == null ? Value.UNKNOWN : value;
    }

    private List<Value> pop(int count) {
        Value[] values = new Value[count];
        for (int i = count - 1; i >= 0; i--) {
            values[i] = pop();
        }
        return List.of(values);
    }

    private void push(Value value) {
        stack.push(value);
    }

    private void jump(Label target) {
        saved.putIfAbsent(target, new ArrayList<>(stack));
    }

    private void step(CodeElement element) {
        switch (element) {
            case LabelTarget target -> {
                Label label = target.label();
                if (handlers.contains(label)) {
                    stack.clear();
                    push(Value.UNKNOWN);
                } else if (!reachable) {
                    stack.clear();
                    List<Value> state = saved.get(label);
                    if (state != null) {
                        // ArrayDeque iterates from the top, so the saved list is top first.
                        for (int i = state.size() - 1; i >= 0; i--) {
                            push(state.get(i));
                        }
                    }
                }
                reachable = true;
            }
            case ConstantInstruction constant -> push(constant(constant.constantValue()));
            case LoadInstruction load -> push(locals.getOrDefault(load.slot(), Value.UNKNOWN));
            case StoreInstruction store -> locals.put(store.slot(), pop());
            case FieldInstruction field -> field(field);
            case InvokeInstruction invoke -> invoke(invoke);
            case InvokeDynamicInstruction dynamic -> dynamic(dynamic);
            case NewObjectInstruction create -> push(new Value.New(create.className().asInternalName()));
            case NewReferenceArrayInstruction _, NewPrimitiveArrayInstruction _ -> {
                Integer size = Value.integer(pop());
                List<Value> elements = new ArrayList<>();
                for (int i = 0; size != null && i < Math.min(size, 4096); i++) {
                    elements.add(Value.UNKNOWN);
                }
                push(new Value.Array(elements));
            }
            case NewMultiArrayInstruction multi -> {
                pop(multi.dimensions());
                push(Value.UNKNOWN);
            }
            case ArrayStoreInstruction _ -> {
                Value value = pop();
                Integer index = Value.integer(pop());
                if (pop() instanceof Value.Array(List<Value> elements) && index != null
                        && index >= 0 && index < elements.size()) {
                    elements.set(index, value);
                }
            }
            case ArrayLoadInstruction load -> {
                pop();
                Value array = pop();
                push(load.typeKind() == TypeKind.REFERENCE ? new Value.Element(array) : Value.UNKNOWN);
            }
            case StackInstruction instruction -> stack(instruction.opcode());
            case TypeCheckInstruction check -> {
                if (check.opcode() == Opcode.INSTANCEOF) {
                    pop();
                    push(Value.UNKNOWN);
                }
            }
            case OperatorInstruction operator -> {
                Opcode op = operator.opcode();
                boolean unary = op == Opcode.INEG || op == Opcode.LNEG || op == Opcode.FNEG || op == Opcode.DNEG
                        || op == Opcode.ARRAYLENGTH;
                pop(unary ? 1 : 2);
                push(Value.UNKNOWN);
            }
            case ConvertInstruction _ -> {
                Value value = pop();
                push(value instanceof Value.Const ? value : Value.UNKNOWN);
            }
            case BranchInstruction branch -> branch(branch);
            case LookupSwitchInstruction lookup -> {
                pop();
                jump(lookup.defaultTarget());
                lookup.cases().forEach(c -> jump(c.target()));
                reachable = false;
            }
            case TableSwitchInstruction table -> {
                pop();
                jump(table.defaultTarget());
                table.cases().forEach(c -> jump(c.target()));
                reachable = false;
            }
            case ReturnInstruction ret -> {
                if (ret.opcode() != Opcode.RETURN) {
                    returns.add(pop());
                }
                reachable = false;
            }
            case ThrowInstruction _ -> {
                pop();
                reachable = false;
            }
            case MonitorInstruction _ -> pop();
            default -> {
                // Pseudo instructions (line numbers, local variable names), nop, iinc.
            }
        }
    }

    private static Value constant(ConstantDesc value) {
        return switch (value) {
            case ClassDesc type -> new Value.Const(new Value.ClassRef(internalName(type)));
            case String _, Integer _, Long _, Float _, Double _ -> new Value.Const(value);
            default -> Value.UNKNOWN;
        };
    }

    static String internalName(ClassDesc type) {
        String descriptor = type.descriptorString();
        return descriptor.startsWith("L") ? descriptor.substring(1, descriptor.length() - 1) : descriptor;
    }

    private void field(FieldInstruction field) {
        String owner = field.owner().asInternalName();
        String name = field.name().stringValue();
        switch (field.opcode()) {
            case GETSTATIC -> push(new Value.Static(owner, name, field.type().stringValue()));
            case PUTSTATIC -> statics.put(owner + "." + name, pop());
            case GETFIELD -> push(new Value.Field(pop(), owner, name));
            case PUTFIELD -> {
                Value value = pop();
                if (pop() instanceof Value.Param(int index) && index == 0) {
                    fields.put(name, value);
                }
            }
            default -> {
            }
        }
    }

    private void invoke(InvokeInstruction invoke) {
        MethodTypeDesc type = invoke.typeSymbol();
        List<Value> args = pop(type.parameterCount());
        String owner = invoke.owner().asInternalName();
        String name = invoke.name().stringValue();
        if (invoke.opcode() == Opcode.INVOKESPECIAL && name.equals("<init>")) {
            Value target = pop();
            if (target instanceof Value.New created && created.args().isEmpty()) {
                created.args().addAll(args);
                calls.add(created);
            } else {
                // super(...) or this(...) in a constructor
                calls.add(new Value.Call(owner, name, invoke.type().stringValue(), target, args));
            }
            return;
        }
        Value receiver = invoke.opcode() == Opcode.INVOKESTATIC ? null : pop();
        Value.Call call = new Value.Call(owner, name, invoke.type().stringValue(), receiver, args);
        calls.add(call);
        if (invoke.opcode() == Opcode.INVOKESPECIAL) {
            special.add(call);
        }
        if (!type.returnType().descriptorString().equals("V")) {
            push(call);
        }
    }

    private void dynamic(InvokeDynamicInstruction dynamic) {
        MethodTypeDesc type = dynamic.typeSymbol();
        List<Value> captured = pop(type.parameterCount());
        DirectMethodHandleDesc bootstrap = dynamic.bootstrapMethod();
        if (internalName(bootstrap.owner()).equals(LAMBDA_FACTORY) && dynamic.bootstrapArgs().size() > 1
                && dynamic.bootstrapArgs().get(1) instanceof DirectMethodHandleDesc target) {
            push(new Value.Lambda(internalName(target.owner()), target.methodName(), target.lookupDescriptor(), captured));
        } else {
            push(Value.UNKNOWN);
        }
    }

    private void branch(BranchInstruction branch) {
        Opcode op = branch.opcode();
        switch (op) {
            case GOTO, GOTO_W -> {
                jump(branch.target());
                reachable = false;
                return;
            }
            case IF_ICMPEQ, IF_ICMPNE, IF_ICMPLT, IF_ICMPGE, IF_ICMPGT, IF_ICMPLE, IF_ACMPEQ, IF_ACMPNE -> pop(2);
            default -> pop();
        }
        jump(branch.target());
    }

    private void stack(Opcode op) {
        switch (op) {
            case POP -> pop();
            case POP2 -> {
                if (!(stack.peek() instanceof Value.Const(Long _)) && !(stack.peek() instanceof Value.Const(Double _))) {
                    pop();
                }
                pop();
            }
            case DUP -> {
                Value top = pop();
                push(top);
                push(top);
            }
            case DUP_X1 -> {
                Value a = pop();
                Value b = pop();
                push(a);
                push(b);
                push(a);
            }
            case DUP_X2 -> {
                Value a = pop();
                Value b = pop();
                Value c = pop();
                push(a);
                push(c);
                push(b);
                push(a);
            }
            case DUP2 -> {
                Value a = pop();
                if (a instanceof Value.Const(Long _) || a instanceof Value.Const(Double _)) {
                    push(a);
                    push(a);
                } else {
                    Value b = pop();
                    push(b);
                    push(a);
                    push(b);
                    push(a);
                }
            }
            case SWAP -> {
                Value a = pop();
                Value b = pop();
                push(a);
                push(b);
            }
            default -> {
                // DUP2_X1 / DUP2_X2: not used by the code this reads; keep the stack depth plausible.
                Value a = pop();
                push(a);
                push(a);
            }
        }
    }
}
