final class RenumberNothing implements Pass<DemoFunction> {

    @NotNull
    @Override
    public String name() {
        return "renumber-nothing";
    }

    @NotNull
    @Override
    public PreservedAnalyses run(@NotNull final PassContext<DemoFunction> context,
            @NotNull final DemoFunction unit) {
        return PreservedAnalyses.all();
    }
}
