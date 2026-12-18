final QueryEvaluator evaluator = QueryEvaluator.create();
try {
    evaluator.get(CYCLIC, "root");
} catch (final QueryCycleException exception) {
    final QueryCycle cycle = exception.cycle();
    if (cycle.isCanonicalMember(cycle.head().query(), cycle.head().key())) {
        final Diagnostic diagnostic = cycle.toDiagnostic(SPAN);
        assert diagnostic.code() == PipelineCodes.QUERY_CYCLE;
    }
}
