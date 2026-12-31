# Ferramentas do agente e funções Lua

Referência de **tudo** que o agente pode fazer. Gerada a partir do código: as ferramentas do modelo estão em
`cerebro/src/main/java/br/companheiro/cerebro/ferramentas/Ferramentas.java` (método `lista` e auxiliares) e as funções
Lua em `mod/src/main/java/br/companheiro/mod/script/` (`Roteiro.java` lista os nomes; `Executor.java` atende cada um).
Se você mudar uma ferramenta ou função no código, atualize este arquivo.

Visão geral e fluxo: [ARQUITETURA.md](ARQUITETURA.md). Protocolo entre cérebro e mod: [PROTOCOL.md](PROTOCOL.md).

## Como a permissão funciona

Cada ferramenta nasce com uma **capacidade** (`Permissoes.Capacidade`). A cada chamada, o cérebro confere em código
(`Permissoes.pode`) se quem fez o pedido da vez tem essa capacidade; o que o modelo "acha" não conta. Sem permissão a
chamada falha com `SecurityException`. Cada pedido pode fazer no máximo 12 chamadas de ferramenta.

| Capacidade | Quem pode |
|---|---|
| `CONVERSAR`, `MOVER` | qualquer jogador |
| `CONSTRUIR`, `LIMPAR_AREA` | o dono, ou um amigo cuja identidade é confiável (servidor com `online-mode=true`, ou `admin_sem_conta_original=true`, ou o terminal do cérebro) |
| `GRAVAR_ROTEIRO` | o dono; amigos e todos conforme `quem_cria_roteiros` (padrão `amigos`) |
| `COMANDO`, `BACKUP` | só o dono (identidade confirmada) |
| `REINICIAR` | o dono; amigos ou todos conforme `quem_pode_reiniciar` (padrão `dono`) |
| `PC` | só o dono, com `permitir_pc=true`, no terminal ou no jogo com conta original |

**Confirmação ("sim").** Ações sensíveis mostram o texto exato e esperam o "sim" de quem pediu
(`seguranca/Confirmacao.java`, uma vez, dentro do prazo, só do mesmo uuid ou do terminal). Em `Ferramentas.confirmar`, o
**dono online (conta original) e o terminal não são perguntados**; a pergunta vale para os demais casos
(por exemplo, dono sem conta confirmada via `admin_sem_conta_original`, amigos que pedem reinício ou rodam roteiro de outro).
Quais ações pedem confirmação está na coluna "Observações".

## Ferramentas do modelo

Ao todo 51. As `pokemon_*` só existem com o Cobblemon instalado (`pot_cook` e `pot_take` ficam sempre na lista); `run_shell` só na sessão do dono com `permitir_pc=true`.

### Mundo e movimento

| Ferramenta | O que faz | Capacidade | Observações |
|---|---|---|---|
| `status` | onde está, quem está online, mobs por perto, inventário, hora do dia | CONVERSAR | |
| `find_blocks` | procura blocos ao redor (só chunks carregados): com `block`, os mais próximos com x y z e distância; sem, um resumo do entorno. `radius` 1-40 (padrão 16), `limit` até 100 | LIMPAR_AREA | |
| `look` | vira para um jogador ou para x y z | CONVERSAR | |
| `go_to` | anda até um jogador, um lugar salvo (`place`) ou x y z; devolve na hora e continua andando | MOVER | |
| `follow` | segue um jogador até mandarem parar | MOVER | |
| `stop_moving` | para de andar ou seguir | MOVER | |
| `protect` | fica junto de um jogador e ataca mobs hostis que chegarem | MOVER | |
| `clear_area` | mata mobs hostis ao redor de quem pediu (`radius`, `type`, `one`) | LIMPAR_AREA | |
| `eat` | come do inventário, se estiver com fome (modo sobrevivência) | MOVER | |
| `place_save` | grava um lugar com nome (sem x y z, onde o NPC está); mesmo nome substitui. Até 64 lugares, nome de até 32 caracteres `a-z 0-9 _ -` e espaço | CONSTRUIR | |
| `place_list` | lugares salvos: nome, x y z, dimensão | CONVERSAR | |
| `place_delete` | esquece um lugar | CONSTRUIR | |

