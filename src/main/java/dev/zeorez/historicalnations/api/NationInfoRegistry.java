package dev.zeorez.historicalnations.api;

import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Read-only extension hook letting companion mods (such as Historical Nations Arsenal) add rows to the nation
 * information shown by {@code /n info}, both in the nation panel and in the chat fallback. HNC stays the authority:
 * providers only report facts they own (for example how many vessels a nation registers) and change nothing.
 */
public final class NationInfoRegistry {
    /**
     * One row. {@code key} is a translation suffix: the label is {@code hn.panel.<key>}. {@code value} is shown as is,
     * or translated as {@code hn.panel.<rest>} when it starts with {@code @}.
     */
    public record Field(String key, String value) {}

    @FunctionalInterface
    public interface Provider {
        /** Rows for the nation, in display order. Called on the server thread; keep it cheap. */
        List<Field> fields(MinecraftServer server, Nation nation);
    }

    private static final List<Provider> PROVIDERS = new CopyOnWriteArrayList<>();

    private NationInfoRegistry() {}

    public static void register(Provider provider) {
        if (provider != null && !PROVIDERS.contains(provider)) PROVIDERS.add(provider);
    }

    public static List<Field> collect(MinecraftServer server, Nation nation) {
        List<Field> out = new ArrayList<>();
        for (Provider p : PROVIDERS) {
            try {
                List<Field> f = p.fields(server, nation);
                if (f != null) for (Field x : f) if (x != null && x.key() != null && !x.key().isBlank() && x.value() != null) out.add(x);
            } catch (Exception ignored) {
            }
        }
        return out;
    }
}
