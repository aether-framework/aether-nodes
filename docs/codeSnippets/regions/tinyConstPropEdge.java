@NotNull
@Override
public Map<ValueId, Flat<Long>> edge(@NotNull final Cfg<Inst> cfg, @NotNull final Edge edge,
                                     @NotNull final Map<ValueId, Flat<Long>> state) {
    final Inst terminator = cfg.instruction(cfg.terminator(edge.from()));
    final BlockCall call = INSTRUCTIONS.successors(terminator).get(edge.successorIndex());
    final List<ValueId> parameters = cfg.parameters(edge.to());
    Map<ValueId, Flat<Long>> result = state;
    for (int index = 0; index < parameters.size(); index++) {
        result = withFact(result, parameters.get(index), fact(state, call.arguments().get(index)));
    }
    return result;
}
