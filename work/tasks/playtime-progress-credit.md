# Начисление времени игры во время сессии

**Сделано.**
- `SessionService` ведёт `creditedSeconds` у открытой сессии и на каждом heartbeat/flush начисляет в БД только новые секунды: `players.playtime_seconds += delta`, `sessions.duration_seconds = elapsed`, `revision++` и запись в `changes` при положительной дельте.
- При закрытии сессии (`quit`/`shutdown`/`reconnect`) дописывается только остаток `duration - creditedSeconds`; `sessions.duration_seconds` получает полную длительность.
- Восстановление после краша и закрытие старых открытых сессий при повторном входе учитывают уже начисленную `sessions.duration_seconds` и добавляют только остаток — двойного начисления нет.
- `StatsService` для онлайн-игрока добавляет к `playtime_seconds` только ещё не начисленные секунды (`elapsed - creditedSeconds`), чтобы избежать двойного счёта в RPC.
- Обновлены `FakeStatsStore` и тесты; README дополнен.

**Проверено.**
- `mvn clean verify` по корню `LumonaStats` — BUILD SUCCESS (44 velocity, 18 paper, 3 common теста).

**Осталось.**
- Заменить `LumonaStatsVelocity-1.0.0.jar` на Velocity и перезапустить прокси.
