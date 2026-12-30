# LumonaStats

RPC-плагин статистики Lumona SMP: Paper-сборщик игровых счётчиков и Velocity-шлюз онлайна, сессий, статистики и лидербордов.

Состоит из трёх Maven-модулей:

- `common` — общие модели (`PlayerStats`, `OnlinePlayerInfo`, `ServerOnlineInfo`, `LeaderboardEntry`) и enum метрик `StatsMetric`.
- `paper` — плагин для Paper/Leaf `LumonaStats`, собирает игровые счётчики и пишет инкременты в PostgreSQL.
- `velocity` — плагин для Velocity `LumonaStatsVelocity` (namespace `lumonastats`), ведёт сетевые сессии/время/дни/серии, отдаёт онлайн и RPC-эндпоинты.

Полное ТЗ: `C:\Lumora\web2\docs\LUMONA_STATS_RPC_SPEC.md`.

## Требования

- Java 25, Maven 3.9+.
- Paper/Leaf 26.3+ и `LumonaEngine` 1.0.13+.
- Velocity 4.4.1+ и `LumonaEngineVelocity` 1.0.5+.
- PostgreSQL — общая база для Paper- и Velocity-модулей (`storage.sql.enabled: true` в ядрах движков).
- Redis — для RPC Velocity-модуля (`storage.redis.enabled: true`, `storage.redis.servername: velocity`).
- Опционально SkinsRestorer 15.x на Velocity (без него скины берутся из GameProfile).

## Сборка

```bash
mvn clean verify
```

Артефакты:

- `paper/target/LumonaStats-1.0.0.jar`
- `velocity/target/LumonaStatsVelocity-1.0.0.jar`

Классы `common` включаются в оба jar; API движков и Paper/Velocity API имеют scope `provided`.

## Установка

1. Установите и настройте ядра `LumonaEngine` (Paper) и `LumonaEngineVelocity` (Velocity) на одну PostgreSQL-базу.
2. Положите `LumonaStats-1.0.0.jar` в `plugins/` каждого Paper-сервера, `LumonaStatsVelocity-1.0.0.jar` — в `plugins/` Velocity.
3. Настройте `config.yml` модулей (генерируются при первом запуске):

Paper (`plugins/LumonaStats/config.yml`):

```yaml
server-name: main
stats:
  blocks: true
  deaths: true
  kills: true
  distance: true
  advancements: true
  ignored-entities:
    - ARMOR_STAND
  ignored-advancement-prefixes:
    - minecraft:recipes/
  distance-statistics:
    - WALK_ONE_CM
    - SPRINT_ONE_CM
    - SWIM_ONE_CM
    - FLY_ONE_CM
    - AVIATE_ONE_CM
storage:
  flush-interval-seconds: 30
```

Velocity (`plugins/lumonastatsvelocity/config.yml`):

```yaml
proxy-name: velocity
storage:
  heartbeat-seconds: 30
  heartbeat-save-interval-seconds: 30
  session-retention-days: 90
  changes-retention-days: 30
  cleanup-interval-minutes: 60
leaderboard:
  cache-ttl-seconds: 15
  default-limit: 10
  max-limit: 100
sync:
  default-limit: 50
  max-limit: 200
afk:
  timeout-seconds: 0
```

4. Выполните `/engine reload` и `/enginevelocity reload` (или перезапустите серверы).

## RPC

SQL-таблицы используют общий namespace `lumonastats` (`lumonastats_*`). RPC-каналы серверные, без имени плагина: `<servername>:<endpoint>` (при `servername: velocity` — `velocity:request/...`).

| Канал | Запрос → ответ | Назначение |
|---|---|---|
| `request/stats/online` | `OnlineRequest` → `OnlineResponse` | Онлайн, скины, серверы |
| `request/stats/player` | `PlayerStatsRequest(player)` → `PlayerStatsResponse` | Статистика игрока по нику или UUID |
| `request/stats/leaderboard` | `LeaderboardRequest(metric, limit, offset)` → `LeaderboardResponse` | Топ по метрике |
| `request/stats/sync` | `StatsSyncRequest(cursor, limit)` → `StatsSyncResponse` | Курсорная синхронизация изменений |
| `events/session/join` | `SessionJoinEvent` | Вход игрока на прокси |
| `events/session/leave` | `SessionLeaveEvent` | Выход игрока с прокси |

Полные каналы при `servername: velocity`: `velocity:request/stats/online`, `velocity:request/stats/player`, `velocity:request/stats/leaderboard`, `velocity:request/stats/sync`, `velocity:events/session/join`, `velocity:events/session/leave`.

Метрики `request/stats/leaderboard`: `playtime`, `player_kills`, `mob_kills`, `deaths`, `blocks_mined`, `blocks_placed`, `distance`, `active_days`, `streak`, `advancements`.

`value` в лидерборде: секунды для `playtime`, метры для `distance`, штуки/дни для остальных.

Ошибки RPC возвращаются в поле `error` кодом: `INVALID_REQUEST`, `UNKNOWN_METRIC`, `STORAGE_DISABLED`, `INTERNAL_ERROR`.

Пример сырого RPC-запроса (каналы серверные, без namespace плагина):

```python
import json
import uuid

import redis

r = redis.Redis.from_url(REDIS_URL, decode_responses=True)
reply_to = f"site:reply:{uuid.uuid4()}"
pubsub = r.pubsub()
pubsub.subscribe(reply_to)
r.publish("velocity:request/stats/online", json.dumps({
    "id": str(uuid.uuid4()),
    "reply_to": reply_to,
    "payload": "{}",
}))
```

## Команды и права

Корневая команда: `/lumonastats` (алиасы `/lstats`, `/lumorpcstats`). Право администратора: `lumonastats.admin`. Игроки учитываются независимо от прав (исключение по правам не поддерживается).

| Команда | Назначение |
|---|---|
| `/lumonastats info` | Версия, настройки, статус хранилищ, очередь/сессии |
| `/lumonastats stats <player>` | Текущие агрегаты игрока из БД |
| `/lumonastats leaderboard <metric> [limit]` | Проверка топа (Velocity) |
| `/lumonastats flush` | Принудительная запись данных |
| `/lumonastats reset <player> [counters\|time\|all]` | Сброс счётчиков/времени с записью в лог |
| `/lumonastats reload` | Перезагрузка ресурсов модуля |

## База данных

Таблицы с префиксом `lumonastats_` (движок добавляет префикс автоматически):

- `players` — агрегированная статистика игрока по UUID; `playtime_seconds` пополняется на каждом heartbeat открытой сессии (`storage.heartbeat-save-interval-seconds`), а при выходе/выгрузке/краше дописывается только оставшееся время; RPC для онлайн-игрока добавляет ещё не начисленные секунды;
- `sessions` — сессии входа/выхода/смены сервера (`duration_seconds` у открытой сессии — уже начисленная длительность, после закрытия — полная);
- `changes` — журнал изменений для `request/stats/sync`;
- `advancements` — уникальные достижения игрока.

## Тесты

```bash
mvn verify
```

Тесты JUnit 5 не требуют запуска Minecraft-сервера, Velocity, PostgreSQL или Redis.