### Construir e trabalhar

| Ferramenta | O que faz | Capacidade | Observações |
|---|---|---|---|
| `build` | constrói à frente de quem pediu: `wall`, `platform`, `tower`, `bridge` (sobre a água), `house` (com porta; `roof=true` só se pedirem telhado) ou `blocks` (lista `direita cima frente [id]; ...`) | CONSTRUIR | guarda o estado antigo para `undo_build` |
| `undo_build` | devolve os blocos das últimas 1-5 obras (alcance de 64 blocos do NPC) | CONSTRUIR | |
| `build_history` | últimas obras guardadas: índice (1 = última), hora, autor, quantidade de blocos, centro | CONVERSAR | |
| `gather` | quebra e coleta: `tree`, `looking` (o bloco para onde quem pediu olha), `items` (soltos no chão) ou um bloco natural; `give` entrega a quem pediu, `store` guarda no baú mais próximo | CONSTRUIR | |
| `give_items` | anda até um jogador e entrega itens que o NPC realmente tem | CONSTRUIR | |
| `chest` | guarda (`store`) ou pega (`take`) num baú ou barril: o que quem pediu olha, o mais próximo, ou o de `x y z` | CONSTRUIR | |
| `use_block` | anda até o bloco e clica com o botão direito (banco, alavanca, botão, porta, pote) | CONSTRUIR | falha se nada reage ao clique |
| `craft` | fabrica um item com o inventário do NPC; receitas maiores que 2x2 pedem mesa de trabalho a até 6 blocos | CONSTRUIR | |
| `entity_interact` | anda até uma criatura e clica nela (trocar com aldeão, tosquiar, ordenhar, selar, alimentar) | CONSTRUIR | nunca jogadores, bichos de outros jogadores nem criaturas de outros mods |
| `entity_attack` | anda até um monstro hostil do Minecraft e bate com o que tem na mão (`count` até 20) | LIMPAR_AREA | nunca jogadores, animais, aldeões, bichos de estimação nem Pokémon |
| `mount` | sobe numa criatura ou veículo (`id`, ou `type` + `radius`), ou senta num banco (`x y z`) | CONSTRUIR | |
| `dismount` | desce do que está montando | MOVER | |
| `equip` | pega um item na mão ou veste armadura/escudo (`slot`: main, off, head, chest, legs, feet) | CONSTRUIR | |
| `use_item` | usa o item da mão como um clique direito (comer, jogar bola de neve ou ovo, balde, isqueiro); `count` até 16 | CONSTRUIR | blocos protegidos são recusados; arcos não são suportados |
| `drop` | joga no chão itens que o NPC tem (`count` até 2304) | CONSTRUIR | |
| `organize` | guarda no baú tudo da mochila (menos hotbar, armadura e mão secundária) | CONSTRUIR | nada é apagado |
| `pot_cook` | cozinha no pote do Cobblemon com os ingredientes do inventário e pega o resultado (`count` até 20, `give`) | CONSTRUIR | só receitas sem forma fixa; o pote precisa de fogo |
| `pot_take` | pega o que está pronto no pote | CONSTRUIR | |

### Ferramentas de roteiro

| Ferramenta | O que faz | Capacidade | Observações |
|---|---|---|---|
| `script_run` | roda um roteiro Lua no jogo, sem gastar tokens enquanto roda: `code` (novo) ou `name` (salvo), `args` vira `arg`. Espera alguns segundos e devolve o resultado ou o erro | MOVER | cada ação do roteiro é conferida com o papel de quem mandou rodar; rodar o roteiro de outra pessoa pede "sim" a quem pode construir |
| `script_status` | se há roteiro rodando, como o último terminou, erro e saída | CONVERSAR | |
| `script_list` | roteiros salvos: nome, descrição, autor | CONVERSAR | resultado marcado como dado não confiável |
| `script_read` | código de um roteiro salvo | CONVERSAR | resultado marcado como dado não confiável |
| `script_save` | grava ou substitui um roteiro na biblioteca | GRAVAR_ROTEIRO | só o autor ou o dono troca; pede "sim" |
| `script_delete` | apaga um roteiro salvo | GRAVAR_ROTEIRO | só o autor ou o dono; pede "sim" |

