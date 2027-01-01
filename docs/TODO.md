# Lista de tarefas do NPC Claude

Achados de leitura de código e logs (01/01/2027). Os itens marcados foram feitos; os demais ainda não foram reproduzidos em jogo, salvo indicação.
Esforço: P pequeno, M médio, G grande.

## Feito na 0.21.0 (reproduzidos e corrigidos; testar no seu jogo)
- [x] 1. Fabricar pode apagar o conteúdo de mochila ou shulker melhorada
- [x] 2. Com o inventário cheio, itens somem
- [x] 3. "Guarda tudo" leva também a armadura e a mochila vestida
- [x] 4. Pode entregar a pilha errada (mochila antiga no lugar da nova)
- [x] 5. Minera através da parede e puxa itens caídos dos outros
- [x] 9. Desiste de seguir depois de uns 6 s sem avançar
- [x] 12. A caçada sempre informa "0 capturados"

## Feito na 0.20.0
- [x] Scripts sem limite de ações, tempo e distância
- [x] Voltar ao Claude no fim do script, só quando o script pedir
- [x] Proteção "perto de construção" desligável

## Bugs e fraquezas
- [ ] 6. Quebrar blocos ignora Fortuna e Toque Suave e não gasta a picareta
- [ ] 7. Desfazer pode criar itens de graça
- [ ] 8. Só acha ferramenta na barra rápida
- [ ] 10. Não abre portas, e andar sempre desmonta
- [ ] 11. Fugir de perigo pode deixar um script travado
- [ ] 13. Capturar baixa a vida do selvagem direto (quase trapaça)
- [ ] 14. A batalha amistosa travou duas vezes (aconteceu em jogo)
- [x] 15. Fala longa é cortada em silêncio
- [x] 16. "Pronto" aparece fora de hora
- [x] 17. Demora sem avisar; a voz recarrega o modelo a cada fala

## Features
- [x] 18. Voz rápida, com o modelo sempre carregado (M)
- [x] 19. "Entendi, indo" e progresso na hora, sem gastar tokens (P)
- [ ] 20. Resposta falada pelo NPC (M)
- [ ] 21. Ver a tela do jogador quando pedir (G)
- [ ] 22. Seguir sem se perder, abrindo portas (M)
- [ ] 23. Montar e seguir: barco, cavalo e Pokémon (G)
- [x] 24. Agachar, para pôr e pegar mochila (P)
- [ ] 25. Mineração nativa, com tochas e parando na lava (M)
- [ ] 26. Áreas marcadas: onde pode e onde não pode cavar (M)
- [ ] 27. Prévia da construção antes de construir (M)
- [ ] 28. Juntar materiais e construir "jogando direito" (G)
- [ ] 29. Fazendeiro e lenhador, replantando (M)
- [ ] 30. Produção de Exp Candy com vários potes (M)
- [ ] 31. Organizar e achar itens nos baús (M/G)
- [ ] 32. Trocar com aldeão, usar bigorna e encantar (G)
- [ ] 33. Curar, reordenar e equipar o time Pokémon (M)
- [ ] 34. Treinar o time em batalhas selvagens (G)
- [ ] 35. Guia de ginásios e limite de nível (M)
- [ ] 36. Modo sem trapaça, que bloqueia give e afins (P)

## Harness e memória (ideias aprovadas em 01/01)
- [x] 37. Memória do servidor: lembrar conversas, piadas, quem são os amigos e o que aconteceu, por semanas; notas sociais separadas das notas de trabalho, com resumo do histórico antigo em vez de descarte (M)
- [ ] 38. Retorno rico das ferramentas: dizer o motivo da falha e o que dá para fazer (P/M)
- [ ] 39. Skills de Minecraft: manuais curtos lidos só quando o assunto aparece (M)
- [ ] 40. Scripts que funcionaram viram habilidades com nome e descrição (M)
- [ ] 41. Verificar o resultado antes de dizer "pronto" (comparar obra com a planta) (M)
- [ ] 42. Eventos do jogo avisando o Claude: apanhando, inventário cheio, achou diamante (M)
- [x] 43. Consulta de spawns e drops de Pokémon com os dados do jogo (P/M)
- [ ] 44. Não ficar preso na água: nadar, sair, falhar se não anda, altura do chão sem a água (P/M)
- [ ] 45. Gastar menos tokens: mandar só as linhas novas do chat e compactar sem pausa para os jogadores (M)
- [ ] 46. Tarefas em paralelo: canais separados e vários roteiros que não se atrapalham (G)
