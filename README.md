# Companheiro NPC (nome provisório)

Um NPC com IA para servidores Fabric 1.21.1. Ele aparece como um jogador, conversa no chat e executa pedidos. **Só o servidor instala**; os jogadores não precisam de nada.

Projeto independente, sem vínculo com a Anthropic. Usa o [Claude Code](https://code.claude.com) como cérebro.

| Peça | O que é |
|---|---|
| `companheiro-mod-<versão>.jar` | o corpo: mod do servidor |
| `companheiro-cerebro.jar` | o cérebro: programa separado, no mesmo PC |

Os dois conversam só por `127.0.0.1`, com uma senha gerada na primeira execução ([protocolo](docs/PROTOCOL.md)).

## Requisitos

- Servidor Minecraft 1.21.1 com Fabric Loader 0.16+ e Fabric API.
- Java 21 ou mais novo.
- Claude Code instalado e atualizado (`claude update`) no mesmo PC.
- Uma forma de acesso ao Claude:
  - **chave de API** sua (padrão), pela variável `ANTHROPIC_API_KEY` ou por um arquivo; ou
  - **o seu próprio login** já feito no Claude Code (`autenticacao=claude_code`), só para uso pessoal. A Anthropic não permite que produtos de terceiros ofereçam login ou limites do claude.ai ([termos](https://code.claude.com/docs/en/legal-and-compliance)).

## Instalar

1. Faça backup do mundo e das pastas `mods` e `config`.
2. Copie o jar do mod para `mods` e ligue o servidor. Ele cria `config/companheiro/`.
3. Crie uma pasta `companheiro` dentro da pasta do servidor e copie para ela o jar do cérebro, `start-brain.bat` e `companheiro.properties.example`.
4. Dois cliques em `start-brain.bat`. Na primeira vez ele abre o `companheiro.properties`: ajuste `servidor=` e a forma de acesso.
5. No jogo, como OP, `/companheiro spawn` onde quiser o NPC.
6. Para ser dono: `/companheiro status` mostra o seu UUID; coloque em `dono=` e reinicie o cérebro.

Chame pelo chat: `claude` ou `claud`. Frases de exemplo em [docs/FRASES.md](docs/FRASES.md).

Se você usava um agente anterior com `agente-sessao.txt`, `agente-notas.md` e `agente-historico.txt`, copie os três para a pasta `estado/` antes de ligar, e desligue o agente antigo.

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
| Qual é a sua equipe; batalha amistosa contra ela | qualquer jogador |
| Mandar para fora, recolher, capturar | amigos e dono |

- A batalha usa cópias curadas das duas equipes: ninguém ganha nem perde nada. Quem pediu escolhe os golpes na própria tela.
- A captura é só um arremesso de bola (no criativo, uma Poké Bola comum de graça). Shiny, lendários, míticos, ultrabestas e paradoxos ficam para os jogadores.
- Para dar um Pokémon ao NPC pelo console: `givepokemonother Claude eevee level=10`.
- Não faz: lutar contra selvagens (derrubaria o Pokémon), trocar, montar, curar equipes, usar o PC do Cobblemon ou enfrentar treinadores.
- Outros mods podem mudar o comportamento. No modpack Cobbleverse, por exemplo, os mobs comuns do Minecraft são removidos, então o combate do NPC quase não tem alvo lá.

## Configuração

- `config/companheiro/config.properties` (mod): `porta`, `nome`, `gatilhos`, `modo` (`criativo` ou `sobrevivencia`), `idioma`.
- `companheiro.properties` (cérebro): comentado no próprio arquivo de exemplo.
- Reinício pelo jogo precisa de `iniciar_servidor=` apontando para o script que liga o servidor.

## Memória

Há uma conversa para o público, uma para amigos e uma para o dono. Em `estado/`: `agente-sessao*.txt` (conversa), `agente-notas*.md` (anotações) e `agente-historico.txt` (chat). Os arquivos com `-dono` são da conversa do dono. Para esquecer, feche o cérebro e apague-os.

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
