final QueryEvaluator evaluator = QueryEvaluator.create();
final int size = evaluator.get(SIZE_OF, "Node");               // 0: Node contains itself
final List<Diagnostic> reported = evaluator.accumulated(SIZE_OF, "Node", Accumulator.DIAGNOSTICS);
assert reported.size() == 1 && reported.getFirst().code() == PipelineCodes.QUERY_CYCLE;
