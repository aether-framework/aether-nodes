final int[] range = {-1, -1};
final DocPrintListener listener = new DocPrintListener() {
    @Override
    public void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
        range[0] = position.offset();
    }

    @Override
    public void exit(@NotNull final Object annotation, @NotNull final PrintPosition position) {
        range[1] = position.offset();
    }
};
final Doc assignment = Docs.concat(
        Docs.text("x = "), Docs.annotated("value", Docs.text("42")), Docs.text(";"));
final StringBuilder output = new StringBuilder();
DocPrinter.defaults().print(assignment, output, 0, listener, Cancellation.NONE);
return output + " value " + range[0] + ".." + range[1];
