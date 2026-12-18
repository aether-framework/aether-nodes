@NotNull
@Override
public Map<ValueId, Flat<Long>> transfer(@NotNull final Cfg<Inst> cfg,
                                         @NotNull final InstId instruction,
                                         @NotNull final Map<ValueId, Flat<Long>> state) {
    final Inst value = cfg.instruction(instruction);
    if (value instanceof Jump || value instanceof Branch
            || value instanceof Switch || value instanceof Return) {
        return state;
    }
    final ValueId result = cfg.result(instruction);
    final Flat<Long> fact = switch (value) {
        case Const constant -> Flat.known(constant.value());
        case Undef _ -> Flat.known(0L);
        case Add add -> add(fact(state, add.left()), fact(state, add.right()));
        case Less _ -> Flat.top();
        default -> throw new IllegalStateException("unexpected value instruction " + value);
    };
    return withFact(state, result, fact);
}
