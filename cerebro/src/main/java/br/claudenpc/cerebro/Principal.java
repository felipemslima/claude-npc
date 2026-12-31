package br.claudenpc.cerebro;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;

public final class Principal {
    public static void main(String[] args) throws Exception {
        Path arquivo = Path.of(args.length > 0 ? args[0] : "cerebro.properties");
        if (!Files.exists(arquivo)) {
            System.out.println("Nao achei " + arquivo.toAbsolutePath()
                    + "\nCopie cerebro.properties.exemplo para cerebro.properties e ajuste a pasta do servidor.");
            System.exit(1);
        }
        Config config = Config.ler(arquivo);
        Memoria memoria = new Memoria(config.estado());

        // dois cerebros ao mesmo tempo responderiam em dobro
        FileChannel canal = FileChannel.open(config.estado().resolve("cerebro.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock trava = canal.tryLock();
        if (trava == null) {
            System.out.println("O cerebro ja esta aberto em outra janela.");
            System.exit(1);
        }

        Conexao conexao = new Conexao(config.servidor());
        Limite limite = new Limite(config.maximoPorJanela(), Duration.ofMinutes(config.janelaMinutos()),
                Duration.ofSeconds(config.intervaloSegundos()), System::currentTimeMillis);
        Cerebro cerebro = new Cerebro(memoria, limite, new SessaoClaude(config, memoria), conexao::enviar);
        Runtime.getRuntime().addShutdownHook(new Thread(cerebro::close));

        System.out.println("Cerebro do Claude. Servidor: " + config.servidor() + " | memoria: " + config.estado());
        conexao.manter(m -> {
            if (m.get("tipo").getAsString().equals("chat")) cerebro.chat(m);
        });
    }
}
