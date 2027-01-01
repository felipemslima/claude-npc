package br.companheiro.cerebro;

import br.companheiro.cerebro.ia.McpServidor;
import br.companheiro.cerebro.ia.Pensador;

import com.google.gson.JsonParser;

import java.util.List;

/**
 * Cerebro sem modelo, para testes ao vivo: "claude !ferramenta {json} ;; outra {json}" chama as
 * ferramentas de verdade, com as mesmas permissoes e confirmacoes. Nao gasta nada.
 */
public final class CerebroRoteirizado {
    public static void main(String[] args) throws Exception {
        Principal.executar(args, (rotulo, memoria, ferramentas) -> new Roteiro(ferramentas));
    }

    private static final class Roteiro implements Pensador {
        private final List<McpServidor.Ferramenta> ferramentas;
        private boolean novo = true;

        Roteiro(List<McpServidor.Ferramenta> ferramentas) {
            this.ferramentas = ferramentas;
        }

        public boolean processoNovo() {
            return novo;
        }

        public boolean conversaNova() {
            return false;
        }

        public String perguntar(String mensagem) {
            novo = false;
            String ultima = mensagem.lines().reduce((a, b) -> b).orElse("");
            if (mensagem.lines().anyMatch(l -> l.startsWith("Game notice"))) {
                return "AVISO " + mensagem.lines().filter(l -> l.startsWith("Game notice")).findFirst().orElse("");
            }
            String texto = JsonParser.parseString(ultima).getAsJsonObject().get("text").getAsString();
            int inicio = texto.indexOf('!');
            if (inicio < 0) return "(sem ordem)";
            StringBuilder resposta = new StringBuilder();
            for (String ordem : texto.substring(inicio + 1).split(";;")) {
                String[] p = ordem.strip().split(" ", 2);
                String resultado;
                try {
                    resultado = ferramentas.stream().filter(f -> f.nome().equals(p[0])).findFirst()
                            .orElseThrow(() -> new IllegalStateException("ferramenta nao existe nesta sessao"))
                            .acao().executar(JsonParser.parseString(p.length > 1 ? p[1] : "{}").getAsJsonObject());
                } catch (Exception e) {
                    resultado = "RECUSADO: " + e.getMessage();
                }
                System.out.println("  = " + p[0] + ": " + resultado);
                resposta.append(p[0]).append(": ")
                        .append(resultado.length() > 300 ? resultado.substring(0, 300) : resultado).append('\n');
            }
            return resposta.toString();
        }

        public void close() {}
    }
}
