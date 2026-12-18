private record LineCountParams(@NotNull String uri) {
    @NotNull
    private static final JsonCodec<LineCountParams> CODEC = new JsonCodec<>() {
        @NotNull
        @Override
        public JsonValue encode(@NotNull final LineCountParams value) {
            return JsonObject.builder().put("uri", value.uri()).build();
        }

        @NotNull
        @Override
        public LineCountParams decode(@NotNull final JsonValue json) {
            final JsonObject object = JsonFields.requireObject(json);
            return new LineCountParams(JsonFields.require(object, "uri", JsonCodecs.STRING));
        }
    };

    @SuppressWarnings("RequireJavadocComplete")
    private LineCountParams {
        Objects.requireNonNull(uri, "uri");
    }
}
