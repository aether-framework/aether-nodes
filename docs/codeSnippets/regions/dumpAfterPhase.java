final StringBuilder dump = new StringBuilder();
final Phase<String, Integer> parse = Phase
        .<String, Integer>of("parse", (context, input) -> Integer.parseInt(input))
        .withDumper((artifact, out) -> out.append("parsed=").append(Integer.toString(artifact)));
final RunOptions options = RunOptions.defaults().withDumpAfter("parse", dump);
final PipelineResult<Integer> _ = Pipeline.start(parse).run("42", options);
return dump.toString();
