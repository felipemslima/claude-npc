# Changelog

Formato baseado em [Keep a Changelog](https://keepachangelog.com/pt-BR/); versões em [SemVer](https://semver.org/lang/pt-BR/). `companheiro` é um nome provisório.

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
