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
| `command` | `command` | runs with permission level 4; returns the output. With `modo_sem_trapaca=true`, item-changing commands and conservative indirect forms are refused by the mod. (`server_command` with `dry_run` is answered by the brain and never reaches the mod) |
| `backup_begin` | | saves, flushes and pauses autosave; `data.worldDir`. Autosave resumes after 15 minutes or if the brain disconnects |
| `backup_end` | | resumes autosave |
| `server_stop` | | stops the server |
| `script_run` | `code`, `args?`, `by?`, `may[]`, limits, `notify_on_end?` | starts a Lua script independently of other scripts; returns `data.task`; scripts that need the NPC's body still compete for one shared body lock |
| `script_list` | `by`, `owner`, `all?` | returns active scripts in `data.tasks` (`task`, `name`, `author`, `state`); `all=true` is owner-only |
| `script_status` | `task`, `by`, `owner` | status/output for one active script or recently finished script, scoped to its requester or owner; finished reports are retained in a bounded window |
| `script_stop` | `task?`, `by`, `owner` | stops the named script if requested by its author or owner; omitting task stops all scripts and is owner-only |

The mod trusts the authenticated brain for requester identity and the `owner` authorization bit. It also checks script ownership on status and stop actions; it never trusts a model-supplied UUID.

## World work and events (0.31.0)

| action | args | notes |
|---|---|---|
| `mine` | `y?`, `length?`, `direction?`, `by?` | staircase down to `y`, then a tunnel; without `y` resumes; `data.task` |
| `farm` | `what?`, `store?`, `by?` | harvests ripe crops, berries and apricorns within 16 blocks; `data.task` |
| `area_save` | `name`, `type` (dig, protected), `x1`,`z1`,`x2`,`z2`,`y1?`,`y2?` or `radius?`, `by?` | saved in `config/companheiro/areas.json`; the brain checks who may |
| `area_list`, `area_delete` | `name` | |

Mod to brain: `{"type":"event","kind":...,"detail":...}` with kind `apanhando`, `vida_baixa`, `inventario_cheio`, `ferramenta` or `diamante`, sent only when the state changes. The brain forwards only the kinds listed in `eventos`.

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
| `blueprint_build` | `name`, `facing?`, `x?`,`y?`,`z?`, `base?`, `occupied?`, `by?` | builds an imported blueprint gradually; on completion the task message includes `report` with wrong, missing and extra block counts (extra includes blocks in blueprint air); verification skips unloaded chunks and continues across ticks |
| `undo_build` | `by?`, `count?` (1-5, default 1; `times` is accepted too) | puts back, last block first, the blocks of the latest builds (kept in `config/companheiro/obras.json`: 5 builds, 20000 blocks, only block states, never chest contents). Only blocks still as placed, within 64 blocks of the NPC, in loaded chunks and where the terrain allows; the rest of a far build stays in the history. Error if the history is empty |
| `build_history` | `by?` | the kept builds, newest first; `data.builds`: `index`, `when` (epoch ms), `author`, `blocks`, `x`,`y`,`z` (center), `dimension`. `by` limits to that author |
| `eat` | | error if not hungry or no food |
| `entity_interact` | `id?` or `type?` (+ `radius?`, default 16, max 48), `by?` | walks to the creature and right-clicks it like a player (`interactOn`); `data.task`. Never players, the NPC, someone else's pets or non-`minecraft` creatures; checks Fabric `UseEntityCallback` |
| `entity_attack` | `id?` or `type?` (+ `radius?`), `count?` (1-20), `by?` | walks to a hostile Minecraft monster (same rule as `clear_area`) and hits it with the hand item; `data.task` |
| `mount` | `id?` or `type?` (+ `radius?`), or `x`,`y`,`z` of a seat block, `by?` | walks to the creature and rides it (`startRiding`); with `x y z` it is `use_block`; `data.task`. Walking (`go_to`, `follow`, ...) or `stop_moving` makes the NPC get off |
| `dismount` | | gets off; error if not riding |
| `equip` | `item`, `slot?` (main, off, head, chest, legs, feet) | holds the item (moved to the hotbar) or wears armor/shield; immediate |
| `use_item` | `count?` (1-16), `x?`,`y?`,`z?`, `by?` | right-click with the main-hand item (eat, throw, bucket); looks at x y z first; protected blocks refused; immediate |
| `drop` | `item`, `count?` (default 1) | throws items the NPC really has on the ground (never borrowed ones); immediate |
| `organize` | `x?`,`y?`,`z?`, `by?` | walks to a chest/barrel and stores the backpack (slots 9-35); hotbar, armor and off hand stay; `data.task` |
| `pokemon_nearby` | `filter?`, `by?` | Cobblemon only; species, level, shiny, rare, owner, position |
| `pokemon_go` | `target`, `mode?` (go, follow, point), `by?` | walk to, follow or look at |
| `pokemon_watch` | `enabled?`, `by` | chat warnings for shiny and rare, no model call |
| `pokemon_team`, `pokemon_send`, `pokemon_recall` | `species?` | the NPC's own party |
| `pokemon_battle` | `by` | friendly battle with copies of both teams |
| `pokemon_battle_stop` | `by?`, `owner?` | ends a friendly NPC battle for its participant; `owner=true` allows the verified owner to stop any NPC friendly battle |
| `pokemon_catch` | `target?`, `by?` | starts a cancellable wild battle and capture task; `data.task`; refuses owned, shiny and rare targets |
| `gather` | `what` (tree, looking, items or a natural block id), `count?`, `give?`, `store?`, `by?` | task reasons `done`, `nothing`, `blocked`, `no_tool` |
| `give_items` | `player`, `item?`, `count?` | only items the NPC has |
| `chest` | `action` (store, take), `item?`, `count?`, `give?`, `by?` | |
| `protect` | `player` | follows and attacks hostiles near that player |
| `clear_area` | `near?` (player), `radius?` (2-24), `type?`, `one?` | ends with `cleared`, `unreachable` or `timeout` |

The mod sends `{type:"task", task, kind, ok, reason, detail?}` when a task ends. `detail` is optional context with a location, a concrete cause, or a suggestion; the brain includes it in the player's result. Movement reasons include `arrived`, `no_path`, `stuck`, `other_dimension`, `target_left`, `gone`, `cancelled`. A movement replaced by another one sends `cancelled` for the old task before the new one can finish. A body action response that replaces an active script includes `data.replacedTasks` with the cancelled task numbers; the brain passes that fact to the current agent in the same tool result, without another model call. A survival flee also returns the cancelled work result so a waiting script receives the failure. `blueprint_build` may also include `report` with its verification summary. A script completion includes `kind:"script"`, its task number, `report`, and `notify` (the combined `script_run.notify_on_end` / Lua `notify_on_end()` request); each script completion is handled independently. `pokemon_catch` ends with `kind:"capture"`; its `reason` and Portuguese `report` describe the outcome (`captured`, `fled`, `fainted`, `team_down`, `no_balls`, `failed`, or `cancelled`). `pokemon_battle_stop` safely ends a friendly battle without changing either real team.

## Team care and gym guide (0.32.0)

- `pokemon_manage` `{action: heal|swap|give|take|pc|to_pc|from_pc, slot?, other?, item?}`: only the NPC's own team.
- `pokemon_gyms` `{}`: the requester's series, level cap and next key trainers (rctmod, read only).
