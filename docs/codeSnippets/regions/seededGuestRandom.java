final GuestRandom longs = GuestRandom.seeded(42L);
final GuestRandom derived = GuestRandom.seeded(42L);
return longs.nextLong() + " " + derived.nextInt(10) + " " + derived.nextDouble();
