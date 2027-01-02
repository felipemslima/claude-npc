# Changelog

Formato baseado em [Keep a Changelog](https://keepachangelog.com/pt-BR/); versões em [SemVer](https://semver.org/lang/pt-BR/). `companheiro` é um nome provisório.

## 0.33.0

- Novo `/companheiro ordem <jogador> <texto>`: manda um pedido ao NPC sem aparecer no chat (#17).

## [0.32.0]

Atualize o mod do servidor e o cérebro.

### Adicionado
- Manuais sob demanda (`manual`): as instruções fixas do agente ficaram bem menores; scripts, construção, recipientes, Pokémon, trabalho e Exp Candy são lidos só quando o assunto aparece.
- Roteiros salvos viram habilidades: têm parâmetros (`script_save` com `params`) e a lista curta vai junto de cada pedido, para chamar pelo nome.
- Roteiro de fábrica `exp_candy`: usa vários potes em paralelo, em etapas, pode guardar no baú e diz o que produziu.
- `pokemon_manage`: o NPC cuida só do próprio time (curar numa máquina de cura, reordenar, item segurado, PC).
- `pokemon_gyms`: com o rctmod, mostra o nível máximo de quem pediu e os próximos treinadores importantes e seus times (só leitura).

## [0.31.0]

Atualize o mod do servidor e o cérebro.

### Adicionado
- Portas e portões de madeira no caminho são abertos e fechados depois. Porta de ferro e terreno protegido pelo servidor ficam como estão.
- `mine`: escada e túnel até uma altura, com tochas do inventário, só minério exposto, parando antes de água, lava ou caverna; `mine` sem altura retoma.
- `farm`: colhe só o maduro (plantações com replantio, berries e apricorns do Cobblemon); pode guardar no baú. Cortar árvore agora replanta a muda, se houver no inventário.
- Áreas marcadas (`area_save`, `area_list`, `area_delete`): `protected` impede quebrar e pôr; `dig` libera quebrar perto de construções.
- Eventos do jogo para o agente (apanhando, vida baixa, inventário cheio, ferramenta quebrando, diamante), desligados por padrão.
- Opções novas do cérebro: `eventos`, `eventos_intervalo_segundos`, `areas_amigos`.

### Corrigido
- Seguir alguém que está parado não faz mais o NPC descer da montaria.

## [0.30.0]

Atualize o mod do servidor e o cérebro. Requer `cobblemonraiddens` (testado 0.13.5) para raids; sem ele nada muda.

### Adicionado
- `pokemon_raid`: depois de entrar numa raid (clicando no cristal, com o aceite do host), o NPC desafia o chefe com um Pokémon do time e luta em código local. Usa o mesmo tratamento de servidor do pacote do cliente, então as conferências do mod de raids continuam valendo.

### QA
- Num servidor de teste, o NPC abriu a própria raid, desafiou o chefe e lutou até o fim (perdeu). Entrar na raid de um jogador e vencer não foram testados.

## [0.29.0]

Atualize o mod do servidor e o cérebro. Requer Cobblemon 1.8 para batalhas e captura.

### Adicionado
- `pokemon_catch` inicia uma tarefa cancelável que batalha contra um Pokémon selvagem existente e usa as bolas do NPC; o resultado informa captura, fuga, desmaio, falta de bolas, time derrotado, alvo ausente ou tempo limite.
- `pokemon_battle_stop` permite ao participante ou ao dono encerrar uma batalha amistosa do NPC.
- Escolhas de golpe da captura executadas em código local, sem chamada ao modelo por turno.

### Corrigido
- Capturas não reduzem artificialmente a vida do selvagem. O NPC tenta enfraquecer o alvo sem derrubá-lo antes de lançar bolas.
- A batalha selvagem travava até o tempo limite quando o Pokémon do NPC desmaiava (a troca obrigatória nunca era respondida), quando o Cobblemon pedia outra escolha no mesmo turno e quando os dois Pokémon fracos ficavam se revezando sem lançar bola.
- Golpes de status de duas palavras (como Tail Whip) agora são reconhecidos.
- Sem o Cobblemon instalado, o tick dos Pokémon derrubava o servidor.
- Passados 2 minutos sem capturar, a tarefa termina dizendo que desistiu.

### QA
- Num servidor de teste com Cobblemon 1.8.4, dois Eevee nível 5 contra um selvagem nível 15: nenhuma batalha expirou depois da correção; terminaram capturando ou com o time caído.

### Investigado
- A batalha amistosa travada não foi reproduzida na QA sem um cliente selecionando golpes; a causa continua desconhecida. Foi adicionada uma ferramenta para encerrar com segurança uma batalha presa.

## 0.28.1

- O aviso de espera agora é "Pensando...".
- Script que passa do prazo (`timeout_seconds`, 180 s por padrão) volta para o agente decidir.
- Apoio temporário: ele sobe pondo blocos para alcançar um destino alto e desmonta depois.
- Cortar um tronco de árvore natural derruba junto os de cima; árvores grandes (até 320 troncos).

## [0.28.0]

Roteiros simultâneos e conversa sem interromper tarefas.

### Adicionado
- Roteiros Lua simultâneos, com autorização de status e cancelamento por número de tarefa. O dono pode parar todos; a frase de parada segue global.
- `script_list`, `script_status` e `script_stop` para acompanhar e controlar roteiros ativos. A biblioteca salva agora aparece em `script_library`.
- Notificações de fim tratadas por roteiro, com o teto `continuacoes_script` compartilhado por todas as continuações.
- O limite de ações do mundo é compartilhado entre roteiros ativos; tempo e distância continuam limitados por roteiro.
- Quando uma ação substitui uma tarefa anterior, o agente recebe o cancelamento no resultado dessa mesma ferramenta.

### Mudado
- Conversas e perguntas não substituem tarefas em andamento. Roteiros que usam o corpo disputam um único espaço; tarefas de consulta podem ocorrer em paralelo.

## [0.27.0]

Atualize o mod do servidor e o cérebro.

### Adicionado
- `modo_sem_trapaca=false` em `config/companheiro/config.properties`. Quando ligado, o mod recusa, na ferramenta `server_command`, comandos de itens (`give`, `item`, `data`, `clear`, `loot`, `replaceitem`), execução indireta por `execute`, funções agendadas e comandos que podem transportar dados de blocos (`summon`, `clone`, `fill`, `setblock`). A opção é conservadora: alguns comandos recusados não criariam itens em todos os usos; comandos customizados de mods e efeitos internos de funções de datapack externas não são analisados universalmente.

### Corrigido
- Depois de construir uma planta importada, a verificação cobre o volume inteiro, inclusive blocos sobrando onde a planta pede ar; o resumo de diferenças substitui o aviso genérico de conclusão e oferece correção.
- Quando uma fuga ou novo pedido interrompe um movimento, a tarefa antiga termina com `cancelled`; se a fuga interromper um trabalho aguardado por roteiro, o roteiro recebe a falha em vez de esperar para sempre.
- Falhas de andar, quebrar, colocar e mexer em baús agora trazem uma causa mais específica, posição quando disponível e uma ação sugerida; o contexto também chega ao agente dentro de roteiros.
- Quebrar blocos usa a ferramenta correta do inventário ou da mão secundária para calcular os drops, aplicar Fortuna e Toque Suave e gastar durabilidade; o intervalo acompanha a velocidade de quebra.
- `undo_build` registra se cada material foi gasto na colocação. Trocar de modo entre construir e desfazer não cria nem apaga reembolsos; obras antigas sem esse registro não são reembolsadas.

## [0.26.0]

Atualize o mod do servidor e o cérebro.

### Corrigido
- O NPC ficava preso no fundo da água e o andar nunca terminava. Agora atravessa pela superfície, boia quando parado, sobe margens baixas, trata destino submerso como a superfície e desiste se não avança.

### Adicionado
- `pillar(n)` nos roteiros: pula e põe um bloco comum do inventário embaixo de si. Debaixo da terra, o NPC faz isso sozinho quando não há caminho para um destino mais alto.
- `ground(x,z)` nos roteiros: altura do chão firme, sem contar a água, e a profundidade dela.
- Links nas mensagens do NPC são clicáveis.

### Mudado
- Economia de tokens: o chat público vai uma vez só para cada conversa de dono ou amigo, em vez de 30 linhas a cada pedido.

## [0.25.0]

Atualize o mod do servidor e o cérebro.

### Adicionado
- Consulta de Pokémon com os dados carregados pelo jogo (datapacks inclusos): onde e quando cada espécie nasce, o que solta, quem solta um item e o que pode nascer onde o jogador está.

## [0.24.0]

O cérebro mudou; mod do servidor e mod de voz são os mesmos da 0.23.0.

### Adicionado
- Diário do servidor: amigos, piadas internas e acontecimentos, resumidos em segundo plano por um modelo barato (`diario_linhas`, `diario_modelo`).
- Busca no histórico inteiro ("lembra quando...").

### Mudado
- O histórico do chat não é mais cortado em 300 linhas.
- Respostas que usaram o PC do dono não ficam na memória pública.

## [0.23.0]

Atualize os três jars juntos: mod do servidor, cérebro e mod de voz.

### Adicionado
- Voz: o modelo do Whisper fica carregado enquanto o jogo está aberto (`manter_modelo`, `modelo` no `companheiro-voz.properties`).
- "Entendi" e avisos de progresso sem gastar o modelo (`avisos` no `companheiro.properties`).
- `use_block` e `use_item` com `sneak`, e `equip "empty"`: o NPC põe e pega mochila (Sophisticated Backpacks).

### Corrigido
- "Pronto" aparecia antes da resposta, no meio do pedido.

## [0.22.0]

Falas longas por voz chegam inteiras. Atualize os três jars juntos: mod do servidor, cérebro e mod de voz.

### Corrigido
- O mod de voz cortava a transcrição em 300 letras (uns 15 segundos de fala) sem avisar.
- A transcrição de áudio longo saía embaralhada e com trechos faltando (opção `-nt` do whisper).
- O cérebro cortava o pedido em 500 letras; as respostas eram cortadas em 900 letras e 8 linhas no chat; `say` de roteiro, em 200.

### Mudado
- Uma fala pode durar 120 s (antes 30), configurável com `segundos_maximos` no `companheiro-voz.properties`; a tela mostra o tempo e a contagem no fim.
- A fala aparece no chat dividida em várias mensagens e vai ao agente como um pedido só.
- Quando algum limite corta algo (tempo, tamanho, versão antiga de um dos lados, falas coladas), o jogador é avisado.

## [0.21.1]

### Mudado
- `teleporte_seguir` passa a vir ligado (`true`). Quem quiser que o NPC só ande põe `false` no `config.properties` do mod. O ponto de chegada continua exigindo chão firme (nunca magma) e dois blocos livres, sem líquido nem fogo, e agora também sem neve fofa.

## [0.21.0]

Correções de perda de itens, entrega, quebra e seguimento.

### Corrigido
- Fabricar uma mochila melhorada (ou outra receita que herda dados) apagava o conteúdo: o resultado agora é montado com os itens usados.
- No modo criativo, o que não cabia no inventário do NPC sumia (itens fabricados e apanhados do chão). Agora o excedente fica no chão.
- "Guarda tudo" e "me dá tudo" não levam mais a armadura nem a outra mão; pedindo pelo nome, leva.
- Ao entregar ou guardar o que juntou, compara também os dados do item: não troca a mochila ou a espada nova pela antiga.
- Quebrar exige alcance (5 blocos) e visão, como um jogador; ele se aproxima se precisar. Numa árvore, basta alcançar o tronco de baixo. Só puxa o que caiu dos blocos que quebrou, não o que outros largaram.
- Seguir e proteger não desistem quando não há caminho: esperam e tentam de novo até mandarem parar.
- A caçada informava sempre "0 capturados".

### Adicionado
- `teleporte_seguir` no `config.properties` do mod (padrão `false`): sem caminho, aparece junto de quem segue.

## [0.20.0]

Roteiros sem teto quando o dono quiser, aviso quando terminam e proteção de construção opcional.

### Adicionado
- `limite_minutos_script` e `limite_distancia_script`, ao lado de `limite_acoes_script`; `0` = sem limite. Os padrões continuam 5000 ações, 10 minutos e 48 blocos. Com ações sem limite, somem também os tetos de consultas e de falas por roteiro (o intervalo entre falas continua).
- Um roteiro marcado para avisar (`notify_on_end` no `script_run` ou `notify_on_end()` no Lua) chama o agente quando acaba, para conferir e seguir; sem a marca, o fim com sucesso não usa o Claude. Erros e paradas por limite sempre chamam. Cada chamada usa o Claude: no máximo `continuacoes_script=10` seguidas sem mensagem de jogador (`0` = nunca), dentro do limite total de chamadas. "pare" e `script_stop` não geram aviso e quebram a corrente. Essas vezes não têm acesso ao PC.
- `proteger_construcoes` no `config.properties` do mod (padrão `true`). Com `false`, o NPC quebra o que quem pediu poderia quebrar; terrenos protegidos e blocos que guardam itens continuam respeitados.
- `docs/exemplos/mina_escada.lua`: escada de mina em caracol que desvia de água e lava e recolhe minérios.

### Mudado
- Uma ação que dá certo na hora também recomeça o orçamento de instruções.
- O teto de memória conta o que o roteiro mantém guardado (32 MB), não tudo o que já alocou.
- Com a proteção ligada: tochas e lanternas não contam como construção, são precisos 3 blocos construídos encostados (antes 1), troncos de árvore de verdade e tochas podem ser minerados, e o erro diz qual bloco e onde.
- Mais blocos de caverna e subsolo contam como naturais (calcita, basalto, arenito, musgo e outros).

### Corrigido
- A coleta pedida no chat (`gather`) agora também respeita a proteção de terreno de quem pediu.
- `move` de um roteiro para um bloco livre só termina com o NPC dentro dele (antes parava até 0,8 bloco antes, o que impedia descer degraus).
- Neve rala e plantas não exigem mais ferramenta para o NPC quebrar em sobrevivência.

## [0.19.0]

Roteiros mais longos.

### Mudado
- Um roteiro pode fazer 5000 ações no mundo (antes 512), configurável com `limite_acoes_script` no `companheiro.properties`. Consultas (`count`, `see_inventory`, `pot_status` etc.) não contam; têm um teto próprio e são distribuídas entre os ticks.
- O orçamento de instruções agora vale para um trecho sem pausa: recomeça depois de um `wait` ou de uma ação que demora. Continua o máximo de 10 minutos.
- Ao bater num limite o roteiro é encerrado com o motivo (antes as chamadas passavam a falhar) e o agente é avisado.

### Adicionado
- `script_stop`: o agente cancela o roteiro em andamento.
- `string.find` e `string.match` nos roteiros (padrões caros em textos longos são recusados; a busca simples é sempre aceita).

### Corrigido
- `count` com o nome do mod (`cobblemon:exp_candy_xs`) devolvia 0.

## [0.18.0]

Mochilas do Sophisticated Backpacks (opcional: sem o mod, nada muda).

### Adicionado
- `see_inventory` e `transfer_item` (ferramentas e Lua) abrem a mochila colocada no chão (`x y z`), a que o NPC veste ou carrega (`backpack`, `backpack:CASA`) e o espaço das costas do Trinkets (`back`). Vestir e tirar é mover a mochila para a casa 38 (peito) ou para `back`.
- Respeita o upgrade de pilha, os slots de memória, os itens proibidos e a regra de mochila dentro de mochila; continua tudo ou nada.

### Limites
- A mochila vestida ou carregada por outro jogador não é acessada de jeito nenhum.
- O NPC ainda não coloca nem pega do chão a mochila (o mod exige agachar).

## [0.17.0]

Construir a partir de um link do GrabCraft.

### Adicionado
- `blueprint_import(url)`: baixa o modelo de uma página do GrabCraft (também mandando o link no chat), converte os blocos para a 1.21.1 e informa tamanho, materiais e o que ficou de fora.
- `blueprint_info` e `blueprint_build`: constrói na frente de quem pediu com a entrada virada para ele, com rotação, posição, chão do modelo opcional e proteção da área (não põe nada se já houver construção, a não ser que se peça para pular ou sobrescrever). Vale o `undo_build` e o "pare".
- Cada importação fica em `config/companheiro/blueprints/` (`.json`) e ganha um `.litematic`, que o Litematica abre.

### Corrigido
- O desfazer deixava para trás a grama que tinha virado terra por ter ficado coberta.

## [0.16.0]

Mover itens sem comandos e usar várias panelas ao mesmo tempo. Testado com testes automáticos de conservação e num servidor de teste com Cobblemon 1.8.4.

### Adicionado
- `see_inventory(alvo)` e `transfer_item(origem, casa, destino, casa, quantos)` (ferramentas e Lua): baú, barril, fornalha, panela de fogueira do Cobblemon e a mochila do NPC (`me`). Tudo ou nada: se faltar item, a casa estiver ocupada ou não aceitar o item, nada muda.
- `pot_load` (carrega a panela e não espera) e `pot_status` (pronto, ingredientes, progresso, tampa), para cozinhar em várias panelas em paralelo.
- Opção `confirmar_dono=false` no `companheiro.properties`: o dono dispensa o "sim", inclusive por voz.
- O agente é instruído a nunca mover itens com `data`, `item replace`, `give` ou `clear`, a não ser que quem pede peça trapaça.

### Corrigido
- `pot_take` e `pot_cook` com a mochila cheia no modo criativo podiam apagar o resultado.
- A panela só é carregada se todos os ingredientes couberem; antes podia ficar pela metade.
- `equip`, `drop`, `give_items` e afins não reconheciam nomes com o mod (`cobblemon:...`).

## [0.15.0]

Falar com o NPC por voz, de dentro do jogo. Testado com áudio sintetizado em português e com um cliente de teste que envia o pacote de voz; o mod de voz ainda não foi aberto num cliente gráfico nem testado com microfone de verdade.

### Adicionado
- Mod de cliente opcional `companheiro-voz`: segure **G** (configurável em Controles), fale e solte. A transcrição é feita no seu computador (whisper.cpp), o texto aparece na tela e vai ao servidor. Quem não tem o mod continua jogando normalmente.
- `instalar-voz.bat`: baixa o whisper.cpp e o modelo para `%LOCALAPPDATA%\companheiro-voz`, conferindo o SHA-256.
- Pedidos por voz não precisam dizer "Claude". Têm o papel de quem falou, mas nunca acesso ao PC nem alteração do mod; comando de servidor que muda algo e backup esperam um `sim` **digitado** no chat, inclusive para o dono.

## [0.14.0]

Pacotes 2 e 3: criaturas e itens na mão; esperar, memória de obras e ensaio de comando. Compilado com testes; não testado em jogo.

### Adicionado
- Pacote 3, Lua: `wait_until(funcao, segundos?)` (reavalia a cada 0,5 s, padrão 60 s, máximo 600 s, sem gastar ações), `health()`, `hunger()`, `time_of_day()`, `is_day()`, `player_near(nome, raio?)`, `undo_build(quantas?)` e `build_history()`.
- Pacote 3, obras: histórico das últimas 5 obras (até 20000 blocos, só estado de bloco, nunca conteúdo de baús) em `config/companheiro/obras.json`, que sobrevive a reinício. `undo_build` ganha `count` (1 a 5) e passa a restaurar o estado de antes (inclusive água), só até 64 blocos do NPC e em chunks carregados; o que ficou longe volta ao histórico. Nova ação/ferramenta `build_history`.
- Pacote 3, `server_command` aceita `dry_run`: devolve o comando normalizado, a validação e o alcance de `fill`/`setblock`/`clone`/`kill`/`tp` sem executar nada.
- `entity_interact`, `entity_attack`, `mount` e `dismount` (ferramentas e Lua): clique direito numa criatura (trocar, tosquiar, ordenhar), golpes em monstro hostil (mesma regra de `clear_area`; nunca jogadores, animais, aldeões nem Pokémon) e montaria. Andar (`go_to`, `follow`, `stop_moving`, `move`) faz o NPC descer.
- `equip`, `use_item`, `drop` e `organize`: pegar na mão ou vestir, usar o item da mão, jogar no chão e guardar a mochila (menos hotbar, armadura e mão secundária) num baú. Nunca mexem em itens emprestados.
- No Lua, `entities()` devolve o `id` de cada criatura; uma falha de `use_block`, `entity_*` e `mount` volta com o motivo em palavras do jogo.

## [0.13.0]

Funções pedidas pelo dono do servidor, juntadas à 0.12.1. Compilado com os testes; ainda não testado em jogo.

### Adicionado
- `find_blocks`: lista os blocos em volta (x y z e distância) por tipo, ou resume o entorno; só em chunks já carregados.
- `chest` e `gather` com guardar aceitam `x y z`: o NPC anda até aquele baú ou barril.
- `pot_cook` e `pot_take`: pote do Cobblemon (põe os ingredientes da receita, espera cozinhar, pega o resultado; receitas sem formato).
- `craft`: receitas de bancada com o inventário do NPC (mesa de trabalho a até 6 blocos para receitas maiores que 2x2).
- `use_block x y z`: o NPC anda até o bloco e clica com o botão direito (banco, alavanca, porta, pote, baú).
- `pokemon_hunt`: modo caçada que continua até mandarem parar; `pokemon_catch` enfraquece o alvo e escolhe a melhor bola.
- `capturar_raros_dono` (padrão `false`): o dono pode mandar capturar shiny e raros que já existem no mundo.

- Roteiros Lua ganham `find_blocks`, `craft`, `use_block`, `chest`, `pot_cook`, `pot_take`, `place_save`, `place_list`, `place_delete` e `go_to_place`, com a permissão de quem mandou rodar.
- Lugares com nome (`place_save`, `place_list`, `place_delete`; `go_to` aceita `place`), gravados em `config/companheiro/lugares.json`: até 64, nome de até 32 caracteres.

### Alterado
- O dono nunca é perguntado "sim" para comandos do Minecraft nem para as ferramentas; respostas sempre públicas; cores do chat (prefixo dourado, texto lilás).
## [0.12.1]

Correções de uma revisão independente da 0.12.0.

### Segurança
- A função nova é aprovada (`sim mod`, depois do diff) **antes** de compilar; os testes já não rodam código não aprovado.
- O build é feito numa cópia limpa do commit aprovado; qualquer arquivo mudado fora do permitido, inclusive ignorado ou em `.git`, descarta tudo.
- Rodar o roteiro de outra pessoa com permissão de construir pede "sim"; a saída só aparece para quem rodou ou para o dono; depois de ver o PC, o dono não grava nem roda texto livre; roteiros chegam ao modelo marcados como dados.

### Corrigido
- Instalação interrompida não sobrescreve o jar de backup, e uma falha antes da troca não remove o jar bom.
- Um segundo pedido não toma o lugar do que espera o reinício (`mod: descartar` desiste dele).
- Cada pessoa tem a própria confirmação pendente.
- Roteiro para quando quem pediu sai do jogo, fala no máximo 30 vezes e só trata como dele o bloco que continua igual.

## [0.12.0]

### Adicionado
- O dono pode pedir uma função nova (`claude, mod: ...` ou `/mod ...`): o Claude edita um clone local, o programa compila e testa, pede o "sim" e instala no próximo reinício, voltando ao jar anterior se o servidor não subir. Desligado por padrão (`auto_mod`).

## [0.11.0]

### Adicionado
- Roteiros Lua em sandbox para tarefas repetitivas, executados pelo mod em fatias por tick, com limites de instruções, memória, tempo, ações e distância.
- Biblioteca de roteiros salvos (um arquivo por nome, recarregado a cada uso) e a opção `quem_cria_roteiros`.
- Permissões conferidas a cada chamada com o papel de quem mandou rodar; trocar ou apagar roteiro pede o "sim" do autor ou do dono.

## [0.10.0]

### Adicionado
- `quem_pode_reiniciar=dono|amigos|todos` (padrão: dono), só para o reinício, com o "sim" de quem pediu.
- Contagem no jogo antes de reiniciar (`aviso_reinicio_segundos`), cancelável com "pare" por quem pediu ou pelo dono.
- Intervalo entre reinícios pedidos por quem não é o dono (`intervalo_reinicios_minutos`).

### Corrigido
- Se o servidor travasse durante um reinício, a ordem de parada ficava na fila e o desligava mais tarde, depois de o cérebro ter desistido de religar. Ordens com mais de 60 s são descartadas.

## [0.9.2]

### Corrigido
- "Faz uma ponte sobre a água": novo formato de construção que acha a água, assenta o tabuleiro no nível da margem e vai até o outro lado.
- Batalha amistosa: da 0.9.0 à 0.9.1 ela parava no primeiro turno, porque o lado do NPC não tinha corpo e o Cobblemon nunca punha o Pokémon dele em campo. Agora vai até o fim.
- Batalha amistosa não paga prêmio (no Cobbleverse, vencer pagava CobbleDollars sem limite) e as cópias que ficassem no mundo após uma queda do servidor são apagadas (antes poderiam ser capturadas, duplicando o Pokémon).
- "Pega aquele item": quando o NPC recolhia o item ao passar por cima, a tarefa dizia que não tinha conseguido.
- A recusa por dados antigos explica o que fazer depois de atualizar (README: "Atualizar de uma versão anterior").

## [0.9.1]

### Segurança
- A bola do NPC só captura o alvo pedido; shiny, raros e outros no caminho não são capturados. Nunca arremessa Master Ball.
- Itens de batalha ficam bloqueados na batalha amistosa (eram gastos de verdade).
- Jogador comum não vê nem segue Pokémon de outras pessoas.
- Colocar blocos, desfazer e mexer em baú passam pelo `UseBlockCallback`, respeitando mods de terreno.
- O NPC não nasce sobre dados de um jogador real com o mesmo nome.
- Depois de saída do PC nenhuma anotação é gravada; o dono reconhecido só pelo nome tem conversa própria.
- Versão incompatível do Cobblemon desliga a integração em vez de derrubar o servidor.

### Corrigido
- O NPC não congela mais depois de um teleporte para longe.
- Pedir batalha interrompe a coleta em andamento.

## [0.9.0]

### Adicionado
- Integração opcional com o Cobblemon 1.8 (o mod continua funcionando sem ele): ver Pokémon por perto (espécie, nível, shiny, selvagem ou de alguém), ir até, seguir ou apontar um, aviso de shiny e raro no chat, resumo no status.
- O NPC tem equipe própria: mostrar, mandar para fora, recolher, batalha amistosa com cópias das duas equipes e captura de selvagem comum (nunca shiny nem raro).
- Trava de dano: o NPC só fere o que o combate pode escolher; um Pokémon dele fora de batalha não fere jogadores nem Pokémon.

## [0.8.0]

### Segurança
- Coordenadas absurdas em `go_to` e `look` são recusadas (podiam travar o servidor).
- "claude, pare" cancela também o pedido em andamento e os da fila.
- Sem conta original, dono e amigos contam como jogadores, salvo `admin_sem_conta_original=true`.
- Comandos que mudam algo para outros pedem "sim"; uma confirmação nunca aparece enquanto outra espera.
- No criativo só se constrói com material comum, sem blocos que caem ou ferem; a entrega leva só o que foi coletado.
- Amigos ganharam conversa própria; a saída do PC deixa as respostas particulares até `/nova`.
- Teto total de chamadas ao Claude (`maximo_total_por_janela`).
- Leitura de páginas recusa o IPv6 da rede de casa, tem prazo total e não trava com HTML hostil.
- Posição dos outros jogadores só para amigos e dono; o aviso de backup mostra só o nome do arquivo.

### Corrigido
- O NPC não impede mais passar a noite dormindo.
- Cortar árvore não corta troncos encostados em construção.
- "sobe no bloco" funciona: o NPC sabe o que cada um está olhando.
- "pega terra e guarda no baú" faz as duas partes; antes de dizer que não tem algo, o NPC confere o inventário.

## [0.7.0]

### Adicionado
- No modo sobrevivência o NPC come quando tem fome, foge de monstros com pouca vida e, depois de morrer, volta ao lugar para pegar o que caiu.

## [0.6.0]

### Adicionado
- Cortar árvore, quebrar o bloco olhado, coletar blocos naturais e itens do chão, guardar e pegar de baús e entregar itens.
- Não corta troncos sem folhas (casas), não quebra baús nem blocos inquebráveis, não coleta encostado em construção e só entrega o que tem. É de amigo e dono.

## [0.5.0]

### Adicionado
- Construir muro, plataforma, torre, casa simples ou uma lista de blocos, na frente de quem pediu, e desfazer.
- Só ocupa espaço vazio; limite de 400 blocos; blocos perigosos recusados. Construir é de amigo e dono.
- O histórico de desfazer se perde quando o servidor reinicia.

## [0.4.0]

### Adicionado
- Proteger um jogador e limpar uma área de monstros. Só ataca mobs hostis do Minecraft; nunca jogadores, animais, bichos domesticados ou nomeados, nem criaturas de outros mods (Pokémon).
- Limpar área é de amigo e dono; proteger a si mesmo qualquer jogador pode pedir.

## [0.3.0]

### Adicionado
- O NPC anda: "vem cá", "me segue", ir até coordenadas e parar. "claude, pare" para na hora.
- Jogador comum só chama o NPC até si; amigo e dono mandam até qualquer pessoa. Um pedido de papel menor não toma o lugar de um de papel maior.

## [0.2.0]

### Adicionado
- Corpo próprio para o NPC (não precisa mais do Carpet).
- Ferramentas para o agente: status, olhar, anotar, abrir página pública, comando de servidor, backup, reinício e, se ligado, comando no PC.
- Permissões por UUID (dono, amigo, jogador) conferidas em código, com "sim" do dono para ações perigosas. Tudo desligado por padrão.
- Sessão separada para o dono; chat e notas de jogadores chegam a ela como dados não confiáveis.
- "claude, pare" obedecido dentro do mod.
- Autenticação por chave de API (padrão) ou pelo login do Claude Code.
- Nome e palavras de chamada configuráveis; mensagens em pt_br e en_us.
- Protocolo v1 documentado; Gradle Wrapper; licença GPL-3.0-or-later.

### Alterado
- Mod e programa renomeados para `companheiro`; comando `/companheiro spawn|remove|status`.
- "claude.ai" e "claude-ia" não acordam mais o NPC.

## [0.1.0]
- NPC (via Carpet) que conversa pelo chat e olha para quem fala, ligado a uma sessão do Claude Code sem acesso ao PC.
