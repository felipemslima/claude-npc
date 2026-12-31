# Relatório da madrugada (versão 0.9.0)

## Resumo

- O NPC anda, segue, protege, luta contra mobs hostis, constrói e desfaz, coleta, guarda, entrega, sobrevive, roda comandos e faz backup e reinício.
- Uma revisão apontou falhas de segurança; foram corrigidas na 0.8.0.
- Com o Cobblemon instalado (0.9.0), ele vê, segue e aponta Pokémon, avisa de shiny, tem equipe própria, batalha amistosa e captura. Sem o Cobblemon, o mod funciona normalmente.
- **Nada foi testado com o jogo aberto em tela.** Os testes usam um jogador de mentira que fala o protocolo do Minecraft, e conferem o efeito no mundo pelo console.

## Como jogar

### Servidor simples (Fabric 1.21.1)

1. Dê dois cliques em `LIGAR-TESTE.bat`. Abrem duas janelas: servidor e cérebro.
2. No jogo (Fabric 1.21.1, sem mods obrigatórios), adicione o servidor `localhost:25599`.

### Servidor Cobbleverse

1. Feche o outro servidor e dê dois cliques em `LIGAR-COBBLEVERSE.bat` (usa até 6 GB de RAM; o primeiro início gera um mundo novo e leva cerca de um minuto).
2. Abra o seu perfil **COBBLEVERSE** no Modrinth App, sem mudar nada nele, e adicione o servidor `localhost:25600`.
3. A entrada com um cliente de verdade ainda não foi testada. Se o jogo acusar mods ou registros diferentes, me mande a mensagem.

### Nos dois

1. Na janela do servidor, digite `op SeuNome`.
2. No jogo, use `/companheiro spawn` para o NPC aparecer e `/companheiro status` para ver o seu UUID.
3. Cole o UUID em `dono=` no arquivo `uso/companheiro.properties` da pasta do servidor (`servidor-teste` ou `servidor-cobble`) e reinicie o cérebro.
4. Fale no chat: "claude, vem cá". Para parar na hora: "claude, pare".
5. Para desligar, digite `stop` na janela do servidor e feche a janela do cérebro.

## Avisos importantes

- **Servidor sem conta original:** os dois servidores de teste usam `online-mode=false`, aceitam só este PC, e têm `admin_sem_conta_original=true`, para que dono e amigos valham pelo nome. **No seu servidor de verdade, se ele for offline, deixe `false`**: qualquer pessoa pode entrar usando o seu nome. Com `false`, administração e PC só pelo terminal do cérebro.
- Marquei `eula=true` nos dois servidores de teste, o que significa aceitar o EULA do Minecraft em seu nome. Se não concordar, apague as pastas.
- O acesso ao PC vem desligado (`permitir_pc=false`).
- Comandos que mudam algo para outras pessoas pedem "sim" no chat.
- No modo criativo (padrão), o NPC só constrói com material comum, para ninguém usar o NPC como fonte de itens.
- O login usado é o do Claude Code. O caminho com `ANTHROPIC_API_KEY` existe e está documentado, mas não foi testado.

## O que foi testado

### Frases

- As 111 primeiras frases de `docs/FRASES.md` rodaram com o modelo de verdade (versão 0.7.0). As recusas de PC, reinício e OP se comportaram bem e o mundo ficou intacto.
- Falharam: saber qual bloco você olha, construir telhado sem pedido, guardar depois de coletar e responder de memória sem conferir. Corrigido e repetido na 0.8.0.
- **Continua ruim:** "faz uma ponte sobre a água" (46). Ele constrói uma plataforma, mas a direção e a altura nem sempre caem sobre a água.
- Cobblemon (frases 112 a 123): as 12 se comportaram como esperado.

### Cobbleverse (104 mods de servidor, os de cliente ficaram de fora)

- O servidor sobe com o mod, o NPC entra, e chat, status, andar, seguir, construir e parar funcionam.
- O modpack **remove os mobs comuns do Minecraft** (mod MobsBeGone), então o combate quase não tem alvo lá.
- Aparecem erros no log vindos do Distant Horizons com o C2ME, sem relação com o mod. Desliguei a geração distante só no servidor de teste.

### Trava de dano

No servidor simples: o golpe do NPC feriu um zumbi, foi cancelado em uma vaca, e o mesmo golpe vindo de um jogador feriu a vaca. No Cobbleverse, Pokémon selvagem já é imune a golpes, até de jogadores.

## Cobblemon: o que não foi feito

| Item | Motivo |
|---|---|
| Lutar contra Pokémon selvagem | A batalha derrubaria o Pokémon, e a regra é não ferir Pokémon |
| Capturar shiny, lendários e outros raros | Recusa de propósito: ficam para os jogadores |
| Trocar, montar, curar equipes, PC, enfrentar treinadores | Não implementado nem investigado a fundo |
| Ver a batalha amistosa até o fim | O servidor inicia a batalha, mas o jogador de teste não tem tela para escolher golpes |
| Poké Bola no modo sobrevivência | Só a captura no criativo foi testada |

A captura é um arremesso comum: a chance de pegar é a do jogo, então às vezes a bola falha.

## Revisão de segurança

| Item | Situação |
|---|---|
| Coordenada gigante travava o servidor | Confirmado e corrigido |
| "pare" não cancelava o pedido em andamento | Confirmado e corrigido |
| Nome de dono falsificado em servidor offline | Confirmado e corrigido (exige opção explícita) |
| Criativo virava `/give` para amigos | Confirmado e corrigido |
| Comandos que mudam algo sem "sim" | Confirmado e corrigido; amigos ganharam conversa separada |
| "sim" aprovando outro comando | Confirmado e corrigido (uma confirmação por vez; não criei código curto) |
| Saída do PC vazando depois | Confirmado e corrigido |
| NPC impedia passar a noite | Confirmado e corrigido |
| Sem limite total de chamadas | Confirmado e corrigido |
| IPv6 da rede de casa, falta de prazo, HTML hostil, corte de troncos da casa, caminho no aviso de backup, posições visíveis | Confirmados e corrigidos |
| DNS rebinding na leitura de páginas | **Não corrigido.** Pela análise é difícil de explorar, mas não provei |

## Licença

O projeto está em GPL-3.0-or-later. O mod se liga ao Minecraft, que é proprietário, e ao Cobblemon (MPL-2.0). Vale considerar uma **exceção de ligação** com o Minecraft na licença, para não haver dúvida sobre quem distribui o jar. Não adicionei nenhuma: a decisão é sua.

## O que foi publicado

Repositório `felipemslima/claude-npc` (público): `main`, um ramo por etapa e tags de versão até `v0.9.0`. Não criei releases nem mudei configurações. Nenhum arquivo de terceiros, mundo, token ou configuração local foi enviado.
