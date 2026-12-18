final DataflowAnalysis<DemoInst, DenseBits> liveness = new DataflowAnalysis<>() {
    @NotNull
    @Override
    public String name() {
        return "liveness";
    }

    @NotNull
    @Override
    public Direction direction() {
        return Direction.BACKWARD;
    }

    @NotNull
    @Override
    public DenseBits bottom() {
        return DenseBits.empty();
    }

    @NotNull
    @Override
    public DenseBits boundary() {
        return DenseBits.empty();
    }

    @NotNull
    @Override
    public DenseBits join(@NotNull final DenseBits left, @NotNull final DenseBits right) {
        return left.union(right);
    }

    @NotNull
    @Override
    public DenseBits transfer(@NotNull final Cfg<DemoInst> cfg,
            @NotNull final InstId instruction,
            @NotNull final DenseBits state) {
        DenseBits live = state;
        for (final ValueId result : cfg.results(instruction)) {
            live = live.without(result.index());
        }
        for (final ValueId operand : cfg.instructionSet().operands(cfg.instruction(instruction))) {
            live = live.with(operand.index());
        }
        return live;
    }

    @NotNull
    @Override
    public DenseBits atBlockStart(@NotNull final Cfg<DemoInst> cfg,
            @NotNull final BlockId block,
            @NotNull final DenseBits state) {
        DenseBits live = state;
        for (final ValueId parameter : cfg.parameters(block)) {
            live = live.without(parameter.index());
        }
        return live;
    }
};
final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
final ValueId parameter = cfg.addParameter(cfg.entry());
final InstId returned = cfg.append(cfg.entry(), new DemoInst.Return(parameter));
final DataflowOptions options = DataflowOptions.defaults().withInstructionStates(true);
return DataflowSolver.solve(cfg, liveness, options).beforeInstruction(returned).cardinality();
