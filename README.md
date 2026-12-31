# Claude NPC (etapa 1)

Um NPC chamado **Claude** no seu servidor Fabric 1.21.1. Ele aparece como um jogador falso do próprio mod, conversa no chat e vira a cabeça para quem fala. Os jogadores não instalam nada.

São dois programas, no mesmo PC:

| Arquivo | O que é | Onde vai |
|---|---|---|
| `claude-npc-mod-0.1.0.jar` | o corpo (mod, só no servidor) | pasta `mods` do servidor |
| `claude-npc-cerebro.jar` + `iniciar-cerebro.bat` + `cerebro.properties.exemplo` | o cérebro (usa o seu login do Claude Code) | uma pasta separada, ex.: `C:\claude-npc` |

Os dois conversam só dentro do PC (`127.0.0.1`), com uma senha gerada sozinha na primeira vez.

**Nesta etapa o Claude só conversa e pesquisa na web.** Ele não roda comandos, não lê nem grava arquivos, não anda nem constrói.

## Antes de instalar: backup

Com o servidor **desligado**, copie para um lugar seguro:

1. a pasta do mundo (`world`, e `world_nether` / `world_the_end` se existirem);
2. as pastas `mods` e `config`;
3. `agente-sessao.txt`, `agente-notas.md`, `agente-historico.txt` e `agente-chat.ps1`.

## O que o PC do servidor precisa

- Servidor Fabric 1.21.1 com **Fabric API**.
- **Java 21 ou mais novo** (o mesmo do servidor serve).
- **Claude Code** instalado e com login feito. Rode `claude update` antes: versões antigas não aceitam as opções de isolamento (foi testado na 2.1.358).

## Instalação

1. **Desligue o agente antigo**: feche a janela do `agente-chat.ps1` e tire-o de qualquer início automático. Se os dois rodarem juntos, o Claude responde em dobro. Guarde o arquivo, caso queira voltar.
2. Desligue o servidor.
3. Copie `claude-npc-mod-0.1.0.jar` para `mods`. Ligue o servidor. Ele cria `config\claude-npc\`.
4. Crie a pasta `C:\claude-npc` e copie para ela os três arquivos do cérebro.
5. Dê **dois cliques em `iniciar-cerebro.bat`**. Na primeira vez ele abre o `cerebro.properties`: confira a linha `servidor=` (padrão `C:/caminho/do/servidor`, com barras `/`), salve e feche.
6. Deve aparecer `Conectado ao servidor.`
7. No jogo, com OP, fique onde quer o NPC e digite `/claudenpc aparecer`.

Se o `java` não for encontrado, defina a variável `JAVA_EXE` com o caminho do `java.exe` usado pelo servidor.

### Trazer a memória do agente antigo

Antes de ligar o cérebro, copie `agente-sessao.txt`, `agente-notas.md` e `agente-historico.txt` para `C:\claude-npc\estado\` (crie a pasta). No mesmo PC, a conversa antiga é retomada. Se ela não existir mais, o cérebro abre outra usando o histórico e as notas, e guarda o id antigo em `agente-sessao.txt.bak`.

A conversa retomada lembra que antes podia mandar comandos, mas agora não consegue mais: as ferramentas são limitadas a cada vez que o programa abre.

## Uso

- Chame pelo nome no chat: `claude` ou `claud` (palavra inteira).
- `/claudenpc aparecer` coloca (ou traz) o NPC onde você está. `/claudenpc sumir` remove. `/claudenpc status` mostra onde ele está e se o cérebro está conectado. Só OP.
- O NPC volta sozinho depois de reiniciar o servidor, até você usar `sumir`.
- Para desligar o Claude, feche a janela do cérebro. O NPC fica parado e mudo. Depois de reiniciar o PC, abra o `.bat` de novo.

## Como fazer ele esquecer

Feche o cérebro e apague em `estado\`:

- `agente-sessao.txt`: a conversa;
- `agente-notas.md`: as anotações sobre jogadores e servidor;
- `agente-historico.txt`: as últimas 300 linhas do chat.

Para esquecer tudo, apague os três (e o `agente-sessao.txt.bak`, se houver). As notas podem ser editadas à mão. Isso não apaga as conversas que o próprio Claude Code guarda em `%USERPROFILE%\.claude\projects`.

## Ajustes (`cerebro.properties`)

`modelo` (padrão `sonnet`), `esforco` (`low`), `maximo_por_janela` (8), `janela_minutos` (5), `intervalo_segundos` (5), `claude` (caminho do `claude.exe`, só se não for achado). O gasto sai do limite da sua conta do Claude.

## Coisas a saber

- O NPC fica em **modo criativo** por padrão. Com `modo=sobrevivencia` em `config\claude-npc\config.properties`, ele toma dano, morre e renasce.
- Não precisa do Carpet e convive com ele. O corpo foi escrito a partir das APIs do Minecraft, sem código do Carpet.
- Para o jogo ele é um jogador: aparece na lista, ocupa uma vaga, mantém a área carregada (Pokémon podem surgir perto) e **conta para dormir**. Se a noite não passar, ajuste `/gamerule playersSleepingPercentage` ou use `/claudenpc sumir`.
- Se existir uma conta original chamada "Claude" e o servidor estiver em `online-mode=true`, o NPC pode usar a skin dela.
- Se o Carpet estiver instalado, quem usa `/player` pode mandar o NPC agir, mas não removê-lo.
- Todo o chat vai para o `agente-historico.txt` e parte dele é enviada ao Claude quando alguém o chama.
- Não compartilhe `config\claude-npc\token.txt`.
- A porta padrão é 25590; para mudar, edite `config\claude-npc\config.properties` e reinicie servidor e cérebro.

## Como o isolamento é garantido

O cérebro abre o `claude` com `--restricted --safe-mode --tools WebSearch,WebFetch --strict-mcp-config --disallowedTools mcp__* --permission-mode dontAsk --permission-prompts none`. Além disso, ele confere a lista de ferramentas que o Claude Code informa ao iniciar e **recusa a resposta** se aparecer qualquer outra ou algum servidor MCP. Variáveis como `ANTHROPIC_API_KEY` são removidas, para usar só o login.

## Voltar atrás

Desligue tudo, tire `claude-npc-mod-0.1.0.jar` de `mods` e volte a abrir o `agente-chat.ps1`.

## Desenvolvimento

- `./g.sh build dist` compila, roda os testes e junta tudo em `dist/` (Git Bash). `g.sh` usa um JDK 21 e um Gradle 8.14 descompactados em `ferramentas/`.
- `mod/`: o mod. `cerebro/`: o programa. `testes/BotDeTeste.java`: jogador mínimo para testar o chat sem cliente gráfico (só com `online-mode=false`).
- `-Dclaude-npc.debug=true` no servidor liga `/claudenpc simular <jogador> <texto>`. Não use no servidor real.
