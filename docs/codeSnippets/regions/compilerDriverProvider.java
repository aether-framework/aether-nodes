public static final class CalcProvider implements CompilerDriverProvider {
    public CalcProvider() {
    }

    @Override
    public String language() {
        return "calc";
    }

    @Override
    public CompilerDriver create() {
        return createCalcDriver();
    }
}
