package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.gui.BallotNetwork;
import dev.zeorez.historicalnations.parliament.ParliamentModels;
import dev.zeorez.historicalnations.parliament.ParliamentService;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.sounds.*;
import java.util.*;
import static dev.zeorez.historicalnations.core.Politics.check;

/** All entry points run on the server thread. Only the opaque token leaves the election/referendum register. */
public final class PhysicalBallots {
    private enum ScopeKind { NATIONAL_EXEC, PARLIAMENTARY, REFERENDUM, MUNICIPAL }

    private record Scope(UUID id, ScopeKind kind, String name, CompoundTag state, ParliamentModels.Referendum referendum) {
        boolean local() { return kind == ScopeKind.MUNICIPAL; }
        CompoundTag election() {
            return switch (kind) {
                case NATIONAL_EXEC, MUNICIPAL -> state.getCompound("election");
                case PARLIAMENTARY -> state.getCompound("parliamentElection");
                case REFERENDUM -> new CompoundTag();
            };
        }
    }

    private record Session(UUID nonce, PollingBlocks.Record record, long expires) {}
    private static final Map<ServerPlayer, Session> sessions = new WeakHashMap<>();

    private static List<Scope> scopes(WorldRegistry w, UUID town) {
        var list = new ArrayList<Scope>(4);
        var t = w.getTownById(town).orElseThrow();
        w.getTownNation(town).ifPresent(n -> {
            CompoundTag office = w.politics.office(n.id());
            list.add(new Scope(n.id(), ScopeKind.NATIONAL_EXEC, n.name(), office, null));
            if (office.contains("parliamentElection")) {
                list.add(new Scope(n.id(), ScopeKind.PARLIAMENTARY, n.name(), office, null));
            }
            var parl = w.parliaments.getByNation(n.id());
            if (parl != null) {
                var activeRef = parl.activeReferendum();
                if (activeRef != null && !activeRef.closed) {
                    list.add(new Scope(n.id(), ScopeKind.REFERENDUM, n.name(), office, activeRef));
                }
            }
        });
        if (PoliticsConfig.LOCAL.get()) {
            list.add(new Scope(town, ScopeKind.MUNICIPAL, t.name(), w.politics.root.getCompound("municipal").getCompound(town.toString()), null));
        }
        return list;
    }

    private static boolean eligible(WorldRegistry w, UUID who, Scope scope) {
        if (!PoliticsConfig.ENABLED.get()) return false;
        long now = System.currentTimeMillis();
        if (scope.kind == ScopeKind.REFERENDUM) {
            var ref = scope.referendum;
            return ref != null && !ref.closed && "VOTING_OPEN".equals(ref.status)
                    && now < ref.endsAt
                    && w.isPlayerCitizenOfNation(who, scope.id)
                    && ref.roll.contains(who)
                    && !ref.voters.contains(who);
        }
        var e = scope.election();
        if (!PoliticsConfig.ELECTIONS.get() || !e.getString("phase").equals("VOTING_OPEN") ||
                now >= e.getLong("end") || !e.getCompound("roll").contains(who.toString()) ||
                e.getCompound("voters").contains(who.toString()) || e.getCompound("disqualified").contains(who.toString())) return false;
        if (scope.local()) return scope.id.equals(w.playerTowns.get(who));
        if (scope.kind == ScopeKind.PARLIAMENTARY) {
            return w.isPlayerCitizenOfNation(who, scope.id) && (PoliticsConfig.WAR.get() || !w.wars.isNationInOngoingWar(scope.id));
        }
        var lock = w.politics.root.getCompound("lastBallot").getCompound(who.toString());
        return w.isPlayerCitizenOfNation(who, scope.id) && (PoliticsConfig.WAR.get() || !w.wars.isNationInOngoingWar(scope.id))
                && (lock.getLong("until") <= e.getLong("started") || scope.id.toString().equals(lock.getString("nation")));
    }

