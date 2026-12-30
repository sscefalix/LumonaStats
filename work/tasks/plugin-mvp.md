# Реализация плагина LumonaStats (MVP)

**Сделано.**
- Создан Maven-проект `LumonaStats` с модулями `common`, `paper`, `velocity`.
- `common`: модели `PlayerStats`, `OnlinePlayerInfo`, `ServerOnlineInfo`, `LeaderboardEntry`, `StatsMetric` и тесты.
- `paper`: плагин `LumonaStats` (Paper/Leaf 26.3+, LumonaEngine 1.0.13): сбор блоков, смертей, киллов игроков/мобов, дистанции, достижений; батч-инкременты в PostgreSQL `lumonastats_*`; конфиг, сообщения, команды, тесты.
- `velocity`: плагин `LumonaStatsVelocity` (Velocity 4.4.1+, LumonaEngineVelocity 1.0.5, namespace `lumonastats` для SQL-таблиц): онлайн со скинами, сессии/время/дни/серии по Москве, восстановление после сбоя, лидерборды с TTL-кэшем, синхронизация, события сессий, RPC-эндпоинты на серверных каналах без pluginname — `velocity:request/stats/online`, `velocity:request/stats/player`, `velocity:request/stats/leaderboard`, `velocity:request/stats/sync`, события `velocity:events/session/join|leave`, команды, конфиг, тесты.
- Paper-плагин собирается как `LumonaStats-1.0.0.jar`, Velocity-плагин — как `LumonaStatsVelocity-1.0.0.jar`.
- Соблюдены инструкции движков: регистрация только в `onStartup`, пакеты по ролям, права `lumonastats.*`, конфиги/Lang из кода, SQL через namespaced-хранилище, RPC-ошибки кодами, без CTE/кавычек в SQL.
- Учтены особенности движков: `Lang` в Paper `final` (обёртка с композицией), обход бага rewriter для `ON CONFLICT DO UPDATE` через псевдоним и комментарий, выравнивание имён индексов между Paper и Velocity.

**Проверено.**
- `mvn clean verify` по корню: BUILD SUCCESS, 62 теста (3 common + 18 paper + 41 velocity), 0 ошибок.
- В jar попадают только классы плагина и `common`; Paper/Velocity API, движки, SkinsRestorer, SLF4J и Gson не зашиты.
- `velocity-plugin.json` сгенерирован annotation processor; `paper-plugin.yml` отфильтрован.

**Осталось.**
- Проверить на реальном Paper/Velocity с PostgreSQL и Redis.
- После установки плагина перевести сайт и бота на новые RPC-каналы.
