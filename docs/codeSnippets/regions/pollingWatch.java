final WatchOptions polling = WatchOptions.defaults()
        .withChangeSource(() -> ChangeSource.polling(Duration.ofSeconds(1)));
