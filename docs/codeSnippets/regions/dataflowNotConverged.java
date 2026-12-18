final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
cfg.append(cfg.entry(), new DemoInst.Jump(new BlockCall(cfg.entry(), List.of())));
final DataflowAnalysis<DemoInst, Integer> counter = new DataflowAnalysis<>() {
    @NotNull
    @Override
    public String name() {
        return "counter";
    }

    @NotNull
    @Override
    public Direction direction() {
        return Direction.FORWARD;
    }

    @NotNull
    @Override
    public Integer bottom() {
        return 0;
    }

    @NotNull
    @Override
    public Integer boundary() {
        return 0;
    }

    @NotNull
    @Override
    public Integer join(@NotNull final Integer left, @NotNull final Integer right) {
        return Math.max(left, right);
    }

    @NotNull
    @Override
    public Integer transfer(@NotNull final Cfg<DemoInst> graph,
            @NotNull final InstId instruction,
            @NotNull final Integer state) {
        return state + 1;
    }
};
final DataflowResult<Integer> result = DataflowSolver.solve(
        cfg,
        counter,
        DataflowOptions.defaults().withMaxBlockVisits(3));
final Diagnostics diagnostics = Diagnostics.create();
final boolean reported = result.reportIfNotConverged(diagnostics, "counter", "demo");
diagnostics.finish();
return reported;
