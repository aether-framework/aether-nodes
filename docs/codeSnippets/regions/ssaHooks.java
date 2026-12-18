final Map<String, ValueId> undefined = new HashMap<>();
final SsaHooks<String, DemoInst> hooks = (variable, block, graph) -> {
    final ValueId cached = undefined.get(variable);
    if (cached != null) {
        return cached;
    }
    final DemoInst.Literal zero = new DemoInst.Literal(0);
    final List<InstId> entryInstructions = graph.instructions(graph.entry());
    final InstId instruction = entryInstructions.isEmpty()
            ? graph.append(graph.entry(), zero)
            : graph.insertBefore(entryInstructions.getFirst(), zero);
    final ValueId value = graph.result(instruction);
    undefined.put(variable, value);
    return value;
};
return hooks.undefined("missing", cfg.entry(), cfg).index();
