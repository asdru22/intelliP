package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.json.NumberRange;

import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.OperatorInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * The bounds a validating lambda checks a number against: {@code Codec.INT.validate(value -> value.compareTo(min) >= 0
 * && value.compareTo(max) <= 0 ? DataResult.success(value) : DataResult.error(…))}, the way
 * {@code ExtraCodecs.intRangeWithMessage} and {@code floatRangeMinExclusiveWithMessage} build {@code POSITIVE_INT},
 * {@code NON_NEGATIVE_FLOAT} and every {@code intRange}.
 *
 * <p>Reads the lambda's instructions in order: each comparison of the checked value (its last parameter) with a bound
 * (a captured parameter or a constant), and the branch on its result. Where the branch leads, to
 * {@code DataResult.success} or {@code DataResult.error}, tells whether the comparison is the passing or the failing
 * one. Anything else in the lambda is ignored; a lambda that compares nothing gives null.
 */
final class Bounds {

    private static final String DATA_RESULT = "com/mojang/serialization/DataResult";

    /** What an operand stack entry is known to be. */
    private sealed interface Item {
    }

    private record Param(int index) implements Item {
    }

    private record Constant(Number value) implements Item {
    }

    private record Compare(Item left, Item right) implements Item {
    }

    private record Other() implements Item {
    }

    private static final Item OTHER = new Other();

    private Bounds() {
    }

    /**
     * The range the lambda lets through.
     *
     * @param captured the values the lambda captured, already resolved (constants where the bounds were constants)
     * @param integer  whether the validated codec reads whole numbers
     * @return the range, or null when the lambda checks no bound this can read
     */
    static NumberRange read(ClassIndex classes, Value.Lambda lambda, List<Value> captured, boolean integer) {
        MethodModel method = null;
        for (MethodModel candidate : classes.methods(lambda.owner())) {
            if (candidate.methodName().equalsString(lambda.name())
                    && candidate.methodType().equalsString(lambda.descriptor())) {
                method = candidate;
            }
        }
        if (method == null || !method.flags().has(AccessFlag.STATIC) || method.code().isEmpty()) {
            return null;
        }
        MethodTypeDesc type = MethodTypeDesc.ofDescriptor(lambda.descriptor());
        int params = type.parameterCount();
        if (params == 0) {
            return null;
        }
        int[] slotToParam = new int[256];
        Arrays.fill(slotToParam, -1);
        int slot = 0;
        for (int i = 0; i < params && slot < slotToParam.length; i++) {
            slotToParam[slot] = i;
            String descriptor = type.parameterType(i).descriptorString();
            slot += descriptor.equals("J") || descriptor.equals("D") ? 2 : 1;
        }
        int input = params - 1;
        CodeModel code = method.code().get();
        List<CodeElement> elements = new ArrayList<>();
        code.forEach(elements::add);

        Double min = null;
        Double max = null;
        boolean minExclusive = false;
        boolean maxExclusive = false;
        Deque<Item> stack = new ArrayDeque<>();
        for (CodeElement element : elements) {
            switch (element) {
                case LoadInstruction load -> {
                    int index = load.slot() < slotToParam.length ? slotToParam[load.slot()] : -1;
                    stack.push(index >= 0 ? new Param(index) : OTHER);
                }
                case ConstantInstruction constant -> stack.push(
                        constant.constantValue() instanceof Number number ? new Constant(number) : OTHER);
                case InvokeInstruction invoke -> invoke(invoke, stack);
                case OperatorInstruction operator -> {
                    switch (operator.opcode()) {
                        case FCMPL, FCMPG, DCMPL, DCMPG, LCMP -> {
                            Item right = pop(stack);
                            Item left = pop(stack);
                            stack.push(new Compare(left, right));
                        }
                        default -> stack.clear();
                    }
                }
                case BranchInstruction branch -> {
                    Opcode opcode = branch.opcode();
                    Compare compare = null;
                    String op = null;
                    switch (opcode) {
                        case IFLT, IFLE, IFGT, IFGE -> {
                            if (pop(stack) instanceof Compare c) {
                                compare = c;
                            }
                            op = opcode.name().substring(2).toLowerCase(Locale.ROOT);
                        }
                        case IF_ICMPLT, IF_ICMPLE, IF_ICMPGT, IF_ICMPGE -> {
                            Item right = pop(stack);
                            Item left = pop(stack);
                            compare = new Compare(left, right);
                            op = opcode.name().substring("IF_ICMP".length()).toLowerCase(Locale.ROOT);
                        }
                        default -> stack.clear();
                    }
                    if (compare == null) {
                        continue;
                    }
                    Double bound;
                    if (isParam(compare.left(), input)) {
                        bound = bound(compare.right(), captured, input);
                    } else if (isParam(compare.right(), input)) {
                        bound = bound(compare.left(), captured, input);
                        op = swap(op);
                    } else {
                        continue;
                    }
                    Boolean jumpFails = leadsToError(elements, branch.target());
                    if (bound == null || jumpFails == null) {
                        continue;
                    }
                    String passes = jumpFails ? negate(op) : op;
                    switch (passes) {
                        case "ge" -> {
                            min = bound;
                            minExclusive = false;
                        }
                        case "gt" -> {
                            min = bound;
                            minExclusive = true;
                        }
                        case "le" -> {
                            max = bound;
                            maxExclusive = false;
                        }
                        case "lt" -> {
                            max = bound;
                            maxExclusive = true;
                        }
                        default -> {
                        }
                    }
                }
                case Instruction _ -> stack.clear();
                default -> {
                }
            }
        }
        if (min == null && max == null) {
            return null;
        }
        return new NumberRange(integer, min, minExclusive, max, maxExclusive);
    }

