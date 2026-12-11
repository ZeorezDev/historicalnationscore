package dev.zeorez.historicalnations.population;

import net.minecraft.server.MinecraftServer;
import java.util.*;
import static dev.zeorez.historicalnations.population.PopulationData.*;

/**
 * Public, read-mostly view of the citizen registry for the v14.2 military layer.
 * Only {@link Enlistment} and {@link Discharge} may change a citizen's role, and both keep the
 * persistent citizen UUID. Logical server thread only.
 */
public final class PopulationMilitary {
    private PopulationMilitary() {}

    public enum Kind { CHILD, CIVILIAN, WORKER, SOLDIER }
    public enum Status { LOADED, UNLOADED, PENDING, QUARANTINED, DECEASED }

    public record CitizenView(UUID id, UUID entity, UUID town, String name, Kind kind, Status status,
                              String occupation, boolean employed, boolean employmentEnded, String militaryClass,
                              long arrived, long historicalDate, long died, boolean housed) {
        public boolean alive() { return status != Status.DECEASED; }
        public boolean adult() { return alive() && kind != Kind.CHILD; }
    }

    static CitizenView view(Citizen c) {
        Kind kind = switch (c.role) { case CHILD -> Kind.CHILD; case CIVILIAN -> Kind.CIVILIAN; case WORKER -> Kind.WORKER; case RECRUIT -> Kind.SOLDIER; };
        Status status = switch (c.state) {
            case LOADED -> Status.LOADED; case UNLOADED -> Status.UNLOADED; case CONVERSION_PENDING -> Status.PENDING;
            case QUARANTINED -> Status.QUARANTINED; case DECEASED -> Status.DECEASED;
        };
        boolean employed = c.role == Role.WORKER && c.job != null && !c.employmentEnded;
        return new CitizenView(c.id, c.entity, c.town, c.name, kind, status, c.job == null ? "" : c.job.profession(),
                employed, c.employmentEnded, c.militaryClass, c.arrived, c.historicalDate, c.died, c.home != null);
    }

    /** Citizens of the given towns, in registration order. Cost is proportional to those towns only. */
    public static List<CitizenView> citizensOf(MinecraftServer server, Collection<UUID> towns) {
        var data = PopulationData.get(server);
        var out = new ArrayList<CitizenView>();
        for (UUID town : towns) for (var c : data.byTown.getOrDefault(town, List.of())) out.add(view(c));
        return out;
    }
    public static Optional<CitizenView> byId(MinecraftServer server, UUID citizen) {
        var c = PopulationData.get(server).citizens.get(citizen);
        return c == null ? Optional.empty() : Optional.of(view(c));
    }
    public static Optional<CitizenView> byEntity(MinecraftServer server, UUID entity) {
        var c = PopulationData.get(server).byEntity.get(entity);
        return c == null ? Optional.empty() : Optional.of(view(c));
    }

    /**
     * A civilian with no active employment, or a worker whose employment has been ended through the
     * native dismissal path. Children, soldiers, employed workers and quarantined records never qualify.
     */
    public static boolean eligibleForService(CitizenView c) {
        if (c == null || c.status() == Status.DECEASED || c.status() == Status.QUARANTINED || c.status() == Status.PENDING) return false;
        return c.kind() == Kind.CIVILIAN && c.occupation().isEmpty() || c.kind() == Kind.WORKER && c.employmentEnded();
    }

