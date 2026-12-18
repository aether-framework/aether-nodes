final InstructionSet<DemoInst> instructions = new InstructionSet<>() {
    @Override
    public int resultCount(@NotNull final DemoInst instruction) {
        return switch (instruction) {
            case DemoInst.Literal _, DemoInst.Add _ -> 1;
            case DemoInst.Jump _, DemoInst.Branch _, DemoInst.Return _ -> 0;
        };
    }

    @NotNull
    @Unmodifiable
    @Override
    public List<ValueId> operands(@NotNull final DemoInst instruction) {
        return switch (instruction) {
            case DemoInst.Add(final ValueId left, final ValueId right) -> List.of(left, right);
            case DemoInst.Branch(final ValueId condition, _, _) -> List.of(condition);
            case DemoInst.Return(final ValueId value) -> List.of(value);
            case DemoInst.Literal _, DemoInst.Jump _ -> List.of();
        };
    }

    @Override
    public boolean isTerminator(@NotNull final DemoInst instruction) {
        return instruction instanceof DemoInst.Jump
                || instruction instanceof DemoInst.Branch
                || instruction instanceof DemoInst.Return;
    }

    @NotNull
    @Unmodifiable
    @Override
    public List<BlockCall> successors(@NotNull final DemoInst instruction) {
        return switch (instruction) {
            case DemoInst.Jump(final BlockCall target) -> List.of(target);
            case DemoInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
                    List.of(whenTrue, whenFalse);
            case DemoInst.Literal _, DemoInst.Add _, DemoInst.Return _ -> List.of();
        };
    }

    @NotNull
    @Override
    public DemoInst mapValues(@NotNull final DemoInst instruction,
            @NotNull final UnaryOperator<ValueId> mapping) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(mapping, "mapping");
        return switch (instruction) {
            case DemoInst.Literal _ -> instruction;
            case DemoInst.Add(final ValueId left, final ValueId right) -> {
                final ValueId mappedLeft = Objects.requireNonNull(
                        mapping.apply(left),
                        "mapped left");
                final ValueId mappedRight = Objects.requireNonNull(
                        mapping.apply(right),
                        "mapped right");
                yield mappedLeft.equals(left) && mappedRight.equals(right)
                        ? instruction
                        : new DemoInst.Add(mappedLeft, mappedRight);
            }
            case DemoInst.Jump(final BlockCall target) -> {
                final ArrayList<ValueId> arguments = new ArrayList<>(target.arguments().size());
                boolean changed = false;
                for (final ValueId argument : target.arguments()) {
                    final ValueId mapped = Objects.requireNonNull(
                            mapping.apply(argument),
                            "mapped argument");
                    arguments.add(mapped);
                    changed |= !mapped.equals(argument);
                }
                yield changed
                        ? new DemoInst.Jump(new BlockCall(target.target(), arguments))
                        : instruction;
            }
            case DemoInst.Branch(final ValueId condition,
                    final BlockCall whenTrue,
                    final BlockCall whenFalse) -> {
                final ValueId mappedCondition = Objects.requireNonNull(
                        mapping.apply(condition),
                        "mapped condition");
                final ArrayList<ValueId> trueArguments = new ArrayList<>(whenTrue.arguments().size());
                boolean trueChanged = false;
                for (final ValueId argument : whenTrue.arguments()) {
                    final ValueId mapped = Objects.requireNonNull(
                            mapping.apply(argument),
                            "mapped true argument");
                    trueArguments.add(mapped);
                    trueChanged |= !mapped.equals(argument);
                }
                final ArrayList<ValueId> falseArguments = new ArrayList<>(whenFalse.arguments().size());
                boolean falseChanged = false;
                for (final ValueId argument : whenFalse.arguments()) {
                    final ValueId mapped = Objects.requireNonNull(
                            mapping.apply(argument),
                            "mapped false argument");
                    falseArguments.add(mapped);
                    falseChanged |= !mapped.equals(argument);
                }
                yield mappedCondition.equals(condition) && !trueChanged && !falseChanged
                        ? instruction
                        : new DemoInst.Branch(
                                mappedCondition,
                                new BlockCall(whenTrue.target(), trueArguments),
                                new BlockCall(whenFalse.target(), falseArguments));
            }
            case DemoInst.Return(final ValueId value) -> {
                final ValueId mapped = Objects.requireNonNull(
                        mapping.apply(value),
                        "mapped return");
                yield mapped.equals(value) ? instruction : new DemoInst.Return(mapped);
            }
        };
    }

    @NotNull
    @Override
    public DemoInst withSuccessors(@NotNull final DemoInst instruction,
            @NotNull @Unmodifiable final List<BlockCall> successors) {
        final List<BlockCall> calls = List.copyOf(successors);
        return switch (instruction) {
            case DemoInst.Jump _ -> {
                if (calls.size() != 1) {
                    throw new IllegalArgumentException("jump requires one successor");
                }
                yield new DemoInst.Jump(calls.getFirst());
            }
            case DemoInst.Branch(final ValueId condition, _, _) -> {
                if (calls.size() != 2) {
                    throw new IllegalArgumentException("branch requires two successors");
                }
                yield new DemoInst.Branch(condition, calls.get(0), calls.get(1));
            }
            case DemoInst.Literal _, DemoInst.Add _, DemoInst.Return _ ->
                    throw new IllegalArgumentException("instruction has no successors");
        };
    }
};
return instructions.resultCount(new DemoInst.Literal(42));
