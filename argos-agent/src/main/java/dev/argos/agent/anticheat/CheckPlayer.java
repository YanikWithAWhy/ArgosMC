package dev.argos.agent.anticheat;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Everything the checks know about one player. The packet checks and the movement state belong to the player's
 * packet thread; the snapshot fields are written by the main thread once per tick and only read there.
 */
final class CheckPlayer implements Flagger {

    final UUID id;
    final String name;
    final int entityId;
    final Transactions transactions = new Transactions();
    final Violations violations = new Violations();

    final PacketChecks packets;
    final TimerCheck timer;
    final InventoryChecks inventory;
    final PlaceChecks place;
    final CombatChecks combat;
    final ClickChecks clicks;
    final AuraChecks aura;
    final MovementChecks movement;
    final VelocityCheck velocity;
    /** Main thread only. */
    final BreakChecks breaking;

    // Movement, as the client reported it. Packet thread only.
    double x;
    double y;
    double z;
    boolean hasPosition;
    float yaw;
    float pitch;
    /** Movement packets to come whose head turn the server forced with a teleport or rotation. */
    int forcedTurns;
    /** Whether the client sends a packet at the end of each tick; older clients do not. */
    boolean tickEnds;

    // From the main thread, once per tick.
    volatile MovementChecks.State moveState = MovementChecks.State.UNKNOWN;
    volatile boolean exempt;
    volatile boolean inVehicle;
    volatile double entityRange = 3.0;

    private final CheckConfig config;
    private final AnticheatHost host;
    private final Consumer<Runnable> mainThread;

    CheckPlayer(UUID id, String name, int entityId, CheckConfig config, TargetHistory history, AnticheatHost host,
            Consumer<Runnable> mainThread) {
        this.id = id;
        this.name = name;
        this.entityId = entityId;
        this.config = config;
        this.host = host;
        this.mainThread = mainThread;
        packets = new PacketChecks(this, config);
        timer = new TimerCheck(this, config, transactions);
        inventory = new InventoryChecks(this, config, transactions);
        place = new PlaceChecks(this, config);
        combat = new CombatChecks(this, config, transactions, history);
        clicks = new ClickChecks(this, config);
        aura = new AuraChecks(this, config);
        movement = new MovementChecks(this, config);
        velocity = new VelocityCheck(this, config);
        breaking = new BreakChecks(this, config);
    }

    @Override
    public void flag(Check check, double amount, Supplier<String> details) {
        CheckSettings settings = config.settings(check);
        long now = System.currentTimeMillis();
        Violations.Result result = violations.add(check, settings, amount, now);
        int ping = transactions.ping();
        host.flag(id, name, check, result.level(), details, ping < 0 ? null : ping, settings.silent());
        List<CheckSettings.Action> actions = result.actions();
        if (!actions.isEmpty()) {
            mainThread.accept(() -> actions.forEach(action -> host.act(id, check, result.level(), action)));
        }
    }

    /** End of a client tick: the checks that wait for the head rotation of the tick judge now. */
    void tickEnd(long now) {
        timer.tickEnd(now);
        place.tickEnd(yaw, pitch);
        combat.tickEnd(yaw, pitch, entityRange, forcedTurns > 0);
        aura.tickEnd(tickEnds);
        clicks.tickEnd();
        inventory.tickEnd();
    }
}
