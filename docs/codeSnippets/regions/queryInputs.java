final InputDef<String, String> source = InputDef.of("source");
final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(source, "main.cfg", "answer = 42")
        .build();
return evaluator.inputOrNull(source, "main.cfg");
