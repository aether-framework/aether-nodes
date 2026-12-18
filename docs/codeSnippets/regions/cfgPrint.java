final InstructionPrinter<DemoInst> printer = (instruction, names, out) -> {
    switch (instruction) {
        case DemoInst.Literal(final long literal) -> out.append("literal ").append(literal);
        case DemoInst.Add(final ValueId left, final ValueId right) ->
                out.append("add ").append(names.apply(left)).append(", ").append(names.apply(right));
        case DemoInst.Jump(final BlockCall target) -> out.append("jump ").append(target.target());
        case DemoInst.Branch(final ValueId condition, _, _) ->
                out.append("branch ").append(names.apply(condition));
        case DemoInst.Return(final ValueId returned) ->
                out.append("return ").append(names.apply(returned));
    }
};
return CfgPrinter.toString(cfg, printer);
