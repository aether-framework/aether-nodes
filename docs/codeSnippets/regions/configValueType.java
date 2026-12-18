final ValueType pairOfStrings = new ValueType() {
    @Override
    @NotNull
    public String describe() {
        return "pair of strings";
    }

    @Override
    public boolean check(@NotNull final ConfigValue value,
            @NotNull final CheckContext context
    ) {
        if (!(value instanceof final ListValue list) || list.elements().size() != 2) {
            context.typeMismatch(describe(), value);
            return false;
        }
        boolean valid = true;
        for (int index = 0; index < list.elements().size(); index++) {
            final ListValue.Element element = list.elements().get(index);
            valid &= context.checkNested(
                    ValueTypes.string(), element.value(),
                    context.pathText() + "[" + index + "]", element.site());
        }
        return valid;
    }
};
