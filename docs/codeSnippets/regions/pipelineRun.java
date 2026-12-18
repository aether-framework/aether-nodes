final Pipeline<String, Integer> pipeline = Pipeline
        .<String, String>start("trim", (context, input) -> input.trim())
        .then("length", (context, input) -> input.length());
final PipelineResult<Integer> result = pipeline.run("  source  ");
return result.isCompleted() ? result.output() : -1;
