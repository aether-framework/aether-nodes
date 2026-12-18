@NotNull
@Blocking
static EvaluationResult<Long> evaluate(@NotNull final CalcTrees.Expr root,
                                       @NotNull final ExecutionLimits limits) {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(limits, "limits");
    return Evaluations.run(limits, context -> eval(root, context));
}
