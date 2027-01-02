package br.companheiro.mod.npc;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;

/**
 * Mochilas do Sophisticated Backpacks, por reflexao (o mod compila e funciona sem ele). A mochila vira um
 * Container comum: a quantidade por casa segue os upgrades de pilha, e o que cada casa aceita segue as
 * regras dela (memoria, itens proibidos, mochila dentro de mochila).
 */
public final class Mochilas {
    private static final String PACOTE = "net.p3pp3rf1y.sophisticated";

    private Mochilas() {}

    public static boolean ehMochila(ItemStack s) {
        var id = BuiltInRegistries.ITEM.getKey(s.getItem());
        return !s.isEmpty() && id.getNamespace().equals("sophisticatedbackpacks") && id.getPath().endsWith("backpack");
    }

    static boolean ehBlocoDeMochila(BlockEntity e) {
        return e != null && e.getClass().getName()
                .equals(PACOTE + "backpacks.backpack.BackpackBlockEntity");
    }

    /** As casas de uma mochila. */
    static final class Casas implements Container {
        private final Object casas;
        private final Class<?> tipo;
        private final Runnable mudou;

        private Casas(Object casas, Runnable mudou) throws ReflectiveOperationException {
            this.casas = casas;
            this.tipo = Class.forName(PACOTE + "core.inventory.InventoryHandler");
            this.mudou = mudou;
        }

        private Object chamar(String nome, Class<?>[] tipos, Object... args) {
            try {
                return tipo.getMethod(nome, tipos).invoke(casas, args);
            } catch (ReflectiveOperationException | LinkageError e) {
                throw new IllegalStateException("this version of the backpack mod is not supported");
            }
        }

        int limite(int casa, ItemStack s) {
            return (Integer) chamar("getStackLimit", new Class<?>[] {int.class, ItemStack.class}, casa, s);
        }

        boolean aceita(int casa, ItemStack s) {
            return (Boolean) chamar("isItemValid", new Class<?>[] {int.class, ItemStack.class}, casa, s);
        }

        @Override
        public int getContainerSize() {
            return (Integer) chamar("getSlotCount", new Class<?>[0]);
        }

        @Override
        public ItemStack getItem(int casa) {
            return (ItemStack) chamar("getStackInSlot", new Class<?>[] {int.class}, casa);
        }

        @Override
        public void setItem(int casa, ItemStack s) {
            chamar("setStackInSlot", new Class<?>[] {int.class, ItemStack.class}, casa, s);
        }

        @Override
        public boolean isEmpty() {
            for (int i = 0; i < getContainerSize(); i++) {
                if (!getItem(i).isEmpty()) return false;
            }
            return true;
        }

        @Override
        public ItemStack removeItem(int casa, int quantos) {
            ItemStack s = getItem(casa).copy();
            ItemStack fora = s.split(quantos);
            setItem(casa, s);
            return fora;
        }

        @Override
        public ItemStack removeItemNoUpdate(int casa) {
            ItemStack s = getItem(casa).copy();
            setItem(casa, ItemStack.EMPTY);
            return s;
        }

        @Override
        public int getMaxStackSize() {
            return Integer.MAX_VALUE;   // o limite de cada casa vem de limite()
        }

        @Override
        public void setChanged() {
            mudou.run();
        }

        @Override
        public boolean stillValid(Player quem) {
            return true;
        }

        @Override
        public void clearContent() {
            throw new UnsupportedOperationException("backpacks are never cleared");
        }
    }

    private static Casas casas(Object involucro, Runnable mudou) throws ReflectiveOperationException {
        Object c = Class.forName(PACOTE + "backpacks.backpack.wrapper.IBackpackWrapper")
                .getMethod("getInventoryHandler").invoke(involucro);
        return new Casas(c, mudou);
    }

    /** A mochila que e este item (o proprio item da casa, nao uma copia). */
    static Casas doItem(ItemStack s) {
        try {
            Object involucro = Class.forName(PACOTE + "backpacks.backpack.wrapper.BackpackWrapper")
                    .getMethod("fromStack", ItemStack.class).invoke(null, s);
            return casas(involucro, () -> {});
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("could not open that backpack (mod version not supported)");
        }
    }

    /** A mochila colocada no chao. */
    static Casas doBloco(BlockEntity e) {
        try {
            Object involucro = e.getClass().getMethod("getBackpackWrapper").invoke(e);
            return casas(involucro, e::setChanged);
        } catch (ReflectiveOperationException | LinkageError x) {
            throw new IllegalStateException("could not open that backpack (mod version not supported)");
        }
    }

    /** O espaco "costas" do Trinkets, que e um Container de uma casa; null se nao houver. */
    static Container costas(LivingEntity quem) {
        try {
            Optional<?> componente = (Optional<?>) Class.forName("dev.emi.trinkets.api.TrinketsApi")
                    .getMethod("getTrinketComponent", LivingEntity.class).invoke(null, quem);
            if (componente.isEmpty()) return null;
            Map<?, ?> grupos = (Map<?, ?>) Class.forName("dev.emi.trinkets.api.TrinketComponent")
                    .getMethod("getInventory").invoke(componente.get());
            return grupos.get("chest") instanceof Map<?, ?> peito && peito.get("back") instanceof Container c ? c : null;
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }
}