    /** Reserve one loaded civilian for a native soldier conversion. Close without commit to roll back. */
    public static final class Enlistment implements AutoCloseable {
        private final PopulationData data;
        private final Citizen citizen;
        private final UUID original;
        private final State previous;
        private boolean closed;
        private Enlistment(PopulationData data, Citizen citizen) {
            this.data = data; this.citizen = citizen; this.original = citizen.entity; this.previous = citizen.state;
            citizen.state = State.CONVERSION_PENDING;
            data.setDirty();
        }
        public static Enlistment reserve(MinecraftServer server, UUID citizenId, UUID expectedEntity) {
            var data = PopulationData.get(server);
            var c = data.citizens.get(citizenId);
            if (c == null || !c.entity.equals(expectedEntity) || c.state != State.LOADED || !eligibleForService(view(c)))
                throw new IllegalStateException("Citizen is not available for service");
            return new Enlistment(data, c);
        }
        public UUID citizen() { return citizen.id; }
        public UUID town() { return citizen.town; }
        public String name() { return citizen.name; }
        public void commit(UUID soldier, String militaryClass) {
            if (closed || citizen.state != State.CONVERSION_PENDING || data.byEntity.get(original) != citizen
                    || soldier == null || data.byEntity.containsKey(soldier) || militaryClass == null)
                throw new IllegalStateException("Invalid soldier replacement");
            data.byEntity.remove(original);
            citizen.entity = soldier;
            data.byEntity.put(soldier, citizen);
            citizen.job = null;            // employment was already ended or never existed
            citizen.employmentEnded = false;
            citizen.militaryClass = militaryClass;
            citizen.role = Role.RECRUIT;
            citizen.state = State.LOADED;
            closed = true;
            data.setDirty();
        }
        @Override public void close() {
            if (!closed && citizen.state == State.CONVERSION_PENDING) { citizen.state = previous; data.setDirty(); }
            closed = true;
        }
    }

    /** Reserve one loaded soldier for conversion back to a civilian villager. */
    public static final class Discharge implements AutoCloseable {
        private final PopulationData data;
        private final Citizen citizen;
        private final UUID original;
        private boolean closed;
        private Discharge(PopulationData data, Citizen citizen) {
            this.data = data; this.citizen = citizen; this.original = citizen.entity;
            citizen.state = State.CONVERSION_PENDING;
            data.setDirty();
        }
        public static Discharge reserve(MinecraftServer server, UUID citizenId, UUID expectedEntity) {
            var data = PopulationData.get(server);
            var c = data.citizens.get(citizenId);
            if (c == null || c.role != Role.RECRUIT || c.state != State.LOADED || !c.entity.equals(expectedEntity))
                throw new IllegalStateException("Soldier is not available for discharge");
            return new Discharge(data, c);
        }
        public UUID citizen() { return citizen.id; }
        public PopulationData.Site home() { return citizen.home; }
        public void commit(UUID villager) {
            if (closed || citizen.state != State.CONVERSION_PENDING || data.byEntity.get(original) != citizen
                    || villager == null || data.byEntity.containsKey(villager)) throw new IllegalStateException("Invalid civilian replacement");
            data.byEntity.remove(original);
            citizen.entity = villager;
            data.byEntity.put(villager, citizen);
            citizen.militaryClass = null;
            citizen.role = Role.CIVILIAN;
            citizen.state = State.LOADED;
            closed = true;
            data.setDirty();
        }
        @Override public void close() {
            if (!closed && citizen.state == State.CONVERSION_PENDING) { citizen.state = State.LOADED; data.setDirty(); }
            closed = true;
        }
    }

    /** Bed position for a civilian's HOME memory after discharge, or null when unhoused. */
    public static net.minecraft.core.GlobalPos homeOf(MinecraftServer server, UUID citizenId) {
        var c = PopulationData.get(server).citizens.get(citizenId);
        if (c == null || c.home == null) return null;
        var level = PopulationService.level(server, c.home);
        return level == null ? null : net.minecraft.core.GlobalPos.of(level.dimension(), c.home.pos());
    }

    /** Marks a citizen whose entity could not be verified as quarantined (never as dead). */
    public static void quarantine(MinecraftServer server, UUID citizenId) {
        var data = PopulationData.get(server);
        var c = data.citizens.get(citizenId);
        if (c != null && c.state != State.DECEASED) { c.state = State.QUARANTINED; data.setDirty(); }
    }
}
