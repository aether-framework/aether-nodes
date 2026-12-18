final Phase<String, Integer> parse = Phase
        .<String, Integer>of("parse", (context, input) -> Integer.parseInt(input))
        .withErrorPolicy(ErrorPolicy.CONTINUE)
        .withDumper((artifact, out) -> out.append(Integer.toString(artifact)));
final Pipeline<String, Integer> pipeline = Pipeline.start(parse);
return pipeline.phaseNames().get(0);
