package br.companheiro.mod.blueprint;

import br.companheiro.mod.Regras;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Um modelo importado, ja traduzido para blocos da 1.21.1: x cresce para leste, y para cima, z para o sul,
 * a partir de 0. O arquivo (blueprints/nome.json, gravado pelo cerebro) e dado de fora: so vira bloco o que
 * passa pela traducao, pelo registro do jogo e pela lista do que nunca se coloca.
 */
public final class Projeto {
    public static final int BLOCOS_MAXIMOS = 20_000;
    public static final int LADO_MAXIMO = 128;
    private static final Set<String> NUNCA = Set.of("air", "tnt", "lava", "water", "fire", "soul_fire",
            "command_block", "chain_command_block", "repeating_command_block", "structure_block", "structure_void",
            "jigsaw", "barrier", "bedrock", "light", "end_portal", "end_portal_frame", "end_gateway",
            "nether_portal", "spawner", "trial_spawner", "respawn_anchor", "reinforced_deepslate", "magma_block",
            "cactus", "wither_rose", "powder_snow", "sweet_berry_bush", "campfire", "soul_campfire");
    private static final Pattern NOME_DE_ARQUIVO = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");

    public record Peca(BlockPos pos, BlockState estado) {}

    public final String nome;
    public final String titulo;
    public final int largura, altura, fundo;
    /** posicao relativa -> estado, na ordem de baixo para cima. */
    public final Map<BlockPos, BlockState> blocos = new LinkedHashMap<>();
    /** nome do site -> quantos ficaram de fora. */
    public final Map<String, Integer> semTraducao = new TreeMap<>();
    /** o que foi aproximado ou acrescentado -> quantos. */
    public final Map<String, Integer> notas = new TreeMap<>();

    public static Path arquivo(Path pasta, String nome, String extensao) {
        if (nome == null || !NOME_DE_ARQUIVO.matcher(nome).matches()) {
            throw new IllegalArgumentException("unknown blueprint name");
        }
        return pasta.resolve(nome + extensao);
    }

    public static Projeto carregar(Path pasta, String nome) {
        Path f = arquivo(pasta, nome, ".json");
        if (!Files.isRegularFile(f)) {
            throw new IllegalArgumentException("there is no blueprint called " + nome + " (import it first)");
        }
        try {
            if (Files.size(f) > 2_000_000) throw new IllegalArgumentException("blueprint file is too big");
            return new Projeto(nome, JsonParser.parseString(Files.readString(f)).getAsJsonObject());
        } catch (IOException | IllegalStateException | ClassCastException | IndexOutOfBoundsException
                | com.google.gson.JsonParseException e) {
            throw new IllegalArgumentException("the blueprint file is damaged: " + e.getMessage());
        }
    }

    /** {"title":..., "names":[...], "blocks":[x,y,z,indiceDoNome, ...]} */
    public Projeto(String nome, JsonObject o) {
        this.nome = nome;
        this.titulo = o.has("title") ? o.get("title").getAsString() : nome;
        JsonArray nomes = o.getAsJsonArray("names");
        JsonArray b = o.getAsJsonArray("blocks");
        if (b.size() / 4 > BLOCOS_MAXIMOS) throw new IllegalArgumentException("more than " + BLOCOS_MAXIMOS + " blocks");
        BlockState[] estados = new BlockState[nomes.size()];
        String[] motivo = new String[nomes.size()];
        String[] nota = new String[nomes.size()];
        for (int i = 0; i < estados.length; i++) {
            String n = nomes.get(i).getAsString();
            Nomes.Bloco t = Nomes.traduzir(n);
            if (t == null) {
                motivo[i] = n.strip();
                continue;
            }
            estados[i] = estado(t.estado());
            nota[i] = t.nota();
            if (estados[i] == null) motivo[i] = n.strip();
            else if (NUNCA.contains(id(estados[i]))) {
                motivo[i] = n.strip() + " (never placed: dangerous)";
                estados[i] = null;
            }
        }
        List<int[]> lidos = new ArrayList<>();
        int mx = 0, my = 0, mz = 0;
        for (int i = 0; i + 3 < b.size(); i += 4) {
            int x = b.get(i).getAsInt(), y = b.get(i + 1).getAsInt(), z = b.get(i + 2).getAsInt();
            int n = b.get(i + 3).getAsInt();
            if (x < 0 || y < 0 || z < 0 || x >= LADO_MAXIMO || y >= LADO_MAXIMO || z >= LADO_MAXIMO) {
                throw new IllegalArgumentException("blueprint bigger than " + LADO_MAXIMO + " blocks on a side");
            }
            mx = Math.max(mx, x + 1);
            my = Math.max(my, y + 1);
            mz = Math.max(mz, z + 1);
            lidos.add(new int[] {x, y, z, n});
        }
        largura = mx;
        altura = my;
        fundo = mz;
        lidos.sort(Comparator.<int[]>comparingInt(v -> v[1]).thenComparingInt(v -> v[2]).thenComparingInt(v -> v[0]));
        for (int[] v : lidos) {
            if (estados[v[3]] == null) {
                semTraducao.merge(motivo[v[3]], 1, Integer::sum);
                continue;
            }
            blocos.put(new BlockPos(v[0], v[1], v[2]), estados[v[3]]);
            if (nota[v[3]] != null) notas.merge(nota[v[3]], 1, Integer::sum);
        }
        juntarMetades();
    }

