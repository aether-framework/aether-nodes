public static final class Provider implements CompilerDriverProvider {

    public Provider() {
    }

    @NotNull
    @Override
    public String language() {
        return "tiny";
    }

    @NotNull
    @Override
    public CompilerDriver create() {
        return driver();
    }
}
