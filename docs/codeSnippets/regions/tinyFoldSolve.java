final DataflowOptions options = DataflowOptions.defaults()
        .withCancellation(context.cancellation())
        .withInstructionStates(true);
final DataflowResult<Map<ValueId, Flat<Long>>> result =
        DataflowSolver.solve(function.cfg(), new ConstProp(), options);
result.reportIfNotConverged(context.diagnostics(), "constant propagation", function.name());
