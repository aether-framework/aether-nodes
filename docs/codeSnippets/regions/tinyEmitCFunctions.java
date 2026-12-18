for (final FunctionDecl function : lowered.functions()) {
    final Cfg<Inst> cfg = requireBody(function.name(), lowered);
    c.line(prototype(function, cfg) + " {").indent();
    for (final InstId id : cfg.instructions(cfg.entry())) {
        final Inst instruction = cfg.instruction(id);
        final int line = unit.text().lines().lineOf(instruction.span().start()) + 1;
        c.line(CLineDirectives.directive(line, presumedName));
        try (final MappedRegion _ = c.mapped(instruction.span())) {
            c.line(statement(cfg, id, instruction));
        }
    }
    c.dedent().line("}");
}
