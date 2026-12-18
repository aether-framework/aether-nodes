final JsonValue document = JsonObject.builder()
        .put("name", "Aether")
        .put("versions", JsonArray.ofInts(new int[] {1, 2}))
        .put("active", true)
        .build();
return document.toJson();
