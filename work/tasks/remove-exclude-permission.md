# Удаление исключения статистики через права

**Сделано.**
- Paper `StatsListener`: удалены константа `lumonastats.exclude` и все проверки `isExcluded()` — события блоков, смертей, убийств, дистанции и достижений учитываются для всех игроков.
- Velocity `ProxySessionListener`: удалены проверки `Permissions.EXCLUDE` при входе и смене сервера; из `Permissions` удалена константа `EXCLUDE`, осталось только `lumonastats.admin`.
- README обновлён: исключение игроков по правам не поддерживается.

**Проверено.**
- `mvn clean verify` по корню `LumonaStats` — BUILD SUCCESS, тесты зелёные.
- Jar-файлы: `paper/target/LumonaStats-1.0.0.jar`, `velocity/target/LumonaStatsVelocity-1.0.0.jar`.

**Осталось.**
- Заменить оба jar на Paper и Velocity, перезапустить серверы.
