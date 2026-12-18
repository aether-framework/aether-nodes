final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(EDGES, "a", List.of("b"))
        .input(EDGES, "b", List.of("a", "c"))
        .input(EDGES, "c", List.of())
        .build();
final Set<String> reachable = evaluator.get(REACHABLE, "a");   // [a, b, c]