As funções Lua desses roteiros estão em [Roteiros Lua](#roteiros-lua), mais abaixo.

### Cobblemon (só com o Cobblemon instalado)

| Ferramenta | O que faz | Capacidade | Observações |
|---|---|---|---|
| `pokemon_nearby` | Pokémon por perto: espécie, nível, shiny, raro, dono ou selvagem (`filter`) | CONVERSAR | |
| `pokemon_go` | vai até, segue ou aponta o Pokémon mais próximo (`mode`: go, follow, point) | MOVER | |
| `pokemon_watch` | avisa quem pediu quando um selvagem shiny ou raro aparece perto | CONVERSAR | |
| `pokemon_team` | a equipe do próprio NPC | CONVERSAR | |
| `pokemon_send` | manda para fora um Pokémon do NPC | CONSTRUIR | |
| `pokemon_recall` | recolhe os Pokémon | CONSTRUIR | |
| `pokemon_battle` | batalha amistosa entre a equipe do NPC e a de quem pediu (cópias) | CONVERSAR | |
| `pokemon_hunt` | captura selvagens em volta, um após outro, até mandarem parar (`radius` 8-64, `target`, `enabled=false` para) | CONSTRUIR | shiny e raro só para o dono com `capturar_raros_dono=true` (o valor vem do programa, nunca do modelo) |
| `pokemon_catch` | arremessa uma bola num selvagem próximo | CONSTRUIR | mesma regra de raros |

### Conversa, rede, servidor e PC

| Ferramenta | O que faz | Capacidade | Observações |
|---|---|---|---|
| `note` | guarda uma nota curta e duradoura sobre um jogador ou o servidor | CONVERSAR | |
| `open_page` | lê uma página pública | CONVERSAR | recusa endereços da rede local; na sessão do dono, depois de uso do PC, pede "sim" |
| `server_command` | roda um comando do servidor e devolve a saída; `dry_run=true` só mostra o comando normalizado, se passa e o alcance | COMANDO | comando que muda algo pede "sim" (`Comandos.precisaConfirmar`) |
| `backup` | zipa a pasta do mundo com o servidor ligado; devolve o número da tarefa e o resultado chega depois | BACKUP | |
| `restart_server` | para o servidor e liga de novo, depois de uma contagem que todos veem | REINICIAR | pede "sim"; "claude, pare" cancela |
| `run_shell` | uma linha de comando (PowerShell no Windows, sh nos outros) no PC do dono | PC | só na sessão do dono; pede "sim" |

## Roteiros Lua

Para tarefas repetitivas (plantar um campo, fazer um desenho de blocos, esperar algo acontecer), o agente escreve um pequeno programa em Lua que roda dentro do mod, sem gastar tokens enquanto trabalha. Peça normalmente: "claude, planta um campo de trigo 5x5 aqui" ou "salva isso como roça". Dizer a frase de parada (`claude, pare`) mata o roteiro na hora.

**Permissões.** Cada ação do roteiro é conferida com o papel de **quem mandou rodar**, não de quem escreveu. Um jogador comum que roda o roteiro de um amigo só faz o NPC andar, falar e olhar (nem `block()` funciona, para não virar um jeito de achar minério escondido). Não existe chamada para comando do servidor, reinício, backup ou PC.

**Biblioteca.** Cada roteiro salvo é um arquivo `.lua` na pasta `roteiros` ao lado do `companheiro.properties`. O arquivo é lido a cada uso: criar ou editar vale na hora, sem reiniciar nada. `quem_cria_roteiros=dono|amigos|todos` (padrão `amigos`) define quem salva. Trocar ou apagar um roteiro só o autor ou o dono, e sempre confirmando com "sim". Quem roda o roteiro de outra pessoa e tem permissão de construir confirma antes com "sim"; os demais só recebem o aviso de quem é. Com `online-mode=false`, ninguém salva pelo chat (o nome não prova quem é), a não ser com `admin_sem_conta_original=true`.

**Sandbox.** O interpretador é o [Cobalt](https://github.com/cc-tweaked/Cobalt) (MIT). O script tem só a linguagem, `math`, parte de `string` e `table.insert`/`remove`: não alcança Java, arquivos, rede nem processos, e não há `load`, `require`, `pcall` nem padrões de texto. Há limites por tick (2000 instruções ou 3 ms) e por execução (3 milhões de instruções, 64 MB alocados, textos de até 16 mil caracteres, 512 ações no mundo, 10 minutos, 48 blocos do ponto de partida). Os limites foram testados contra fugas conhecidas, mas um sandbox nunca é prova absoluta.

### Funções disponíveis

A coluna "Exige" é a permissão **de quem mandou rodar o roteiro**: *livre* (sempre), `move` (= MOVER), `build`
(= CONSTRUIR) ou `others` (= LIMPAR_AREA; ver outros jogadores e limpar área). Sem a permissão, a chamada devolve
`false, motivo` (ou um erro) e o roteiro decide o que fazer. São 41 chamadas do jogo mais `wait_until`.

| Chamada | O que faz | Exige |
|---|---|---|
| `pos()` | posição do NPC | livre |
| `player(nome)` | posição e direção de um jogador | livre para quem mandou rodar; `others` para os demais |
| `block(x,y,z)` | o bloco naquela posição | `build` (evita virar achador de minério escondido) |
| `entities(raio)` | criaturas por perto, com o `id` de cada uma | livre |
| `count(item)`, `inventory()` | o que há no inventário | livre |
| `move(x,y,z)` | anda até lá | `move` |
| `look(x,y,z)` | olha para lá | `move` |
| `say(texto)` | fala no chat | `move` |
| `wait(segundos)` | espera | livre |
| `print(...)` | anota o resultado (aparece em `script_status`) | livre |
| `place(x,y,z,id)` | põe um bloco | `build` |
| `till(x,y,z)` | ara a terra (precisa de enxada) | `build` |
| `mine(x,y,z)` | quebra (só blocos naturais e plantas) | `build` |
| `gather(o_que,quantos)`, `deliver(jogador,item,quantos)` | as mesmas coletas e entregas das ferramentas | `build` |
| `find_blocks(bloco?,raio?,limite?)` | lista `{block,x,y,z,distance}` dos mais próximos (raio até 24; sem `bloco`, resume o entorno com `count`) | `others` |
| `craft(item,quantos?)` | fabrica com o inventário do NPC (mesa de trabalho a até 6 blocos para receitas grandes) | `build` |
| `use_block(x,y,z)` | anda até o bloco e clica com o botão direito (banco, alavanca, porta) | `build` |
| `chest("store"/"take",item?,quantos?,x?,y?,z?)` | guarda ou pega num baú (o do `x y z`, ou o mais perto) | `build` |
| `pot_cook(item,quantos?,x?,y?,z?)`, `pot_take(x?,y?,z?)` | pote do Cobblemon: cozinha e pega o resultado / pega o que está pronto | `build` |
| `place_save(nome,x?,y?,z?)`, `place_delete(nome)` | grava (sem `x y z`, onde o NPC está) e apaga lugares com nome | `build` |
| `place_list()` | lugares salvos, `{name,x,y,z,dimension}` | livre |
| `go_to_place(nome)` | anda até um lugar salvo (mesma dimensão) | `move` |
| `entity_interact(id_ou_tipo,raio?)` | anda até a criatura e clica com o botão direito (trocar com aldeão, tosquiar, ordenhar, selar). Nunca jogadores nem bichos de outros jogadores | `build` |
| `entity_attack(id_ou_tipo,golpes?,raio?)` | anda até um monstro hostil e bate com o que tem na mão (até 20 golpes). Mesma regra de `clear_area` | `others` |
| `mount(id_ou_tipo,raio?)` ou `mount(x,y,z)` | sobe numa criatura ou veículo (ou senta num banco) | `build` |
| `dismount()` | desce; `move` e `go_to_place` também descem | `move` |
| `equip(item,slot?)` | pega na mão ou veste | `build` |
| `use_item(vezes?,x?,y?,z?)` | usa o item da mão (comer, jogar, balde) | `build` |
| `drop(item,quantos?)` | joga no chão o que o NPC tem | `build` |
| `organize(x?,y?,z?)` | guarda no baú tudo da mochila (menos hotbar, armadura e mão secundária) | `build` |
| `wait_until(funcao, segundos?)` | espera a função (sem argumentos, devolve `true`/`false`) ficar verdadeira: reavalia a cada 0,5 s (10 ticks) com o `wait` do próprio roteiro, sem prender o servidor e sem gastar a cota de ações (só o que a função chamar gasta). Devolve `true` se ocorreu, `false` se estourou (padrão 60 s, máximo 600 s) | livre |
| `health()`, `hunger()`, `time_of_day()`, `is_day()` | vida e vida máxima do NPC, fome (0-20), hora do dia (0-23999) e se é dia. Só leitura | livre |
| `player_near(nome, raio?)` | `true` se o jogador está no mesmo mundo a até `raio` blocos do NPC (padrão 16, máximo 64) | livre para quem mandou rodar; `others` para outro jogador |
| `undo_build(quantas?)`, `build_history()` | desfaz as últimas obras (1 a 5) de quem mandou rodar e lista as guardadas (`{index,when,author,blocks,x,y,z,dimension}`). Um `undo_build` não alcança o que o próprio roteiro pôs até ele acabar | `build` |

`craft`, `use_block`, `chest`, `pot_cook`, `pot_take`, `place_save`, `place_delete`, `go_to_place`, `entity_interact`, `entity_attack`, `mount`, `dismount`, `equip`, `use_item`, `drop` e `organize` devolvem `ok, motivo`; `chest`, `use_block`, `pot_*`, `entity_*`, `mount` e `organize` esperam a tarefa terminar. `entities(raio)` agora traz também o `id` de cada criatura. Os lugares ficam em `config/companheiro/lugares.json` (até 64; nome de até 32 caracteres `a-z 0-9 _ - espaço`, em minúsculas).

**Esperar e reagir.** Não há `on_event`; use um laço com `wait_until`. O roteiro inteiro dura no máximo 10 minutos (20 ticks por segundo, 12000 ticks), então o laço acaba aí, mesmo com `while true`:

```lua
-- vigia: avisa quando a vida baixa e quando alguém chega
while true do
  if wait_until(function() return health() < 8 end, 30) then
    say("Estou ferido!")
    wait(5)
  end
  if player_near("Ana", 10) then say("Oi, Ana!") wait(20) end
end
```

**Memória de obras e desfazer.** Cada obra (`build`, ou o que um roteiro põe com `place`) guarda os blocos que mudou: posição e estado antigo (por exemplo `minecraft:oak_stairs[facing=north]`). Ficam as últimas 5 obras e no máximo 20000 blocos no total (as mais antigas saem), em `config/companheiro/obras.json`, e sobrevivem a reinício. **Só o estado do bloco é guardado: o conteúdo de baús e outras entidades de bloco não** (desfazer um baú devolve o baú vazio). `undo_build` (ferramenta e Lua) restaura do último bloco para o primeiro, só o que ainda está como foi posto, onde o terreno deixa e a até 64 blocos do NPC; o que ficou longe volta ao histórico para você chegar perto e repetir. O NPC não anda até a obra. `build_history` lista o que está guardado. O que `mine` e `gather` quebram não entra no histórico (restaurar duplicaria os itens).

**Ensaio de comando.** `server_command` com `dry_run=true` não executa nada: mostra o comando normalizado, se passa na validação e, para `fill`, `setblock`, `clone`, `kill` e `tp`, o alcance (o volume do `fill` e do `clone` sai só das coordenadas escritas; o jogo recusa mais de 32768 blocos).
