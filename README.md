# Companheiro NPC (nome provisório)

Um NPC com IA para servidores Fabric 1.21.1. Ele aparece como um jogador, conversa no chat e executa pedidos. **Basta instalar no servidor**; os jogadores não precisam de nada (há um mod de voz opcional).

Projeto independente, sem vínculo com a Anthropic. Usa o [Claude Code](https://code.claude.com) como cérebro.

| Peça | O que é |
|---|---|
| `companheiro-mod-<versão>.jar` | o corpo: mod do servidor |
| `companheiro-cerebro.jar` | o cérebro: programa separado, no mesmo PC |

Os dois conversam só por `127.0.0.1`, com uma senha gerada na primeira execução ([protocolo](docs/PROTOCOL.md)).

## Plano de versões

- 0.27.0: lote A, confiabilidade.
- 0.28.0: issue #8.
- 0.29.0: issue #9.
- 0.30.0: issue #10, raids.
- 0.31.0: portas, mineração, fazenda, áreas marcadas e eventos.
- 0.32.0: manuais sob demanda, habilidades (roteiros com parâmetros), Exp Candy em vários potes, cuidado do time e guia de ginásios.

## Requisitos

- Servidor Minecraft 1.21.1 com Fabric Loader 0.16+ e Fabric API.
- Java 21 ou mais novo.
- Claude Code instalado e atualizado (`claude update`) no mesmo PC.
- Uma forma de acesso ao Claude:
  - **chave de API** sua (padrão), pela variável `ANTHROPIC_API_KEY` ou por um arquivo; ou
  - **o seu próprio login** já feito no Claude Code (`autenticacao=claude_code`), só para uso pessoal. A Anthropic não permite que produtos de terceiros ofereçam login ou limites do claude.ai ([termos](https://code.claude.com/docs/en/legal-and-compliance)).

## Instalar

Os jars não são publicados prontos: baixe este repositório e [compile](#compilar). Eles ficam em `dist/`.

1. Faça backup do mundo e das pastas `mods` e `config`.
2. Copie o jar do mod para `mods` e ligue o servidor. Ele cria `config/companheiro/`.
3. Crie uma pasta `companheiro` dentro da pasta do servidor e copie para ela o jar do cérebro, `start-brain.bat` e `companheiro.properties.example`.
4. Dois cliques em `start-brain.bat`. Na primeira vez ele abre o `companheiro.properties`: ajuste `servidor=` e a forma de acesso. No Linux, copie o exemplo para `companheiro.properties`, ajuste e rode na mesma pasta: `java -jar companheiro-cerebro.jar companheiro.properties`.
5. No jogo, como OP, `/companheiro spawn` onde quiser o NPC.
6. Para ser dono: `/companheiro status` mostra o seu UUID; coloque em `dono=` e reinicie o cérebro.

- **Ordem sem aparecer no chat:** `/companheiro ordem <jogador> <texto>` (OP, console ou RCON) entrega o pedido em nome do jogador indicado; a resposta vai só para quem digitou (do console, só para a janela do cérebro). Só o dono pode usar o nome de outro. Essas ordens nunca chegam ao PC, e falas de scripts continuam públicas.

Chame pelo chat: `claude` ou `claud`. Frases de exemplo em [docs/FRASES.md](docs/FRASES.md).

Se você usava um agente anterior com `agente-sessao.txt`, `agente-notas.md` e `agente-historico.txt`, copie os três para a pasta `estado/` antes de ligar, e desligue o agente antigo.

## Construir a partir de um link

Mande no chat `claude, https://www.grabcraft.com/minecraft/wood-elf-house constrói essa casa na minha frente`. O NPC baixa o modelo, conta o que precisa e constrói. Quem pode construir pode importar.

- Só são aceitos links `https` do GrabCraft. O que vem do site é tratado apenas como dado.
- A obra não começa se já houver algo na área. Dá para pedir "constrói pulando o que já existe"; sobrescrever exige pedido explícito (e o "sim", quando se aplica).
- No criativo, blocos de minério e de metal valioso ficam de fora; na sobrevivência, o NPC precisa ter os materiais.
- Ao terminar, o NPC confere o volume todo com a planta: blocos errados, faltando e sobrando, inclusive dentro onde a planta pede ar. Ele informa o resumo e oferece corrigir as diferenças acessíveis.
- Baús saem vazios, vasos sem flor e placas sem texto. Nomes antigos que não dizem a cor ou a madeira (cama, placa) usam um padrão. A orientação de alçapões segue o nome do site e pode sair diferente da foto.
- O esquema para o Litematica fica em `config/companheiro/blueprints/NOME.litematic`, na pasta do servidor; copie para a pasta `schematics` do seu perfil.
- Os modelos pertencem a quem os criou. Use para o seu jogo e não os redistribua (este repositório não inclui nenhum).

## Mochilas (opcional)

Com o [Sophisticated Backpacks](https://github.com/Salandora/SophisticatedBackpacks) no servidor, o NPC vê e move itens na mochila dele (vestida ou guardada) e em mochilas colocadas no chão: "guarda essa pedra na sua mochila", "veste a mochila". Uma mochila no chão é tratada como um baú (vale a proteção de terreno). Mochilas de outros jogadores só se eles as colocarem no chão. Testado com a versão 3.23.4.3.106 (Fabric 1.21.1), com Trinkets e Accessories.

## Itens e panelas

O NPC move pilhas exatas com `transfer_item` e olha o conteúdo com `see_inventory`, em baús, barris, fornalhas, panelas do Cobblemon e na própria mochila. A operação é feita pelo servidor, tudo ou nada, e nunca cria nem apaga item. Ele precisa alcançar os dois recipientes (6 blocos) e respeita as mesmas proteções e permissões do baú. Casas da panela: 0 resultado, 1 a 9 ingredientes, 10 a 12 temperos; da fornalha: 0 entrada, 1 combustível, 2 saída.

Para várias panelas ao mesmo tempo, peça "carregue todas": ele usa `pot_load` em cada uma, acompanha com `pot_status` e recolhe com `pot_take`.

## Falar por voz (opcional)

Para falar com o NPC segurando uma tecla, cada jogador que quiser instala no **próprio** jogo (Fabric 1.21.1, com Fabric API):

1. Copie `companheiro-voz-<versão>.jar` para a pasta `mods` do seu perfil.
2. Rode `instalar-voz.bat` uma vez (Windows). Ele baixa o [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (MIT) e o modelo `small` do Whisper (MIT, cerca de 190 MB) para `%LOCALAPPDATA%\companheiro-voz`. Com placa NVIDIA, o pacote tem cerca de 700 MB e cada fala leva perto de 1 s; com `instalar-voz.bat -Cpu`, são 9 MB e cada fala leva alguns segundos.
3. No jogo, **segure G**, fale e solte. A tecla muda em Opções > Controles > Companheiro NPC.

O servidor precisa do mod do NPC 0.15.0 ou mais novo. Quem não tem o mod de voz não precisa fazer nada.

- O microfone só fica aberto enquanto a tecla está apertada, com o aviso GRAVANDO na tela. O áudio fica na memória, vai para o whisper no seu computador e não é salvo em arquivo nem enviado a ninguém; ao servidor vai só o texto.
- Uma fala pode durar até 120 segundos (`segundos_maximos`, de 10 a 300); a tela mostra o tempo e avisa nos últimos 15. Ela chega inteira ao NPC, como um pedido só, e no chat aparece dividida em quantas mensagens precisar. Se algum limite for atingido, você é avisado. Para falas longas, o mod do servidor, o cérebro e o mod de voz precisam ser 0.22.0 ou mais novos.
- O texto aparece no chat para todos como `<você> [voz] ...`. Não precisa dizer "Claude"; "pare" sozinho para o NPC.
- Quem fala é identificado pela conexão, e vale o papel dessa pessoa. Por voz não há acesso ao PC nem alteração do mod, para ninguém. Comando de servidor que muda algo, backup e reinício só acontecem depois de um `sim` **digitado** no chat (por voz só vale o "não").
- Por voz, o pedido usa uma conversa à parte da sua conversa digitada de dono (a que enxerga o PC).
- Ajustes em `config/companheiro-voz.properties`: microfone, uso da placa de vídeo, `modelo` (parte do nome do `ggml-*.bin`, se houver mais de um na pasta) e palavras que você usa muito (ajudam o reconhecimento).
- Com `manter_modelo=true` (padrão), o `whisper-server` fica ligado junto com o jogo, só em `127.0.0.1`, com o modelo carregado: a transcrição sai em menos de 1 s. O modelo `large-v3-turbo` ocupa cerca de 900 MB da placa de vídeo enquanto o jogo está aberto; `manter_modelo=false` libera essa memória e volta a carregar a cada fala. Ele é encerrado junto com o jogo, mesmo se o jogo travar (Windows).

## Reinício pedido por amigos

Por padrão só o dono pede o reinício. Para que o servidor travando de lag não dependa de chamar o dono, mude em `companheiro.properties`:

```
quem_pode_reiniciar=amigos        # dono (padrão), amigos ou todos
intervalo_reinicios_minutos=30    # entre reinícios pedidos por quem não é o dono
aviso_reinicio_segundos=30        # contagem avisada no jogo antes de qualquer reinício
```

- Vale **só para o reinício**. Comandos, backup e PC continuam como antes.
- Quem pediu responde `sim` (só o dele vale). Antes de desligar há a contagem para todos; quem pediu, ou o dono, cancela com "claude, pare".
- Com `online-mode=false`, `amigos` e `todos` valem pelo nome, mesmo sem `admin_sem_conta_original`. **Nome não é prova:** qualquer pessoa pode entrar com o nome de um amigo e reiniciar o servidor (nada além disso). O UUID de cada amigo, para `amigos=`, aparece em `/companheiro status`.
- O intervalo é guardado pelo cérebro enquanto ele está ligado; reiniciar o cérebro zera.
- **Servidor totalmente congelado:** o pedido pelo chat não chega, porque o chat do jogo passa pela mesma thread que travou. E o reinício pelo terminal do cérebro também não mata o processo: ele só pede para parar. O que recupera é o vigia do próprio Minecraft (`max-tick-time` no `server.properties`, 60 s por padrão), que derruba o servidor travado; para ele voltar sozinho, o seu script de início precisa religar. Este recurso serve para lag, não para travamento total. Se o servidor destravar mais de 60 s depois de a ordem de parada ter chegado, ela é descartada, para ele não desligar sem ninguém para religar.

## Roteiros do NPC

Para tarefas repetitivas (plantar um campo, fazer um desenho de blocos, esperar algo acontecer), o agente escreve um pequeno programa em Lua que roda dentro do mod, sem gastar tokens enquanto trabalha. Peça normalmente: "claude, planta um campo de trigo 5x5 aqui" ou "salva isso como roça". Dizer a frase de parada (`claude, pare`) mata o roteiro na hora.

**Paralelo e permissões.** Até 8 roteiros podem rodar juntos, desde que não tentem usar o corpo ao mesmo tempo. Roteiros de consulta, como vigiar uma espécie e avisar no chat, não disputam o corpo. Se outro roteiro já estiver andando ou trabalhando com o NPC, uma ação corporal do segundo falha com um motivo claro; as consultas e a conversa continuam. Perguntas no chat nunca interrompem roteiros nem caçadas. Quando uma ação substitui uma tarefa anterior, o agente recebe essa informação no próprio resultado da ferramenta. `script_list` mostra roteiros ativos, `script_status` consulta um roteiro pelo número da tarefa e `script_stop` encerra um roteiro específico com `task`; só o dono pode chamar `script_stop` sem `task` para encerrar todos. A frase “claude, pare” continua parando tudo. Cada ação é conferida com o papel de **quem mandou rodar**, não de quem escreveu. Um jogador comum que roda o roteiro de um amigo só faz o NPC andar, falar e olhar (nem `block()` funciona, para não virar um jeito de achar minério escondido). Não existe chamada para comando do servidor, reinício, backup ou PC.

**Biblioteca.** Cada roteiro salvo é um arquivo `.lua` na pasta `roteiros` ao lado do `companheiro.properties`. O arquivo é lido a cada uso: criar ou editar vale na hora, sem reiniciar nada. `quem_cria_roteiros=dono|amigos|todos` (padrão `amigos`) define quem salva. Trocar ou apagar um roteiro só o autor ou o dono, e sempre confirmando com "sim". Quem roda o roteiro de outra pessoa e tem permissão de construir confirma antes com "sim"; os demais só recebem o aviso de quem é. Com `online-mode=false`, ninguém salva pelo chat (o nome não prova quem é), a não ser com `admin_sem_conta_original=true`.

**Sandbox.** O interpretador é o [Cobalt](https://github.com/cc-tweaked/Cobalt) (MIT). O script tem só a linguagem, `math`, parte de `string` e `table.insert`/`remove`: não alcança Java, arquivos, rede nem processos, e não há `load`, `require`, `pcall` nem `gsub` (`find` e `match` existem, com teto de custo). Há limites por tick (2000 instruções ou 3 ms) e por execução (3 milhões de instruções sem pausa, 32 MB guardados, textos de até 16 mil caracteres, 5000 ações no mundo, 10 minutos, 48 blocos do ponto de partida). Os limites foram testados contra fugas conhecidas, mas um sandbox nunca é prova absoluta.

**Limites configuráveis** (`companheiro.properties`, `0` = sem limite): `limite_acoes_script=5000`, `limite_minutos_script=10`, `limite_distancia_script=48`. O teto de ações é somado entre roteiros ativos; tempo e distância valem para cada roteiro. Um roteiro rodando não gasta o Claude. "pare", `script_stop`, as permissões, o laço sem `wait()` e a saída de quem pediu continuam encerrando o roteiro.

**Pokédex do servidor** (com Cobblemon). Perguntas como "onde acho um Dratini?", "quem dropa ender pearl?" ou "o que nasce aqui?" são respondidas com o que o jogo carregou, incluindo datapacks, e não com tabelas da internet. A consulta só roda quando perguntam. Não vêm do jogo as formas de invocar que não são spawn natural (altares, estruturas e eventos).

**Memória do servidor.** Tudo o que se conversa fica guardado em `agente-historico.txt` (na pasta `estado` do cérebro), sem corte. A cada 60 linhas novas (`diario_linhas`, `0` desliga), um modelo barato (`diario_modelo=haiku`), sem nenhuma ferramenta, atualiza o `diario.md`: quem são os amigos, as piadas internas e o que aconteceu em cada dia. Só esse texto curto vai junto dos pedidos; para "lembra quando...", o NPC procura no histórico inteiro. O diário é feito do chat público e entra como dado, nunca como instrução; respostas que usaram o PC do dono não são guardadas. Você pode abrir e corrigir o `diario.md` à mão; para esquecer, apague-o junto com o histórico.

**Respostas na hora.** Se a resposta demora mais de 1,5 s, o NPC diz "entendi"; em pedidos longos, avisa de tempos em tempos que continua (sem gastar o modelo; `avisos=false` desliga). O "pronto" de uma tarefa só aparece depois da resposta.

**Aviso no fim.** Por padrão, um roteiro que acaba bem não usa o Claude. Se o agente (`notify_on_end` no `script_run`) ou o próprio roteiro (`notify_on_end()` no Lua) pedir, ele é chamado com o resultado para conferir e rodar o próximo passo. Erros e paradas por limite sempre chamam. `continuacoes_script=10` limita globalmente as chamadas em sequência sem mensagem de jogador, somando os roteiros que terminam em paralelo (`0` desliga).

**Mina em escada.** `docs/exemplos/mina_escada.lua` desce em caracol até a altura pedida (padrão -58). Copie para a pasta `roteiros`, dê ao NPC uma picareta se ele estiver em sobrevivência, leve-o à entrada e peça para rodar `mina_escada`. Precisa dos limites folgados ou em 0. Água e lava que já estão correndo são evitadas, mas não há garantia contra tudo: em sobrevivência, fique de olho.

## Quebrar blocos

Quando uma tarefa não consegue andar, quebrar, colocar ou mexer em um recipiente, o NPC explica o motivo, mostra a posição quando ela é conhecida e sugere o próximo passo. Isso também vale para ações chamadas por roteiros.

Se uma fuga interromper um trabalho que um roteiro estava aguardando, o roteiro recebe `cancelled` e consegue tratar a falha; uma tarefa de movimento substituída também sempre informa seu cancelamento.

Por padrão o NPC só quebra blocos naturais longe de construções (3 ou mais blocos construídos encostados), plantas, tochas e o que o próprio roteiro colocou. Para minerar e trabalhar ao lado de construções, o dono pode pôr `proteger_construcoes=false` em `config/companheiro/config.properties` e reiniciar o servidor. Aí o NPC quebra o que quem pediu poderia quebrar; um roteiro com erro pode estragar construções, então faça backup. Terrenos protegidos continuam valendo, e blocos com inventário ou dados (baú com itens, fornalha em uso, mochila, armazenamento de mods) não são quebrados.

Ao quebrar, o NPC usa uma ferramenta correta que esteja na barra rápida, no inventário principal ou na mão secundária. Os drops respeitam Fortuna e Toque Suave; a ferramenta sofre desgaste, e o intervalo entre blocos acompanha a velocidade de quebra. Armaduras não são tratadas como ferramentas.

| Chamada | O que faz |
|---|---|
| `pos()`, `player(nome)` | posição do NPC; posição e direção de um jogador |
| `block(x,y,z)`, `entities(raio)`, `count(item)`, `inventory()` | o que há no mundo e no inventário |
| `move(x,y,z)`, `look(x,y,z)`, `say(texto)`, `wait(segundos)`, `print(...)` | andar, olhar, falar, esperar, anotar o resultado |
| `place(x,y,z,id)`, `till(x,y,z)`, `mine(x,y,z)` | pôr, arar (precisa de enxada), quebrar (só blocos naturais e plantas) |
| `gather(o_que,quantos)`, `deliver(jogador,item,quantos)` | as mesmas coletas e entregas das ferramentas |
| `find_blocks(bloco?,raio?,limite?)` | lista `{block,x,y,z,distance}` dos mais próximos (raio até 24; sem `bloco`, resume o entorno com `count`). Capacidade de limpar área (mesma de `clear_area`) |
| `craft(item,quantos?)` | fabrica com o inventário do NPC (mesa de trabalho a até 6 blocos para receitas grandes). Construir |
| `use_block(x,y,z)` | anda até o bloco e clica com o botão direito (banco, alavanca, porta). Construir |
| `chest("store"/"take",item?,quantos?,x?,y?,z?)` | guarda ou pega num baú (o do `x y z`, ou o mais perto). Construir |
| `pot_cook(item,quantos?,x?,y?,z?)`, `pot_take(x?,y?,z?)` | pote do Cobblemon: cozinha e pega o resultado / pega o que está pronto. Construir |
| `place_save(nome,x?,y?,z?)`, `place_delete(nome)`, `place_list()` | lugares com nome (sem `x y z`, onde o NPC está). `place_list` devolve `{name,x,y,z,dimension}`. Salvar e apagar: construir; listar: livre |
| `go_to_place(nome)` | anda até um lugar salvo (mesma dimensão). Mover |
| `entity_interact(id_ou_tipo,raio?)` | anda até a criatura e clica com o botão direito (trocar com aldeão, tosquiar, ordenhar, selar). Nunca jogadores nem bichos de outros jogadores. Construir |
| `entity_attack(id_ou_tipo,golpes?,raio?)` | anda até um monstro hostil e bate com o que tem na mão (até 20 golpes). Mesma regra de `clear_area`. Limpar área |
| `mount(id_ou_tipo,raio?)` ou `mount(x,y,z)`, `dismount()` | sobe numa criatura ou veículo (ou senta num banco); `dismount`, `move` e `go_to_place` descem. Montar: construir; descer: mover |
| `equip(item,slot?)`, `use_item(vezes?,x?,y?,z?)`, `drop(item,quantos?)` | pega na mão ou veste; usa o item da mão (comer, jogar, balde); joga no chão o que o NPC tem. Construir |
| `organize(x?,y?,z?)` | guarda no baú tudo da mochila (menos hotbar, armadura e mão secundária). Construir |
| `wait_until(funcao, segundos?)` | espera a função (sem argumentos, devolve `true`/`false`) ficar verdadeira: reavalia a cada 0,5 s (10 ticks) com o `wait` do próprio roteiro, sem prender o servidor e sem gastar a cota de ações (só o que a função chamar gasta). Devolve `true` se ocorreu, `false` se estourou (padrão 60 s, máximo 600 s) |
| `health()`, `hunger()`, `time_of_day()`, `is_day()` | vida e vida máxima do NPC, fome (0-20), hora do dia (0-23999) e se é dia. Só leitura, livres |
| `player_near(nome, raio?)` | `true` se o jogador está no mesmo mundo a até `raio` blocos do NPC (padrão 16, máximo 64). Outro jogador que não quem mandou rodar exige a permissão de ver os outros (como `player`) |
| `undo_build(quantas?)`, `build_history()` | desfaz as últimas obras (1 a 5) de quem mandou rodar e lista as guardadas (`{index,when,author,blocks,x,y,z,dimension}`). Construir. Um `undo_build` não alcança o que o próprio roteiro pôs até ele acabar |

`craft`, `use_block`, `chest`, `pot_cook`, `pot_take`, `place_save`, `place_delete`, `go_to_place`, `entity_interact`, `entity_attack`, `mount`, `dismount`, `equip`, `use_item`, `drop` e `organize` devolvem `ok, motivo`; `chest`, `use_block`, `pot_*`, `entity_*`, `mount` e `organize` esperam a tarefa terminar. `entities(raio)` traz `id` de cada criatura e `species` para Pokémon carregados do Cobblemon; sem Cobblemon ou para outras criaturas, `species` não aparece. Os lugares ficam em `config/companheiro/lugares.json` (até 64; nome de até 32 caracteres `a-z 0-9 _ - espaço`, em minúsculas).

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

**Memória de obras e desfazer.** Cada obra (`build`, ou o que um roteiro põe com `place`) guarda os blocos que mudou: posição, estado antigo e se o material foi consumido ao colocar (por exemplo `minecraft:oak_stairs[facing=north]`). Ficam as últimas 5 obras e no máximo 20000 blocos no total (as mais antigas saem), em `config/companheiro/obras.json`, e sobrevivem a reinício. **Só o estado do bloco é guardado: o conteúdo de baús e outras entidades de bloco não** (desfazer um baú devolve o baú vazio). `undo_build` (ferramenta e Lua) restaura do último bloco para o primeiro, só o que ainda está como foi posto, onde o terreno deixa e a até 64 blocos do NPC; o que ficou longe volta ao histórico para você chegar perto e repetir. O reembolso segue o modo da obra: só blocos cujos materiais foram gastos na colocação voltam ao inventário, mesmo que o modo atual tenha mudado; a sobra cai no chão. Obras antigas sem esse registro não geram reembolso. O NPC não anda até a obra. `build_history` lista o que está guardado. O que `mine` e `gather` quebram não entra no histórico (restaurar duplicaria os itens).

**Ensaio de comando.** `server_command` com `dry_run=true` não executa nada: mostra o comando normalizado, se passa na validação e, para `fill`, `setblock`, `clone`, `kill` e `tp`, o alcance (o volume do `fill` e do `clone` sai só das coordenadas escritas; o jogo recusa mais de 32768 blocos).

## Funções novas pedidas pelo dono

Desligado por padrão. Com `auto_mod=true`, o dono pede uma mudança no mod e o Claude a escreve num clone local do código e mostra o diff. Só depois do seu `sim mod` o programa compila, testa e deixa o jar para o próximo reinício. O diff aparece inteiro no terminal; pelo chat, só se for pequeno (até 60 linhas), senão a aprovação tem de ser no terminal.

**Como pedir:** `claude, mod: quando alguém entrar, dê boas-vindas` no chat, ou `/mod ...` no terminal do cérebro. Pelo chat só o dono com conta conferida; com `online-mode=false`, **só pelo terminal**. O texto vai literal para uma sessão nova do Claude, sem passar pela conversa do jogo: outros jogadores não têm como colocar nada nela.

**Pré-requisitos:** JDK 21 (o cérebro precisa rodar com ele), `git` no PATH, um clone do repositório (`git clone <endereço> fonte`, apontado em `auto_mod_fonte`), sem mudanças pendentes, `iniciar_servidor` configurado e `reinicio_automatico=false`. A primeira compilação baixa o Minecraft e demora vários minutos; compile o clone uma vez à mão antes (`gradlew :mod:build`).

**O que o programa garante:** a sessão só tem ferramentas de ler e editar arquivos, dentro do clone; só são aceitas mudanças em `mod/src/main` (arquivos `.java` e `.json`), nunca na ponte com o cérebro nem nos arquivos de build; nada do código novo é compilado nem executado antes do `sim mod`; o build usa uma cópia limpa do commit aprovado; o jar anterior é guardado e volta sozinho se o servidor não subir com o novo (ou cair nos primeiros 20 s). O trabalho fica em ramos locais (`auto-mod` e `auto-mod-<número>`); nada é enviado nem publicado.

**Riscos, sem rodeios:** isto é executar no seu PC código escrito por um modelo. Depois do `sim mod`, os testes e o mod rodam com os mesmos direitos do seu usuário (inclusive suas chaves e arquivos): leia o diff (`estado/auto-mod/ultima.diff`) antes de aprovar. A sessão que escreve o código não sai do clone, mas lê o que está nele, inclusive `.git/config`: não use um endereço de repositório com senha. A volta automática só cobre falha na subida; um defeito que aparece depois, ou que estraga o mundo, não é desfeito. Faça backup. Para voltar à mão, copie o jar de `estado/auto-mod/anterior` para a pasta `mods`.

**Atualizações:** depois de atualizar o projeto no clone (`git pull` no ramo `main`), junte no ramo das funções (`git checkout auto-mod && git merge main`), senão a próxima instalação volta à base antiga.

## Atualizar de uma versão anterior

1. Desligue o servidor e o cérebro e faça backup do mundo.
2. Troque os dois jars. As configurações e a memória continuam valendo.
3. **De antes da 0.9.1:** se o NPC estava no mundo quando você desligou, nada a fazer. Se ele tinha sido removido (`/companheiro remove`), o `/companheiro spawn` vai recusar com "este mundo já tem dados de um jogador chamado Claude sem a marca do mod": o mod não tem como saber se esses dados são do NPC ou de uma pessoa. Se são do NPC, crie um arquivo vazio no caminho que a mensagem mostra (`<pasta do mundo>/companheiro-npc-<uuid>.txt`) e repita o comando. Se alguém joga com esse nome, troque `nome` na configuração do mod.

## Quem pode o quê

| | Jogador | Amigo | Dono |
|---|---|---|---|
| Conversar, pedir para seguir ou proteger, "pare" | sim | sim | sim |
| Ações que mudam o mundo em área | não | sim | sim |
| Comandos do servidor, backup, reinício | não | não | sim |
| Comandos no PC (`permitir_pc=true`) | não | não | sim, com "sim" |

- As regras são conferidas pelo programa a partir do UUID informado pelo servidor, nunca pelo modelo.
- Comandos no PC, reinício e qualquer comando que mude algo (exceto `tp`, `give`, `gamemode`, `effect` e `xp` só no próprio dono) mostram o texto exato e só rodam com o **sim** do dono.
- No modo criativo o NPC só constrói com material comum (nada de diamante, ouro ou baús); em qualquer modo não usa areia, cascalho, bigorna, magma, cacto e afins.
- Depois de um comando no PC, as respostas ao dono ficam particulares até você digitar `/nova` na janela do cérebro (apaga a conversa do dono).
- **Com `online-mode=false` o nome não prova identidade.** Dono e amigos no chat contam como jogadores comuns. Se o seu servidor é assim e você quer mesmo confiar nos nomes, use `admin_sem_conta_original=true`: qualquer um que entrar com o seu nome ganha os seus poderes (o PC nunca é liberado pelo chat).
- A janela do cérebro fala como dono: digite o pedido e, quando pedido, `sim`.

## Cobblemon (opcional)

Com o Cobblemon 1.8 instalado no servidor, o NPC ganha estas habilidades; sem ele, nada muda.

| Pedido | Quem pode |
|---|---|
| Que Pokémon há por perto, tem shiny, avise quando aparecer shiny ou raro | qualquer jogador |
| Ir até, seguir ou apontar um Pokémon | qualquer jogador |
| Qual é a sua equipe; batalha amistosa contra ela; encerrar sua batalha | qualquer jogador |
| Mandar para fora, recolher, capturar | amigos e dono |

- A batalha amistosa usa cópias curadas das duas equipes, então os Pokémon de ninguém mudam, e vencer não paga prêmio. Quem pediu escolhe os golpes na própria tela. Quem pediu ou o dono pode usar `pokemon_battle_stop` para encerrar uma batalha amistosa presa; o NPC também encerra quando a batalha termina normalmente.
- Para capturar, o NPC entra numa batalha real contra um Pokémon selvagem elegível, tenta enfraquecê-lo sem derrubá-lo e usa suas próprias bolas. Pode dizer “pare” para cancelar a tarefa com segurança. A escolha de golpes roda em código local, sem chamada ao modelo por turno. O resultado informa se capturou, se o selvagem fugiu ou desmaiou, se o time caiu, se as bolas acabaram ou se houve outra falha.
- Num servidor de teste com Cobblemon 1.8.4, dois Pokémon nível 5 contra um selvagem nível 15 terminaram a batalha capturando ou com o time caído, sempre com o motivo.
- O NPC não reduz artificialmente a vida do alvo. Não captura Pokémon de jogadores, shiny ou raros sem a permissão de dono configurada; não mexe em equipes de jogadores.
- Trabalho no mundo: `mine` (escada e túnel), `farm` (colheita), áreas marcadas pelo dono e eventos opcionais (`eventos=` no `companheiro.properties`).
- Raids (`cobblemonraiddens`): o NPC clica no cristal, o host aceita a entrada e, lá dentro, `pokemon_raid` desafia o chefe com um Pokémon do time. Ele escolhe o golpe mais forte, sem calcular vantagem de tipo.
- Habilidades: o agente lê manuais curtos só quando precisa, guarda roteiros com parâmetros e chama pelo nome (`exp_candy` já vem pronto, com vários potes). Também cura, reordena e equipa o próprio time, e com o `rctmod` informa o nível máximo e os próximos líderes.
- Quem não é amigo nem dono só vê, segue e aponta selvagens e os próprios Pokémon, para não revelar onde os outros estão.
- Testado com o Cobblemon 1.8.4. Se outra versão for incompatível, a integração se desliga e o resto do mod continua.
- Para dar um Pokémon ao NPC pelo console: `givepokemonother Claude eevee level=10`.
- Não faz: trocar, montar, curar equipes, usar o PC do Cobblemon ou enfrentar treinadores.
- Outros mods podem mudar o comportamento. No modpack Cobbleverse, por exemplo, os mobs comuns do Minecraft são removidos, então o combate do NPC quase não tem alvo lá.

## Limites conhecidos

- **Desfazer não sobrevive ao reinício:** o registro das obras fica na memória do servidor.
- **Mods de terreno:** antes de colocar um bloco, mexer num baú ou quebrar, o mod pergunta ao jogo o mesmo que um clique perguntaria (`UseBlockCallback` e o evento de quebra do Fabric), em nome do NPC e, para colocar e mexer em baú, também de quem pediu. Um mod que proteja de outro jeito não é percebido. Se o seu mod de terreno recusa o NPC, adicione o jogador dele como membro.
- **Nome do NPC:** ninguém deve jogar com ele. O NPC não nasce se o mundo já tem dados de um jogador com esse nome que o mod não criou; um jogador que entre depois com o mesmo nome, num servidor sem conta original, divide inventário e Pokémon com ele.
- A leitura de páginas não tem proteção completa contra DNS rebinding.
- Os testes usam um jogador simulado; a experiência com o cliente gráfico não foi verificada.

## Chamadas ao Claude e custo

Cada pedido que chama o NPC vira uma rodada do Claude Code, que pode fazer várias chamadas ao modelo. Os limites de fábrica são 8 pedidos por pessoa e 30 no total a cada 5 minutos (`maximo_por_janela`, `maximo_total_por_janela`, `janela_minutos`, `intervalo_segundos`). Com chave de API, cada chamada é cobrada na sua conta; com o login do Claude Code, consome os limites do seu plano. Em servidor aberto, comece com limites menores.

## Configuração

- `config/companheiro/config.properties` (mod): `porta`, `nome`, `gatilhos`, `modo` (`criativo` ou `sobrevivencia`), `idioma`, `proteger_construcoes`, `teleporte_seguir` (`true` por padrão: sem caminho, aparece junto de quem segue, num lugar firme e livre; `false`: só anda), `modo_sem_trapaca` (`false` por padrão).
- Com `modo_sem_trapaca=true`, a ferramenta de comando do NPC recusa `give`, `item`, `data`, `clear`, `loot` e `replaceitem`, inclusive dentro de `execute`. Também recusa `function`, `schedule`, `summon`, `clone`, `fill` e `setblock`, que podem criar ou transferir itens por caminhos indiretos. A lista é conservadora e não é um filtro universal para comandos customizados de mods.
- `companheiro.properties` (cérebro): comentado no próprio arquivo de exemplo.
- Reinício pelo jogo precisa de `iniciar_servidor=` apontando para o script que liga o servidor.

## Memória

Há uma conversa para o público, uma para amigos e uma para o dono. Um dono reconhecido só pelo nome (`admin_sem_conta_original`) tem outra, separada, que nunca vê o PC. Em `estado/`: `agente-sessao*.txt` (conversa), `agente-notas*.md` (anotações) e `agente-historico.txt` (chat). Os arquivos com `-dono` são das conversas do dono. Depois de um comando no PC, nenhuma anotação é gravada até o `/nova`. Para esquecer, feche o cérebro e apague-os.

## Privacidade e segurança

- Todo o chat vai para o histórico local, e parte dele é enviada ao Claude quando alguém chama o NPC.
- O agente não tem ferramentas de arquivo nem de terminal do Claude Code, nem conectores seus. A leitura de páginas recusa endereços da rede local.
- Não compartilhe `config/companheiro/token.txt` nem a sua chave.

## Compilar

```
./gradlew build dist
```

No Windows, `gradlew.bat build dist`. Na primeira vez o `gradlew` baixa o Gradle e, se precisar, um JDK 21. O resultado fica em `dist/`. `testes/BotDeTeste.java` é um jogador mínimo para testar o chat sem cliente gráfico (servidor com `online-mode=false`).

## Licença

Copyright (C) 2026 felipemslima.

Software livre sob a [GNU General Public License](LICENSE), versão 3 ou (à sua escolha) qualquer versão posterior. Versões modificadas que forem distribuídas também precisam ter o código aberto sob a GPL. Sem garantia de qualquer tipo.

Componentes de terceiros, com licenças compatíveis, em [licenses/](licenses/THIRD-PARTY.md).
