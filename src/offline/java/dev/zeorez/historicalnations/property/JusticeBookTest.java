package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.core.Territory;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** Offline regression: how a sentence runs down online, offline and across a save. */
public final class JusticeBookTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        UUID town = UUID.randomUUID(), here = UUID.randomUUID(), away = UUID.randomUUID();
        var cell = new Territory.Location(ResourceLocation.tryParse("minecraft:overworld"), -3, 7);
        var book = new JusticeBook(new WorldRegistry());
        for (UUID id : new UUID[]{here, away}) book.prisoners.put(id, new JusticeBook.Sentence(town, town, "r", cell, 600_000, 0));

        for (int t = 1; t <= 60; t++) book.elapse(t * 1000L, false, here::equals);
        check(book.sentence(here).remainingMillis() == 540_000, "online time counts");
        check(book.sentence(away).remainingMillis() == 600_000, "logging out does not shorten the sentence");
        book.elapse(10_000_000, false, id -> true);
        check(book.sentence(here).remainingMillis() == 538_000, "a server stop is not credited");
        book.elapse(0, false, id -> true);
        check(book.sentence(here).remainingMillis() == 538_000, "a clock moved back does not extend the sentence");

        var root = new CompoundTag();
        book.save(root);
        var copy = new JusticeBook(new WorldRegistry());
        copy.load(root);
        var read = copy.sentence(here);
        check(read.remaining == 538_000 && read.town.equals(town) && read.cell.equals(cell) && read.reason.equals("r"), "round trip");

        copy.elapse(100_000, true, id -> false);
        check(copy.sentence(away).remainingMillis() == 498_000, "offline time counts when enabled");
        new JusticeBook(new WorldRegistry()).load(new CompoundTag());
        System.out.println("PASS sentence time, offline policy and round trip");
    }
}
