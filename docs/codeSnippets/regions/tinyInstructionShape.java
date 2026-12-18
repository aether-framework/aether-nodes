@NotNull
@Unmodifiable
@Override
public List<ValueId> operands(@NotNull final Inst instruction) {
    Objects.requireNonNull(instruction, "instruction");
    return switch (instruction) {
        case Const _ -> List.of();
        case Arith arithmetic -> List.of(arithmetic.left(), arithmetic.right());
        case CallInst call -> call.arguments();
        case Ret ret -> List.of(ret.value());
    };
}

@Override
public boolean isTerminator(@NotNull final Inst instruction) {
    Objects.requireNonNull(instruction, "instruction");
    return instruction instanceof Ret;
}

@NotNull
@Unmodifiable
@Override
public List<BlockCall> successors(@NotNull final Inst instruction) {
    Objects.requireNonNull(instruction, "instruction");
    return List.of();
}
