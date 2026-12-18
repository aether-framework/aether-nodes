final QueryEvaluator evaluator = QueryEvaluator.create();
final List<Diagnostic> diagnostics =
        evaluator.accumulated(CHECK_FILE, "main.cfg", Accumulator.DIAGNOSTICS);
return diagnostics.size();
