final JsonDecodeException failure = new JsonDecodeException("expected a number")
        .within("start")
        .within("range");
return failure.getMessage();