    private static boolean candidate(WorldRegistry w, Scope scope, String id) {
        if (scope.kind == ScopeKind.REFERENDUM) {
            return ParliamentModels.Referendum.CHOICE_YES.toString().equals(id)
                    || ParliamentModels.Referendum.CHOICE_NO.toString().equals(id);
        }
        var c = scope.election().getCompound("choices").getCompound(id);
        if (!c.hasUUID("player") || c.getBoolean("withdrawn")) return false;
        if (scope.kind == ScopeKind.PARLIAMENTARY) return true;
        return scope.local() ? scope.id.equals(w.playerTowns.get(c.getUUID("player")))
                : w.isPlayerCitizenOfNation(c.getUUID("player"), scope.id);
    }

    private static void proximity(ServerPlayer p, PollingBlocks.Record r) {
        check(r.getLevel() == p.serverLevel() && !r.isRemoved()
                && p.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(r.getBlockPos())) <= 36
                && r.valid(p.serverLevel()), "This polling station is unavailable.");
    }

    public static void use(ServerPlayer p, PollingBlocks.Record r, boolean box, InteractionHand hand) {
        proximity(p, r);
        if (hand == InteractionHand.MAIN_HAND && box && p.getMainHandItem().isEmpty() && p.getOffhandItem().is(PollingBlocks.PAPER.get()))
            hand = InteractionHand.OFF_HAND;
        var w = WorldRegistry.get(p.server);
        if (box && p.isShiftKeyDown() && PollingBlocks.manager(p, r.town)) {
            var data = new CompoundTag();
            data.putBoolean("information", true);
            data.putString("town", w.towns.get(r.town).name());
            data.putString("nation", w.getTownNation(r.town).map(n -> n.name()).orElse("—"));
            var list = new ListTag();
            for (var scope : scopes(w, r.town)) {
                var row = new CompoundTag();
                if (scope.kind == ScopeKind.REFERENDUM && scope.referendum != null) {
                    row.putString("name", scope.name + " (Referendum)");
                    row.putString("phase", scope.referendum.status);
                    row.putLong("end", scope.referendum.endsAt);
                    row.putInt("count", scope.referendum.boxCounts.getOrDefault(r.station.toString(), 0));
                } else {
                    var e = scope.election();
                    row.putString("name", scope.name + (scope.kind == ScopeKind.PARLIAMENTARY ? " (Parliament)" : ""));
                    row.putString("phase", e.contains("phase") ? e.getString("phase") : "No active election");
                    row.putLong("end", e.getLong("end"));
                    row.putInt("count", e.getCompound("boxes").getInt(r.station.toString()));
                }
                list.add(row);
            }
            data.put("elections", list);
            BallotNetwork.show(p, data);
            return;
        }
        if (box) {
            deposit(p, r, p.getItemInHand(hand));
            return;
        }
        var payload = new CompoundTag();
        var list = new ListTag();
        for (var scope : scopes(w, r.town)) if (eligible(w, p.getUUID(), scope)) list.add(sheet(p, w, scope));
        check(!list.isEmpty(), "No open election or referendum for which you can vote here.");
        UUID nonce = UUID.randomUUID();
        sessions.put(p, new Session(nonce, r, System.currentTimeMillis() + 300000));
        payload.putUUID("session", nonce);
        payload.put("elections", list);
        BallotNetwork.show(p, payload);
    }

    private static CompoundTag sheet(ServerPlayer p, WorldRegistry w, Scope scope) {
        var out = new CompoundTag();
        if (scope.kind == ScopeKind.REFERENDUM) {
            var ref = scope.referendum;
            out.putUUID("id", ref.id);
            out.putString("name", scope.name);
            out.putString("kind", ref.binding ? "BINDING NATIONAL REFERENDUM" : "ADVISORY REFERENDUM");
            out.putBoolean("referendum", true);
            out.putString("title", ref.title);
            out.putString("question", ref.question);
            out.putLong("date", ref.startedAt);
            out.putBoolean("pending", ref.pending.containsKey(p.getUUID()));
            var options = new ListTag();
            var yesRow = new CompoundTag();
            yesRow.putUUID("key", ParliamentModels.Referendum.CHOICE_YES);
            yesRow.putUUID("player", ParliamentModels.Referendum.CHOICE_YES);
            yesRow.putString("name", "EVET / YES");
            yesRow.putString("party", "APPROVE");
            yesRow.putString("abbr", "EVET");
            yesRow.putString("color", "2E7D32");
            options.add(yesRow);

            var noRow = new CompoundTag();
            noRow.putUUID("key", ParliamentModels.Referendum.CHOICE_NO);
            noRow.putUUID("player", ParliamentModels.Referendum.CHOICE_NO);
            noRow.putString("name", "HAYIR / NO");
            noRow.putString("party", "REJECT");
            noRow.putString("abbr", "HAYIR");
            noRow.putString("color", "B71C1C");
            options.add(noRow);
            out.put("options", options);
            return out;
        }

        var e = scope.election();
        out.putUUID("id", e.getUUID("id"));
        out.putString("name", scope.name);
        out.putString("kind", switch (scope.kind) {
            case MUNICIPAL -> "MUNICIPAL ELECTION";
            case PARLIAMENTARY -> "PARLIAMENTARY SEAT ELECTION";
            default -> switch (scope.state.getString("government")) {
                case "ONE_PARTY_STATE" -> "PARTY LEADERSHIP ELECTION";
                case "PARLIAMENTARY_REPUBLIC", "CONSTITUTIONAL_MONARCHY" -> "EXECUTIVE ELECTION";
                default -> "PRESIDENTIAL ELECTION";
            };
        });
        out.putLong("date", e.getLong("started"));
        var pending = e.getCompound("pending").getCompound(p.getUUID().toString());
        out.putBoolean("pending", pending.hasUUID("token") && candidate(w, scope, pending.getString("choice")));
        out.putBoolean("showLogos", PoliticsConfig.showLogosInElections() && PoliticsConfig.customLogosEnabled());
        var options = new ListTag();
        for (String key : e.getCompound("choices").getAllKeys().stream().sorted().toList()) {
            if (!candidate(w, scope, key)) continue;
            var choice = e.getCompound("choices").getCompound(key);
            String pid = choice.getString("party");
            var party = scope.state.getCompound("parties").getCompound(pid);
            boolean useLockedSnapshot = choice.getBoolean("brandingLocked") || (party.isEmpty() && !choice.getString("partyName").isEmpty());
            var row = new CompoundTag();
            UUID player = choice.getUUID("player");
            row.putUUID("player", player);
            row.putUUID("key", UUID.fromString(key));
            row.putString("name", p.server.getProfileCache().get(player).map(com.mojang.authlib.GameProfile::getName).orElse(choice.getString("label")));
            row.putBoolean("isParty", !pid.isEmpty());
            row.putString("partyId", useLockedSnapshot ? "" : pid);
            row.putString("ideology", !party.isEmpty() && !useLockedSnapshot ? party.getString("ideology") : choice.getString("ideology"));
            if (pid.isEmpty()) {
                row.putString("party", "Independent");
                row.putString("abbr", "IND");
                row.putString("color", "#8D887B");
                row.putString("logoHash", "");
            } else if (useLockedSnapshot) {
                row.putString("party", choice.getString("partyName").isEmpty() ? choice.getString("label") : choice.getString("partyName"));
                row.putString("abbr", choice.getString("partyAbbr").isEmpty() ? "PRT" : choice.getString("partyAbbr"));
                row.putString("color", dev.zeorez.historicalnations.party.PartyColorUtil.normalizeOrDefault(choice.getString("partyColor"), "#8D887B"));
                row.putString("logoHash", choice.getString("partyLogoHash"));
            } else {
                row.putString("party", party.isEmpty() ? "Independent" : party.getString("name"));
                row.putString("abbr", party.isEmpty() ? "IND" : party.getString("abbreviation"));
                row.putString("color", party.isEmpty() ? "#8D887B" : dev.zeorez.historicalnations.party.PartyColorUtil.normalizeOrDefault(party.getString("color"), "#D6B870"));
                row.putString("logoHash", party.isEmpty() ? "" : party.getString("logoHash"));
            }
            options.add(row);
        }
        out.put("options", options);
        return out;
    }

    public static void seal(ServerPlayer p, UUID nonce, UUID election, UUID choice, boolean reissue) {
        var session = sessions.remove(p);
        check(session != null && session.nonce.equals(nonce) && System.currentTimeMillis() < session.expires, "Reopen the polling desk.");
        var r = session.record;
        proximity(p, r);
        check(r.getBlockState().is(PollingBlocks.BOOTH.get()), "Polling desk required.");
        var w = WorldRegistry.get(p.server);
        var scope = scopes(w, r.town).stream()
                .filter(s -> eligible(w, p.getUUID(), s) && (s.kind == ScopeKind.REFERENDUM
                        ? election.equals(s.referendum.id) : election.equals(s.election().getUUID("id"))))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("The election or referendum is unavailable."));

        if (scope.kind == ScopeKind.REFERENDUM) {
            sealReferendum(p, w, scope, nonce, choice, reissue);
            return;
        }

        var e = scope.election();
        String voter = p.getUUID().toString();
        var all = e.getCompound("pending").copy();
        var prior = all.getCompound(voter);
        boolean valid = prior.hasUUID("token") && candidate(w, scope, prior.getString("choice"));
        check(reissue == valid, reissue ? "No pending ballot." : "You have an uncast ballot.");
        String key = reissue ? prior.getString("choice") : choice.toString();
        check(candidate(w, scope, key), "Candidate unavailable.");
        if (reissue) for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            var existing = p.getInventory().getItem(i);
            if (prior.getUUID("token").equals(token(existing)))
                throw new IllegalArgumentException("Your sealed ballot is already in your inventory.");
        }
        UUID token = UUID.randomUUID();
        var entry = new CompoundTag();
        entry.putUUID("token", token);
        entry.putString("choice", key);
        entry.putLong("issued", System.currentTimeMillis());
        all.put(voter, entry);
        if (scope.kind == ScopeKind.PARLIAMENTARY) {
            BallotCheckpoint.recordParliament(p.server, w, scope.id, e, null, null, all, e.getCompound("boxes"));
        } else {
            BallotCheckpoint.record(p.server, w, scope.id, scope.local(), e, null, null, all, e.getCompound("boxes"));
        }
        e.put("pending", all);
        w.politicalDataChanged();
        deliverToken(p, token, nonce, reissue);
    }

    private static void sealReferendum(ServerPlayer p, WorldRegistry w, Scope scope, UUID nonce, UUID choice, boolean reissue) {
        var ref = scope.referendum;
        var prior = ref.pending.get(p.getUUID());
        boolean valid = prior != null && candidate(w, scope, prior.choice().toString());
        check(reissue == valid, reissue ? "No pending referendum ballot." : "You have an uncast referendum ballot.");
        UUID finalChoice = reissue ? prior.choice() : choice;
        check(candidate(w, scope, finalChoice.toString()), "Invalid referendum choice.");
        if (reissue) for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            var existing = p.getInventory().getItem(i);
            if (prior.token().equals(token(existing)))
                throw new IllegalArgumentException("Your sealed referendum ballot is already in your inventory.");
        }
        UUID token = UUID.randomUUID();
        ref.pending.put(p.getUUID(), new ParliamentModels.Referendum.PendingToken(token, finalChoice, System.currentTimeMillis()));
        BallotCheckpoint.recordReferendum(p.server, w, scope.id, ref, null, null, null);
        w.politicalDataChanged();
        deliverToken(p, token, nonce, reissue);
    }

    private static void deliverToken(ServerPlayer p, UUID token, UUID nonce, boolean reissue) {
        var stack = new ItemStack(PollingBlocks.PAPER.get());
        stack.getOrCreateTag().putUUID("BallotToken", token);
        boolean delivered = p.getInventory().add(stack);
        var ack = new CompoundTag();
        ack.putUUID("sealed", nonce);
        ack.putBoolean("reissued", reissue);
        BallotNetwork.show(p, ack);
        p.sendSystemMessage(Component.translatable(delivered ? "hn.poll.sealed" : "hn.poll.full"));
    }

    private static UUID token(ItemStack stack) {
        var tag = stack.getTag();
        return stack.is(PollingBlocks.PAPER.get()) && tag != null && tag.hasUUID("BallotToken") ? tag.getUUID("BallotToken") : null;
    }

    public static void deposit(ServerPlayer p, PollingBlocks.Record r, ItemStack stack) {
        proximity(p, r);
        check(r.getBlockState().is(PollingBlocks.BOX.get()), "Ballot box required.");
        UUID token = token(stack);
        check(token != null, "Hold your sealed ballot.");
        var w = WorldRegistry.get(p.server);
        for (var scope : scopes(w, r.town)) {
            if (!eligible(w, p.getUUID(), scope)) continue;
            if (scope.kind == ScopeKind.REFERENDUM) {
                var ref = scope.referendum;
                var pending = ref.pending.get(p.getUUID());
                if (pending == null || !pending.token().equals(token)) continue;
                BallotCheckpoint.recordReferendum(p.server, w, scope.id, ref, p.getUUID(), pending.choice(), r.station);
                ref.pending.remove(p.getUUID());
                ref.voters.add(p.getUUID());
                if (ParliamentModels.Referendum.CHOICE_YES.equals(pending.choice())) ref.yesVotes++;
                else if (ParliamentModels.Referendum.CHOICE_NO.equals(pending.choice())) ref.noVotes++;
                String bkey = r.station.toString();
                ref.boxCounts.put(bkey, ref.boxCounts.getOrDefault(bkey, 0) + 1);
                w.politicalDataChanged();
                ParliamentService.onReferendumVoteDeposited(p.server, w, scope.id, ref);
                finishDepositFx(p, r, stack);
                return;
            }
            var e = scope.election();
            var pending = e.getCompound("pending").getCompound(p.getUUID().toString());
            if (!pending.hasUUID("token") || !pending.getUUID("token").equals(token)) continue;
            if (scope.kind == ScopeKind.PARLIAMENTARY) {
                w.politics.castParliamentaryVote(p.server, p.getUUID(), scope.id, scope.state, e.getUUID("id"), pending.getString("choice"), System.currentTimeMillis(), r.station);
            } else {
                w.politics.cast(p.server, p.getUUID(), scope.id, scope.local(), scope.state, e.getUUID("id"), pending.getString("choice"), System.currentTimeMillis(), r.station);
            }
            finishDepositFx(p, r, stack);
            return;
        }
        throw new IllegalArgumentException("This ballot cannot be deposited here.");
    }

    private static void finishDepositFx(ServerPlayer p, PollingBlocks.Record r, ItemStack stack) {
        stack.shrink(1);
        BlockPos pos = r.getBlockPos();
        p.serverLevel().sendParticles(new net.minecraft.core.particles.ItemParticleOption(net.minecraft.core.particles.ParticleTypes.ITEM, new ItemStack(net.minecraft.world.item.Items.PAPER)),
                pos.getX() + .5, pos.getY() + .83, pos.getZ() + .5, 5, .04, .02, .04, .015);
        p.serverLevel().playSound(null, pos, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, .42f, .85f);
        p.sendSystemMessage(Component.translatable("hn.poll.cast"));
    }
}
