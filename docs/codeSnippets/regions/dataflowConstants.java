final DataflowAnalysis<DemoInst, Integer> constants = new DataflowAnalysis<>() {
    @NotNull
    @Override
    public String name() {
        return "constants";
    }

    @NotNull
    @Override
    public Direction direction() {
        return Direction.FORWARD;
    }

    @NotNull
    @Override
    public Integer bottom() {
        return Integer.MIN_VALUE;
    }

    @NotNull
    @Override
    public Integer boundary() {
        return Integer.MIN_VALUE;
    }

    @NotNull
    @Override
    public Integer join(@NotNull final Integer left, @NotNull final Integer right) {
        return left.equals(right) ? left : Integer.MIN_VALUE;
    }

    @NotNull
    @Override
    public Integer transfer(@NotNull final Cfg<DemoInst> cfg,
            @NotNull final InstId instruction,
            @NotNull final Integer state) {
        return cfg.instruction(instruction) instanceof DemoInst.Literal literal
                ? Math.toIntExact(literal.value())
                : state;
    }
};
final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
final ValueId value = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(42)));
cfg.append(cfg.entry(), new DemoInst.Return(value));
return DataflowSolver.solve(cfg, constants).atBlockEnd(cfg.entry());
