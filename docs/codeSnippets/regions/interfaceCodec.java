final InterfaceCodec<java.util.SortedMap<String, String>> codec = new InterfaceCodec<>() {
    @Override
    public void write(@NotNull final java.util.SortedMap<String, String> value,
            @NotNull final InterfaceWriter out) {
        out.beginField("entries");
        out.writeSequence(value.sequencedEntrySet(), (writer, entry) -> {
            writer.writeString(entry.getKey());
            writer.writeString(entry.getValue());
        });
    }

    @NotNull
    @Override
    public java.util.SortedMap<String, String> read(@NotNull final InterfaceReader in) {
        in.expectField("entries");
        final java.util.SortedMap<String, String> result = new java.util.TreeMap<>();
        for (final java.util.Map.Entry<String, String> entry : in.readSequence(
                reader -> java.util.Map.entry(reader.readString(), reader.readString()))) {
            result.put(entry.getKey(), entry.getValue());
        }
        return java.util.Collections.unmodifiableSortedMap(result);
    }

    @Override
    public int formatVersion() {
        return 1;
    }
};
return codec;