    /** Applies a call to the stack: comparisons and boxing are kept, anything else is an unknown result. */
    private static void invoke(InvokeInstruction invoke, Deque<Item> stack) {
        String name = invoke.name().stringValue();
        MethodTypeDesc type = invoke.typeSymbol();
        boolean instance = invoke.opcode() != Opcode.INVOKESTATIC;
        int args = type.parameterCount();
        if (name.equals("compareTo") && instance && args == 1) {
            Item right = pop(stack);
            Item left = pop(stack);
            stack.push(new Compare(left, right));
            return;
        }
        if (name.equals("compare") && !instance && args == 2) {
            Item right = pop(stack);
            Item left = pop(stack);
            stack.push(new Compare(left, right));
            return;
        }
        boolean boxing = (name.equals("valueOf") && !instance && args == 1)
                || (name.endsWith("Value") && instance && args == 0);
        if (boxing) {
            // Integer.valueOf(x), x.intValue(): the same value
            return;
        }
        for (int i = 0; i < args + (instance ? 1 : 0); i++) {
            pop(stack);
        }
        if (!type.returnType().descriptorString().equals("V")) {
            stack.push(OTHER);
        }
    }

    private static Item pop(Deque<Item> stack) {
        return stack.isEmpty() ? OTHER : stack.pop();
    }

    private static boolean isParam(Item item, int index) {
        return item instanceof Param(int i) && i == index;
    }

    /** The number a bound stands for: a captured constant or a constant in the code. */
    private static Double bound(Item item, List<Value> captured, int input) {
        return switch (item) {
            case Constant(Number value) -> value.doubleValue();
            case Param(int index) when index != input && index < captured.size()
                    && captured.get(index) instanceof Value.Const(Number value) -> value.doubleValue();
            default -> null;
        };
    }

    /** {@code bound op value} as {@code value op' bound}. */
    private static String swap(String op) {
        return switch (op) {
            case "lt" -> "gt";
            case "le" -> "ge";
            case "gt" -> "lt";
            case "ge" -> "le";
            default -> op;
        };
    }

    private static String negate(String op) {
        return switch (op) {
            case "lt" -> "ge";
            case "le" -> "gt";
            case "gt" -> "le";
            case "ge" -> "lt";
            default -> op;
        };
    }

    /**
     * Whether the code at {@code target} fails the value: true when it reaches {@code DataResult.error} before
     * {@code DataResult.success}, false the other way round, null when it reaches neither.
     */
    private static Boolean leadsToError(List<CodeElement> elements, Label target) {
        int at = -1;
        for (int i = 0; i < elements.size(); i++) {
            if (elements.get(i) instanceof LabelTarget label && label.label().equals(target)) {
                at = i;
                break;
            }
        }
        if (at < 0) {
            return null;
        }
        for (int i = at; i < elements.size(); i++) {
            if (elements.get(i) instanceof InvokeInstruction invoke
                    && invoke.owner().asInternalName().equals(DATA_RESULT)) {
                String name = invoke.name().stringValue();
                if (name.equals("error")) {
                    return true;
                }
                if (name.equals("success")) {
                    return false;
                }
            }
            if (elements.get(i) instanceof ReturnInstruction) {
                return null;
            }
        }
        return null;
    }
}
