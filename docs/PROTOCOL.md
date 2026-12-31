# Mod <-> brain protocol, version 1

WebSocket on `ws://127.0.0.1:<port>` (mod is the server). One JSON object per text frame, at most 16 KiB from the brain. Port and token are in `config/companheiro/`.

The mod refuses handshakes carrying an `Origin` header (browsers) and closes the connection (1008) unless the first message is a valid `auth`. Only one brain at a time; a newer one replaces the older.

A change that breaks compatibility increments `protocol`.

## Brain to mod

| type | fields | meaning |
|---|---|---|
| `auth` | `protocol` (1), `token` | must be first |
| `say` | `text`, `look?` (uuid), `only?` (uuid) | chat message; `look` turns the NPC; `only` sends it to that player alone and is dropped if they are offline |
| `request` | `id`, `action`, `args` | run an action on the server thread |

## Mod to brain

| type | fields | meaning |
|---|---|---|
| `hello` | `protocol`, `npcName`, `triggers[]`, `onlineMode`, `language`, `cobblemon` | answer to a valid `auth` |
| `chat` | `name`, `uuid`, `text`, `online[]` | a real player spoke. Identity comes from the server |
| `stop` | `name`, `uuid` | a player told the NPC to stop; the mod already obeyed |
| `response` | `id`, `ok`, `text`, `data?` | result of a `request` |

## Actions

| action | args | notes |
|---|---|---|
| `status` | | position, players, mobs nearby, inventory, time |
| `look` | `player` or `x`,`y`,`z` | |
| `command` | `command` | runs with permission level 4; returns the output |
| `backup_begin` | | saves, flushes and pauses autosave; `data.worldDir`. Autosave resumes after 15 minutes or if the brain disconnects |
| `backup_end` | | resumes autosave |
| `server_stop` | | stops the server |

The mod trusts the authenticated brain: **who may ask for what is enforced by the brain**, from the uuid the mod reports.

## Movement and combat (added in 0.3.0 and 0.4.0, compatible with version 1)

| action | args | notes |
|---|---|---|
| `go_to` | `player`, `place`, or `x`,`y`,`z` | walks there once; `data.task` |
| `place_save` | `name`, `x?`,`y?`,`z?` | remembers a named place (default: where the NPC is, with its dimension) |
| `place_list` | | lists saved places; `data.places` |
| `place_delete` | `name` | forgets a place |
| `follow` | `player` | until stopped; `data.task` |
| `stop_moving` | | |
| `build` | `shape` (wall, platform, tower, house, bridge, blocks), `block?`, `width?`, `height?`, `length?`, `roof?`, `blocks?`, `by?` | gradual; only fills empty space (and water); `bridge` finds the water near the requester (`length` 0 = to the other bank); task reasons `built`, `built_partly`, `no_room` |
| `undo_build` | `by?`, `times?` | |
| `eat` | | error if not hungry or no food |
| `pokemon_nearby` | `filter?`, `by?` | Cobblemon only; species, level, shiny, rare, owner, position |
| `pokemon_go` | `target`, `mode?` (go, follow, point), `by?` | walk to, follow or look at |
| `pokemon_watch` | `enabled?`, `by` | chat warnings for shiny and rare, no model call |
| `pokemon_team`, `pokemon_send`, `pokemon_recall` | `species?` | the NPC's own party |
| `pokemon_battle` | `by` | friendly battle with copies of both teams |
| `pokemon_catch` | `target?`, `by?` | throws a ball; refuses owned, shiny and rare |
| `gather` | `what` (tree, looking, items or a natural block id), `count?`, `give?`, `store?`, `by?` | task reasons `done`, `nothing`, `blocked`, `no_tool` |
| `give_items` | `player`, `item?`, `count?` | only items the NPC has |
| `chest` | `action` (store, take), `item?`, `count?`, `give?`, `by?` | |
| `protect` | `player` | follows and attacks hostiles near that player |
| `clear_area` | `near?` (player), `radius?` (2-24), `type?`, `one?` | ends with `cleared`, `unreachable` or `timeout` |

The mod sends `{type:"task", task, kind, ok, reason}` when walking ends. `reason`: `arrived`, `no_path`, `stuck`, `other_dimension`, `target_left`, `gone`, `cancelled`. A newer request replaces the current one without a `task` message.
