@NotNull
private static final InstructionPrinter<Inst> LOOP_PRINTER = (instruction, valueName, out) -> {
    switch (instruction) {
        case Const constant -> out.append("const ").append(constant.value());
        case Add add -> out.append("add ").append(valueName.apply(add.left()))
                .append(", ").append(valueName.apply(add.right()));
        case Less less -> out.append("less ").append(valueName.apply(less.left()))
                .append(", ").append(valueName.apply(less.right()));
        case Undef _ -> out.append("undef");
        case Jump jump -> out.append("jump ").append(formatCall(jump.target(), valueName));
        case Branch branch -> out.append("branch ").append(valueName.apply(branch.condition()))
                .append(", ").append(formatCall(branch.then(), valueName))
                .append(", ").append(formatCall(branch.otherwise(), valueName));
        case Switch select -> {
            final StringJoiner targets = new StringJoiner(", ");
            select.targets().forEach(target -> targets.add(formatCall(target, valueName)));
            out.append("switch ").append(valueName.apply(select.selector()))
                    .append(", ").append(targets.toString());
        }
        case Return result -> out.append("return ").append(valueName.apply(result.value()));
    }
};

@NotNull
public static String dump(@NotNull final Cfg<Inst> cfg) {
    return CfgPrinter.toString(Objects.requireNonNull(cfg, "cfg"), LOOP_PRINTER);
}
