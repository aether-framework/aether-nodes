final JsonCodec<Level> levels = JsonCodecs.stringEnum(Level.class,
        level -> level.name().toLowerCase(Locale.ROOT));
final JsonCodec<Task> tasks = new JsonCodec<>() {
    @NotNull
    @Override
    public JsonValue encode(@NotNull final Task value) {
        Objects.requireNonNull(value, "value");
        return JsonObject.builder()
                .put("title", value.title())
                .put("level", value.level(), levels)
                .putIfNotNull("owner", value.owner(), JsonCodecs.STRING)
                .build();
    }

    @NotNull
    @Override
    public Task decode(@NotNull final JsonValue json) {
        Objects.requireNonNull(json, "json");
        final JsonObject object = JsonFields.requireObject(json);
        return new Task(
                JsonFields.require(object, "title", JsonCodecs.STRING),
                JsonFields.findOr(object, "level", levels, Level.LOW),
                JsonFields.find(object, "owner", JsonCodecs.STRING));
    }
};
final Task task = tasks.decode(Json.parse("{\"title\":\"ship\",\"owner\":null,\"extra\":1}"));
return task + " -> " + tasks.encode(task).toJson();
