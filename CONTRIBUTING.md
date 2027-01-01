# Contribuindo

## Compilar

Precisa só de um JDK 21 (o `gradlew` baixa o Gradle e, se faltar, um JDK 21):

```
./gradlew build dist
```

No Windows, `gradlew.bat build dist`. `build` compila os dois módulos e roda os testes; `dist` junta em `dist/` o jar do mod, o jar do cérebro, `start-brain.bat`, `companheiro.properties.example`, `README.md`, `CHANGELOG.md`, `LICENSE`, `licenses/` e `docs/`. A primeira compilação do mod baixa o Minecraft e demora vários minutos.

## Estrutura

| Pasta | O que tem |
|---|---|
| `mod/` | o mod Fabric (corpo do NPC), pacote `br.companheiro.mod` |
| `cerebro/` | o programa separado que conversa com o Claude, pacote `br.companheiro.cerebro` |
| `cerebro/packaging/` | arquivos que vão para `dist/` ao lado do jar do cérebro (`start-brain.bat`, exemplo de configuração) |
| `docs/` | [ARQUITETURA](docs/ARQUITETURA.md), [FERRAMENTAS](docs/FERRAMENTAS.md), [PROTOCOL](docs/PROTOCOL.md), [FRASES](docs/FRASES.md) |
| `tools/bot-de-teste/` | `BotDeTeste.java`, um jogador mínimo para testar o chat sem cliente gráfico (servidor com `online-mode=false`) |
| `licenses/` | licenças de terceiros |

Os pacotes de cada módulo e o que cada um faz estão em [docs/ARQUITETURA.md](docs/ARQUITETURA.md). Os testes ficam em `src/test/java` e espelham os pacotes do código.

## Testes

```
./gradlew test              # os dois módulos
./gradlew :cerebro:test     # só o cérebro
./gradlew :mod:test         # só o mod
```

JUnit 5. Os testes não precisam de servidor Minecraft rodando: o mod é testado com um jogador simulado e a ponte com um WebSocket local. Mudou comportamento ou permissão? Acompanhe de teste. Nenhum teste deve ser removido ou desativado para o build passar.

## Regras

- **Não reinicie o servidor de produção para testar.** Teste com `gradlew test`, com um servidor de desenvolvimento separado ou com o `BotDeTeste`; nunca no servidor onde há gente jogando.
- **Segurança em código, não no modelo.** Quem pode o quê é conferido em `cerebro/.../seguranca` e em `ferramentas`; não passe essa decisão para o texto que o modelo recebe. Veja [docs/ARQUITETURA.md](docs/ARQUITETURA.md).
- **Não mexa em `mod/src/main/java/br/companheiro/mod/bridge/` sem necessidade.** É a ponte com o cérebro e a senha dela; o auto-mod é proibido de editar esse caminho, então ele não pode ser renomeado nem movido sem mudar `AutoMod` junto.
- Mudou o protocolo? Aumente a versão em `bridge/Protocolo.java` e atualize [docs/PROTOCOL.md](docs/PROTOCOL.md).
- Mudou uma ferramenta ou função Lua? Atualize [docs/FERRAMENTAS.md](docs/FERRAMENTAS.md) e, se for visível ao usuário, o `CHANGELOG.md`.
- Textos para o jogador ficam nos arquivos de idioma (`lang/pt_br.json` e `lang/en_us.json`), nos dois.
- Arquivos `.bat` usam fim de linha CRLF e `.sh`/`gradlew`, LF (veja `.gitattributes`).

## Commits

Mensagem curta, em português, no imperativo ou descrevendo o que mudou; uma ideia por commit. Em versão nova, comece com o número: `0.14.0: wait_until, histórico de obras ...`. Exemplos do histórico: `Pacote 2: entidades (interagir, atacar, montar) e itens`, `auto-mod: o resumo não fala de compilação`.
