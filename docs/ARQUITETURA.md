# Arquitetura

Dois programas no mesmo PC, que só conversam por `127.0.0.1`:

| Módulo | O que é | Pacote raiz |
|---|---|---|
| `mod/` | o **corpo**: mod Fabric 1.21.1 no servidor. Cria o jogador falso do NPC, anda, constrói, executa ações e roteiros Lua. Não decide o que é permitido | `br.companheiro.mod` |
| `cerebro/` | o **cérebro**: programa Java separado. Recebe o chat, decide quem pode o quê, conversa com o Claude Code e manda ações ao mod | `br.companheiro.cerebro` |

## Fluxo de um pedido

1. Um jogador escreve no chat. O mod (`CompanheiroMod`) vê a mensagem; se for "claude, pare", o próprio mod para o NPC na hora (`Gatilhos`), sem consultar ninguém. Senão manda `chat` (nome, uuid, texto) ao cérebro pela **ponte** (`mod/bridge/Ponte`, WebSocket em `127.0.0.1`, primeira mensagem tem de ser `auth` com a senha de `config/companheiro/token.txt`; protocolo em [PROTOCOL.md](PROTOCOL.md)).
2. No cérebro, `jogo/Conexao` recebe a mensagem. `Cerebro` registra no histórico, confere a palavra de chamada (`ferramentas/Gatilho`), calcula o papel de quem falou (`seguranca/Permissoes`), aplica os limites de uso (`ia/Limite`) e escolhe a conversa (pública, de amigos ou do dono; memória em `ia/Memoria`).
3. `ia/SessaoClaude` mantém um processo `claude -p` aberto. As únicas ferramentas dele são a busca na web e as do servidor MCP do cérebro (`ia/McpServidor`, HTTP em `127.0.0.1`, uma senha por sessão).
4. Quando o modelo chama uma ferramenta, `ferramentas/Ferramentas` confere em código se **quem pediu** tem a capacidade (`Permissoes.pode`) e, nas ações sensíveis, pede o "sim" (`seguranca/Confirmacao`). Só então manda um `request` ao mod pela mesma ponte. Lista completa em [FERRAMENTAS.md](FERRAMENTAS.md).
5. No mod, `actions/Acoes` (e `AcoesPokemon`) executa na thread do servidor, usando `npc/`, `trabalho/`, `obras/`, `lugares/` e `script/`. A resposta volta como `response`.
6. O texto final do modelo é ajustado para o chat (`Texto`) e enviado de volta com `say`.

## Onde ficam permissões e confirmação

Tudo no **cérebro**, nunca no modelo e nunca no mod (o mod confia no cérebro autenticado):

- `cerebro/seguranca/Permissoes`: papéis (jogador, amigo, dono) e capacidades (`CONVERSAR`, `MOVER`, `LIMPAR_AREA`, `CONSTRUIR`, `GRAVAR_ROTEIRO`, `COMANDO`, `BACKUP`, `REINICIAR`, `PC`). O papel vem do uuid informado pelo servidor.
- `cerebro/seguranca/Confirmacao`: o "sim" do dono, de uso único, no prazo e só de quem pediu.
- `cerebro/ferramentas/Ferramentas`: liga cada ferramenta a uma capacidade e decide quando pedir confirmação.
- `cerebro/ferramentas/Comandos`: valida comandos do servidor e diz quais pedem "sim"; `Computador` roda comandos no PC só depois disso.
- Roteiros Lua: o cérebro calcula o conjunto de permissões de quem mandou rodar e o `mod/script/Executor` só atende o que esse conjunto cobre.

## Pacotes do cérebro (`br.companheiro.cerebro`)

| Pacote | Classes | Responsabilidade |
|---|---|---|
| (raiz) | `Principal`, `Cerebro`, `Config`, `Pedido`, `Turno`, `Texto`, `Idioma` | partida do programa, orquestração, configuração, o pedido da vez, textos |
| `ia/` | `SessaoClaude`, `McpServidor`, `Pensador`, `Memoria`, `Limite`, `Tarefas` | conversa com o Claude Code, servidor MCP, memória, limites de uso, quem mandou o NPC fazer o quê |
| `jogo/` | `Conexao`, `Jogo` | cliente do protocolo com o mod |
| `ferramentas/` | `Ferramentas`, `Comandos`, `Computador`, `Backup`, `PaginaWeb`, `Roteiros`, `Gatilho` | as ferramentas do modelo e o que elas usam |
| `seguranca/` | `Permissoes`, `Confirmacao` | regra de quem pode o quê e o "sim" do dono |
| `automod/` | `AutoMod` | funções novas pedidas pelo dono (clone local, diff, `sim mod`, compila, testa, volta atrás) |

`Pensador` e `Jogo` são interfaces: nos testes entram versões falsas (`SessaoClaude` e `Conexao` são as reais).

## Pacotes do mod (`br.companheiro.mod`)

| Pacote | Classes | Responsabilidade |
|---|---|---|
| (raiz) | `CompanheiroMod`, `Gatilhos`, `Regras`, `Texto`, `Idioma` | entrada do mod (comandos `/companheiro`), "pare" local, regras sem Minecraft, textos |
| `bridge/` | `Ponte`, `Protocolo` | **fronteira de segurança**: WebSocket com o cérebro e a versão do protocolo |
| `actions/` | `Acoes`, `AcoesPokemon` | o que o cérebro pode pedir ao jogo |
| `npc/` | `Npc`, `NpcJogador`, `ConexaoFalsa`, `Movimento`, `Travessia`, `Sobrevivencia`, `Terreno`, `Combate` | o corpo: jogador falso, andar, sobreviver, atacar, checar proteção de terreno |
| `trabalho/` | `Trabalho`, `Fabricar`, `Busca`, `Itens`, `Entidades` | quebrar, coletar, guardar, fabricar, itens na mão, criaturas |
| `obras/` | `Construtor`, `Planta`, `HistoricoDeObras` | construir, desenhos de obra e desfazer |
| `lugares/` | `Lugares` | lugares com nome |
| `script/` | `Roteiro`, `Executor` | roteiros Lua: a VM (Cobalt) e o atendimento das chamadas |
| `cobblemon/` | `Pokemons`, `CobblemonPokemons`, `AtorDoNpc` | integração opcional; só `CobblemonPokemons` e `AtorDoNpc` tocam na API do Cobblemon |
| `config/` | `Arquivos` | arquivos em `config/companheiro/` (opções, senha, onde o NPC está) |
| `mixin/` | `SleepStatusMixin` | mixin (declarado em `companheiro.mixins.json`) |

## Por que `mod/bridge` é intocável pelo auto-mod

Com `auto_mod=true`, o Claude escreve código novo no mod a pedido do dono. A ponte guarda a conexão com o cérebro e a senha dela: uma mudança ali poderia abrir a porta para qualquer um mandar ações ao mod, ou vazar a senha. Por isso `AutoMod.permitido` só aceita arquivos em `mod/src/main` com extensão `.java` ou `.json`, e **recusa todo caminho que comece com `mod/src/main/java/br/companheiro/mod/bridge/`** (e qualquer `..`). As instruções dadas ao modelo repetem a regra. Consequência para quem reorganiza o código: esse caminho não pode mudar de nome, e o auto-mod também não deve depender de editar `bridge`; teste em `AutoModTest` cobre isso.
