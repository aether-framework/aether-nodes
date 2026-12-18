final AnalysisSet types = AnalysisSet.named("types");
final AnalysisSet symbols = AnalysisSet.named("symbols");
final Analysis<Object, Integer> analysis = new Analysis<>() {
    @NotNull
    @Override
    public String name() {
        return "typed-symbols";
    }

    @NotNull
    @Override
    public Integer compute(@NotNull final AnalysisContext<Object> context,
            @NotNull final Object unit) {
        return 1;
    }

    @NotNull
    @Override
    public Set<AnalysisSet> sets() {
        return Set.of(types, symbols);
    }
};
final PreservedAnalyses preserved = PreservedAnalyses.ofSets(types)
        .and(PreservedAnalyses.ofSets(symbols));
return preserved.preserves(analysis);