    static BlockState estado(String texto) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), texto, false).blockState();
        } catch (CommandSyntaxException e) {
            // propriedade que este bloco nao tem: tenta so o bloco
            int i = texto.indexOf('[');
            return i < 0 ? null : estado(texto.substring(0, i));
        }
    }

    private static String id(BlockState e) {
        return BuiltInRegistries.BLOCK.getKey(e.getBlock()).getPath();
    }

    /** Portas, plantas altas e camas: as duas metades combinam; a que faltar e criada. */
    private void juntarMetades() {
        for (BlockPos p : new ArrayList<>(blocos.keySet())) {
            BlockState e = blocos.get(p);
            if (e == null) continue;
            if (e.getBlock() instanceof DoorBlock || e.getBlock() instanceof DoublePlantBlock) {
                if (e.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER) continue;
                BlockPos cima = p.above();
                BlockState c = blocos.get(cima);
                if (c != null && e.getBlock() instanceof DoorBlock && c.getBlock() instanceof DoorBlock) {
                    e = e.setValue(DoorBlock.HINGE, c.getValue(DoorBlock.HINGE));
                }
                blocos.put(p, e);
                blocos.put(cima, e.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
            } else if (e.getBlock() instanceof BedBlock) {
                boolean pe = e.getValue(BedBlock.PART) == BedPart.FOOT;
                Direction d = e.getValue(BedBlock.FACING);
                BlockPos outro = p.relative(pe ? d : d.getOpposite());
                blocos.put(outro, e.setValue(BedBlock.PART, pe ? BedPart.HEAD : BedPart.FOOT));
            }
        }
        // metade de cima sem a de baixo nao para em pe
        List<BlockPos> soltas = new ArrayList<>();
        blocos.forEach((p, e) -> {
            if ((e.getBlock() instanceof DoorBlock || e.getBlock() instanceof DoublePlantBlock)
                    && e.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
                    && (!blocos.containsKey(p.below()) || !blocos.get(p.below()).is(e.getBlock()))) soltas.add(p);
        });
        soltas.forEach(p -> {
            semTraducao.merge(id(blocos.remove(p)) + " (upper half without a lower half)", 1, Integer::sum);
        });
    }

    /** Depende de outro bloco para ficar: entra depois dos solidos. */
    static boolean pendurado(BlockState e) {
        String id = id(e);
        return !e.getFluidState().isEmpty() || e.getBlock() instanceof DoorBlock || e.getBlock() instanceof BedBlock
                || e.getBlock() instanceof DoublePlantBlock || id.endsWith("torch") || id.endsWith("sign")
                || id.equals("ladder") || id.equals("vine") || id.endsWith("_carpet") || id.endsWith("_button")
                || id.endsWith("_pressure_plate") || id.equals("lever") || id.equals("snow")
                || id.endsWith("_sapling") || id.endsWith("mushroom") || id.equals("fern") || id.equals("short_grass")
                || id.equals("dead_bush") || id.equals("flower_pot") || id.equals("dandelion") || id.equals("poppy")
                || id.endsWith("_tulip") || id.equals("allium") || id.equals("azure_bluet") || id.equals("blue_orchid")
                || id.equals("oxeye_daisy") || id.equals("lily_pad");
    }

    /** Quantos itens um bloco custa (a segunda metade nao custa; laje dupla custa duas). */
    public static int custo(BlockState e) {
        if ((e.getBlock() instanceof DoorBlock || e.getBlock() instanceof DoublePlantBlock)
                && e.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) return 0;
        if (e.getBlock() instanceof BedBlock && e.getValue(BedBlock.PART) == BedPart.HEAD) return 0;
        return id(e).endsWith("_slab") && e.toString().contains("type=double") ? 2 : 1;
    }

    public static boolean terra(BlockState e) {
        return e.is(Blocks.GRASS_BLOCK) || e.is(Blocks.DIRT) || e.is(Blocks.COARSE_DIRT) || e.is(Blocks.PODZOL)
                || e.is(Blocks.MYCELIUM) || e.is(Blocks.ROOTED_DIRT);
    }

    /** A camada de baixo e o proprio chao (grama e terra na maior parte)? Entao ela entra no terreno. */
    public boolean camadaDeBaixoEChao() {
        long todas = blocos.keySet().stream().filter(p -> p.getY() == 0).count();
        long terras = blocos.entrySet().stream().filter(x -> x.getKey().getY() == 0 && terra(x.getValue())).count();
        return todas > 0 && terras * 2 >= todas;
    }

    /** Para que lado fica a porta de entrada (a mais baixa); sem porta, o norte do modelo. */
    public Direction frente() {
        for (BlockState e : blocos.values()) {
            if (e.getBlock() instanceof DoorBlock) return e.getValue(DoorBlock.FACING).getOpposite();
        }
        return Direction.NORTH;
    }

    public static Rotation girar(Direction de, Direction para) {
        for (Rotation r : Rotation.values()) {
            if (r.rotate(de) == para) return r;
        }
        return Rotation.NONE;
    }

    /** Largura (x) e fundo (z) depois de girado. */
    public int[] medidas(Rotation r) {
        return r == Rotation.CLOCKWISE_90 || r == Rotation.COUNTERCLOCKWISE_90
                ? new int[] {fundo, largura} : new int[] {largura, fundo};
    }

    private BlockPos girado(BlockPos p, Rotation r) {
        return switch (r) {
            case CLOCKWISE_90 -> new BlockPos(fundo - 1 - p.getZ(), p.getY(), p.getX());
            case CLOCKWISE_180 -> new BlockPos(largura - 1 - p.getX(), p.getY(), fundo - 1 - p.getZ());
            case COUNTERCLOCKWISE_90 -> new BlockPos(p.getZ(), p.getY(), largura - 1 - p.getX());
            default -> p;
        };
    }

    /**
     * Os grupos a colocar, na ordem: primeiro o que se sustenta sozinho (de baixo para cima), depois o que
     * depende de apoio; as duas metades de porta, planta ou cama vao no mesmo grupo. canto = menor x, y e z.
     */
    public List<List<Peca>> plano(Rotation r, BlockPos canto) {
        Map<BlockPos, BlockState> mundo = new LinkedHashMap<>();
        blocos.forEach((p, e) -> mundo.put(canto.offset(girado(p, r)), e.rotate(r)));
        List<BlockPos> ordem = new ArrayList<>(mundo.keySet());
        ordem.sort(Comparator.<BlockPos, Boolean>comparing(p -> pendurado(mundo.get(p))).thenComparingInt(BlockPos::getY));
        List<List<Peca>> grupos = new ArrayList<>();
        Set<BlockPos> feitos = new java.util.HashSet<>();
        for (BlockPos p : ordem) {
            if (!feitos.add(p)) continue;
            BlockState e = mundo.get(p);
            List<Peca> grupo = new ArrayList<>();
            grupo.add(new Peca(p, e));
            BlockPos par = null;
            if (e.getBlock() instanceof DoorBlock || e.getBlock() instanceof DoublePlantBlock) {
                par = e.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? p.above() : p.below();
            } else if (e.getBlock() instanceof BedBlock) {
                Direction d = e.getValue(BedBlock.FACING);
                par = p.relative(e.getValue(BedBlock.PART) == BedPart.FOOT ? d : d.getOpposite());
            }
            if (par != null && mundo.containsKey(par) && feitos.add(par)) grupo.add(new Peca(par, mundo.get(par)));
            grupos.add(grupo);
        }
        return grupos;
    }

    /** Itens necessarios, por id. */
    public Map<String, Integer> materiais() {
        Map<String, Integer> r = new TreeMap<>();
        for (BlockState e : blocos.values()) {
            int c = custo(e);
            if (c == 0) continue;
            Block bloco = e.getBlock();
            r.merge(BuiltInRegistries.ITEM.getKey(bloco.asItem()).getPath(), c, Integer::sum);
        }
        return r;
    }

    public String relatorio() {
        StringBuilder s = new StringBuilder("blueprint ").append(nome).append(" (\"").append(titulo).append("\"): ")
                .append(largura).append(" wide (x) x ").append(altura).append(" tall x ").append(fundo)
                .append(" deep (z), ").append(blocos.size()).append(" blocks");
        s.append("\nentrance faces ").append(frente().getName()).append(" in the model");
        if (camadaDeBaixoEChao()) s.append("; the bottom layer is ground and sinks into the terrain");
        s.append("\nmaterials: ");
        materiais().forEach((i, n) -> s.append(n).append(' ').append(i).append(", "));
        s.setLength(s.length() - 2);
        if (!semTraducao.isEmpty()) {
            s.append("\nLEFT OUT: ");
            semTraducao.forEach((i, n) -> s.append(n).append("x ").append(i).append("; "));
        } else s.append("\nleft out: nothing");
        if (!notas.isEmpty()) {
            s.append("\napproximated: ");
            notas.forEach((i, n) -> s.append(n).append("x ").append(i).append("; "));
        }
        return s.toString();
    }

    /** Usado pelo construtor no modo criativo: blocos de minerio ou de metal valioso nao saem de graca. */
    public static boolean valioso(BlockState e) {
        return Regras.blocoValioso(id(e));
    }
}
