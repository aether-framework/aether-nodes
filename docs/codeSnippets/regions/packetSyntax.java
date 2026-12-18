record Field(@NotNull Name type, @NotNull Span typeSpan, @NotNull Name name, @NotNull Span nameSpan)
        implements Symbol {

    @NotNull
    @Override
    public Namespace namespace() {
        return Ns.FIELD;
    }
}

record Layout(@NotNull Name name, @NotNull Span nameSpan, boolean packet, int packetId, @NotNull Span idSpan,
              @NotNull List<Field> fields) implements Symbol {

    @SuppressWarnings("RequireJavadocComplete")
    Layout {
        fields = List.copyOf(fields);
    }

    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof Layout layout
                && this.name.equals(layout.name)
                && this.nameSpan.equals(layout.nameSpan));
    }

    @Override
    public int hashCode() {
        return 31 * this.name.hashCode() + this.nameSpan.hashCode();
    }

    @NotNull
    @Override
    public Namespace namespace() {
        return Ns.TYPE;
    }
}
