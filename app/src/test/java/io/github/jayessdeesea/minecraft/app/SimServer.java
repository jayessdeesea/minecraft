package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.craft.Recipe;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.protocol.BlockChange;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.ContainerUpdate;
import io.github.jayessdeesea.minecraft.protocol.EntityMove;
import io.github.jayessdeesea.minecraft.protocol.EntityUpdate;
import io.github.jayessdeesea.minecraft.protocol.HealthUpdate;
import io.github.jayessdeesea.minecraft.protocol.InventoryUpdate;
import io.github.jayessdeesea.minecraft.protocol.ItemSlot;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import io.github.jayessdeesea.minecraft.protocol.PlaySessionListeners;
import io.github.jayessdeesea.minecraft.protocol.PlayState;
import io.github.jayessdeesea.minecraft.protocol.PlayerPosition;
import io.github.jayessdeesea.minecraft.protocol.TimeUpdate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.IntStream;

import static io.github.jayessdeesea.minecraft.app.SimItems.*;

/**
 * The server's side of a squad simulation: one world, and a {@link PlaySession} per soldier that
 * answers as the vanilla server does, at once unless the scenario says ({@link SimAnswers}), each block act acknowledged
 * after its update - blocks broken and placed, items picked up,
 * inventory slots clicked and swapped, crafting in the 2x2 grid and at a table, a furnace that
 * burns a plank for 300 ticks and smelts in 200, the time of day; zombies that walk at the nearest
 * soldier, hit it, and die to its blows; and a soldier killed respawning empty-handed at spawn. What it doesn't model throws, naming the action, so a
 * scenario that needs more says so instead of quietly doing nothing.
 *
 * <p>Block-state and item IDs are protocol 777's (the pinned server's reports).
 */
final class SimServer {

    static final int AIR = 0, STONE = 1, GRASS = 9, DIRT = 10, COBBLESTONE = 14, BEDROCK = 88, WATER = 89,
            IRON_ORE = 134, COAL_ORE = 136, EMERALD_ORE = 11315, GLASS = 661, TORCH = 4926, OAK_LOG = 140, CRAFTING_TABLE = 6866, FURNACE = 6884, CHEST = 5544,
            SPRUCE_LOG = 143, SPRUCE_SAPLING = 32;
    /** A chest's own slots, as vanilla's single chest. */
    static final int CHEST_SLOTS = 27;
    /** What each chest holds, by its cell's key. */
    final Map<Long, int[][]> chests = new HashMap<>();
    /** Farmland, and wheat at its growth stages 0 to 7, as the server numbers their states. */
    static final int FARMLAND = 6875, WHEAT_SPROUT = 6867, WHEAT_RIPE = 6874;
    /** Ticks a crop takes per growth stage: far faster than the server's random ticks, so a scenario ripens in minutes. */
    static final int GROWTH_TICKS = 200;
    /** Each crop's place, and the tick it last grew. */
    private final Map<Long, int[]> crops = new HashMap<>();
    static final int ITEM_COBBLESTONE = 62, ITEM_DIRT = 55, ITEM_RAW_IRON = 1017, ITEM_COAL = 1010,
            ITEM_WOODEN_PICKAXE = 1027, ITEM_STONE_PICKAXE = 1037, ITEM_WOODEN_SWORD = 1025, ITEM_BREAD = 1067,
            ITEM_TORCH = 395, ITEM_OAK_LOG = 163;
    private static final int CRAFTING_MENU = 12, FURNACE_MENU = 14, GENERIC_9X3_MENU = 2;
    static final int ZOMBIE_TYPE = 154;
    static final int MIN_Y = -64;
    /** Chunks sent round a soldier on joining: radius 3, 7x7. */
    private static final int VIEW = 3;
    /** How far a thrown item carries to be picked up. */
    private static final double THROW_REACH = 5;

    private final SimClock clock;
    private final Terrain ground;
    private final Map<Long, Integer> placed = new HashMap<>();
    private final Map<String, Player> players = new LinkedHashMap<>();
    /** Each furnace placed: input, fuel, output - [item, count] or null - and fuel ticks left, smelt progress. */
    private final Map<Long, int[][]> furnaces = new HashMap<>();
    private final Map<Long, int[]> burning = new HashMap<>();
    /** What happened, in order, for a scenario to read. */
    final List<String> log = new ArrayList<>();
    /** When each kind of act is answered: at once unless a scenario says otherwise. */
    final SimAnswers answers = new SimAnswers();

    /** Writes every event so far to {@code target/sim/<scenario>-server.log}, beside the scenario's own log, for reading after a failure. */
    void dumpLog(String scenario) {
        try {
            java.nio.file.Path out = java.nio.file.Path.of("target", "sim", scenario + "-server.log");
            java.nio.file.Files.createDirectories(out.getParent());
            java.nio.file.Files.write(out, log);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
    private long dayTicks;
    private int nextEntity = 1000;
    /** The zombies: each walks at the nearest soldier, hits it, and dies to its blows (SimZombies). */
    private final SimZombies zombies = new SimZombies(this::block);
    /** The animals: each stands where it spawned till it is led (SimAnimals). */
    final SimAnimals animals = new SimAnimals(this::block);
    /** Deaths by soldier, for a scenario to count. */
    final Map<String, Integer> deaths = new HashMap<>();

    /** The world before anyone touches it: the block-state at each cell. */
    interface Terrain {
        int at(int x, int y, int z);
    }

    SimServer(SimClock clock, Terrain ground, long dayTicks) {
        this.clock = clock;
        this.ground = ground;
        this.dayTicks = dayTicks;
        clock.scheduler("server").scheduleAtFixedRate(this::tick, 50, 50, TimeUnit.MILLISECONDS);
    }

    int block(int x, int y, int z) {
        Integer changed = placed.get(key(x, y, z));
        return changed != null ? changed : ground.at(x, y, z);
    }

    void set(int x, int y, int z, int state) {
        placed.put(key(x, y, z), state);
        List<BlockChange> changes = List.of(new BlockChange(x, y, z, state));
        players.values().forEach(p -> {
            p.watched.saw(changes); // as its connection keeps a watched cell's updates, before the ack that follows
            p.listeners.onBlockChanges().accept(changes);
        });
    }

    /** Stands a chest at the cell, every slot a stack of {@code item}: a full one, for a scenario to start from. */
    void fullChest(int x, int y, int z, int item) {
        set(x, y, z, CHEST);
        int[][] held = new int[CHEST_SLOTS][];
        for (int slot = 0; slot < CHEST_SLOTS; slot++) {
            held[slot] = new int[]{item, 64};
        }
        chests.put(key(x, y, z), held);
    }

    /** Stands a chest at the cell holding one stack, {@code count} of {@code item}. */
    void stockedChest(int x, int y, int z, int item, int count) {
        set(x, y, z, CHEST);
        int[][] held = new int[CHEST_SLOTS][];
        held[0] = new int[]{item, count};
        chests.put(key(x, y, z), held);
    }

    static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | (y - MIN_Y) & 0xFFF;
    }

    long dayTicks() {
        return dayTicks;
    }

    /** A zombie at the given cell's feet, seen by every soldier at once. */
    int spawnZombie(double x, double y, double z) {
        int id = nextEntity++;
        zombies.spawn(id, x, y, z);
        players.values().forEach(p -> p.listeners.onEntitySpawn()
                .accept(new EntityUpdate(id, UUID.randomUUID(), ZOMBIE_TYPE, x, y, z)));
        log.add("a zombie spawned at " + x + "," + y + "," + z);
        return id;
    }

    /** A sheep grazing at the given cell's feet, seen by every soldier at once: killed, it gives its killer a white wool and a mutton. */
    int spawnSheep(double x, double y, double z) {
        return spawnAnimal(io.github.jayessdeesea.minecraft.bot.world.EntityTracker.SHEEP_TYPE_ID, x, y, z);
    }

    /** An animal of {@code type} at the given cell's feet, seen by every soldier at once. */
    int spawnAnimal(int type, double x, double y, double z) {
        int id = nextEntity++;
        animals.spawn(id, type, x, y, z, 8);
        players.values().forEach(p -> p.listeners.onEntitySpawn().accept(new EntityUpdate(id, UUID.randomUUID(), type, x, y, z)));
        log.add((type == io.github.jayessdeesea.minecraft.bot.world.EntityTracker.SHEEP_TYPE_ID ? "a sheep" : "an animal of type " + type) + " spawned at " + x + "," + y + "," + z);
        return id;
    }

    float health(String name) {
        return players.get(name).health;
    }

    int zombiesLeft() {
        return zombies.left();
    }

    private void tick() {
        dayTicks++;
        answers.tick();
        List.copyOf(players.values()).forEach(p -> p.stream.drain());
        if (zombies.left() > 0) {
            zombies.tick(players.values().stream().map(p -> new SimZombies.Target(() -> p.position, () -> p.health > 0, p.name, p::hurt)).toList(),
                    (id, z) -> players.values().forEach(p -> p.listeners.onEntityMove().accept(new EntityMove(id, z[0], z[1], z[2]))));
        }
        animals.pickedUp().forEach(drop -> {
            players.values().forEach(p -> p.listeners.onEntitiesRemoved().accept(List.of(drop.item())));
            Optional.ofNullable(players.get(drop.killer())).ifPresent(Player::pickUpKill);
            log.add(drop.killer() + " picked up the drops " + drop.item());
        });
        animals.follow(players.values().stream().filter(p -> p.health > 0).map(p -> new SimAnimals.Tempter(p.position.x(), p.position.y(), p.position.z(),
                p.heldItem().flatMap(ItemClassRegistry::classOf))).toList(), (id, a) -> players.values().forEach(p -> p.listeners.onEntityMove().accept(new EntityMove(id, a[0], a[1], a[2]))));
        grow();
        furnaces.forEach((at, f) -> {
            int[] state = burning.computeIfAbsent(at, a -> new int[2]);
            if (f[0] == null) {
                state[1] = 0;
                return;
            }
            if (state[0] == 0 && f[1] != null) {
                take(f, 1);
                state[0] = 300;
            }
            if (state[0] == 0) {
                return;
            }
            state[0]--;
            if (++state[1] >= 200) {
                state[1] = 0;
                int out = smelted(f[0][0]);
                take(f, 0);
                f[2] = f[2] == null ? new int[]{out, 1} : new int[]{f[2][0], f[2][1] + 1};
                players.values().stream().filter(p -> at.equals(p.open)).forEach(Player::sync);
            }
        });
        if (dayTicks % 20 == 0) {
            players.values().forEach(Player::sendTime);
        }
    }

    /** Each crop a stage further every {@link #GROWTH_TICKS}, until it's ripe. */
    private void grow() {
        crops.entrySet().removeIf(e -> {
            int[] c = e.getValue();
            int state = block(c[0], c[1], c[2]);
            if (state < WHEAT_SPROUT || state > WHEAT_RIPE) {
                return true; // harvested or trampled
            }
            if (state < WHEAT_RIPE && dayTicks - c[3] >= GROWTH_TICKS) {
                c[3] = (int) dayTicks;
                set(c[0], c[1], c[2], state + 1);
            }
            return false;
        });
    }

    /** Ripe wheat, by place, for a scenario to read. */
    long ripeWheat() {
        return crops.values().stream().filter(c -> block(c[0], c[1], c[2]) == WHEAT_RIPE).count();
    }

    /** The joins: each soldier spawns at {@code spawn} carrying {@code kit} ([slot, item, count] each). */
    SoldierRunner.Connector connector(PlayerPosition spawn, List<int[]> kit) {
        return connector(name -> spawn, name -> kit);
    }

    /** As {@link #connector(PlayerPosition, List)}, each soldier's spawn and kit its own. */
    SoldierRunner.Connector connector(Function<String, PlayerPosition> spawns,
                                      Function<String, List<int[]>> kits) {
        return (name, listeners) -> {
            Player player = new Player(name, listeners, spawns.apply(name));
            players.put(name, player);
            kits.apply(name).forEach(k -> player.slots[k[0]] = new int[]{k[1], k[2]});
            // As the server sends them: registries, the world, where it stands, its kit, its health.
            clock.scheduler(name + "-join").schedule(player::join, 50, TimeUnit.MILLISECONDS);
            return CompletableFuture.completedFuture(player);
        };
    }

    PlayerPosition position(String name) {
        return players.get(name).position;
    }

    /** How many items of {@code itemClass} {@code name} carries. */
    int count(String name, ItemClass itemClass) {
        int total = 0;
        for (int[] slot : players.get(name).slots) {
            if (slot != null && ItemClassRegistry.classOf(slot[0]).equals(Optional.of(itemClass))) {
                total += slot[1];
            }
        }
        return total;
    }

    int count(String name, int item) {
        int total = 0;
        for (int[] slot : players.get(name).slots) {
            if (slot != null && slot[0] == item) {
                total += slot[1];
            }
        }
        return total;
    }

    /** How many swaps with the hotbar the server has handled for {@code name}: a re-sent swap shows as one more. */
    long swaps(String name) {
        return log.stream().filter(l -> l.startsWith(name + " swapped slot ")).count();
    }

    /** The item in {@code name}'s window slot {@code slot} - 5 to 8 its armour, head first - or -1 with none. */
    int itemAt(String name, int slot) { return players.get(name).slots[slot] == null ? -1 : players.get(name).slots[slot][0]; }

    /** {@code name} killed outright, by {@code cause}: it respawns at spawn, as any death. */
    void kill(String name, String cause) {
        players.get(name).hurt(20, cause);
    }

    /** {@code name} starved to {@code health} with nothing in its stomach - the simulator has no hunger of its own. */
    void starve(String name, float health) {
        Player p = players.get(name);
        p.health = health;
        p.listeners.onHealth().accept(new HealthUpdate(health, 0));
    }

    void wear(String name, int left) {
        Player p = players.get(name);
        for (int[] s : p.slots) {
            if (s != null && uses(s[0]) != Integer.MAX_VALUE) {
                p.worn.put(s, uses(s[0]) - left);
            }
        }
    }




    static int itemOf(ItemClass itemClass) {
        return IntStream.range(0, 4096).filter(id -> ItemClassRegistry.classOf(id).equals(Optional.of(itemClass)))
                .findFirst().orElseThrow();
    }

    static int itemNamedOrMinus(String name) {
        return IntStream.range(0, 4096).filter(id -> ItemClassRegistry.nameOf(id).equals(Optional.of(name)))
                .findFirst().orElse(-1);
    }



    private final class Player implements PlaySession {
        final String name;
        final PlaySessionListeners listeners;
        PlayerPosition position;
        final PlayerPosition spawn;
        /** Uses each pickaxe carried has had, by its stack: a swap moves the stack, and its wear with it. */
        final Map<int[], Integer> worn = new IdentityHashMap<>();
        float health = 20;
        final int[][] slots = new int[46][];
        int held;
        boolean connected = true;
        final int[][] grid2 = new int[5][];
        int[] cursor;
        int[][] tableGrid;
        /** The table or furnace open, by cell key, and its window's ID. */
        Long open;
        int openId = -1;
        int nextId = 1;
        /** Its acts in the order sent, handled as the scenario answers them; a new connection's starts at sequence 0. */
        final SimAnswers.Stream stream = answers.stream();

        Player(String name, PlaySessionListeners listeners, PlayerPosition spawn) {
            this.name = name;
            this.listeners = listeners;
            this.position = spawn;
            this.spawn = spawn;
            this.digs = new SimDigs(SimServer.this, clock, name, () -> position, this::heldItem, this::give, slots, () -> held, worn, this::sendSlot);
        }

        void hurt(int damage, String cause) {
            if (health <= 0) {
                return;
            }
            health = Math.max(0, health - damage);
            if (health == 0) { // the death packet first, then health 0 - as the server sends them: the client respawns on the second
                deaths.merge(name, 1, Integer::sum);
                log.add(name + " died: " + cause);
                listeners.onDeath().accept(cause);
            }
            listeners.onHealth().accept(new HealthUpdate(health, 20));
        }

        /** The chunks this soldier has been sent: those in view of where it joined, and of where it has walked since. */
        private final SimChunks served = new SimChunks();

        void join() {
            listeners.onRegistry().accept("minecraft:world_clock", List.of("minecraft:overworld"));
            listeners.onRegistry().accept("minecraft:enchantment", List.of());
            served.comeIntoView(position.x(), position.z(), VIEW).forEach(c -> listeners.onChunkUpdate().accept(SimChunks.chunk(SimServer.this::block, c[0], c[1])));
            listeners.onPlayerPosition().accept(position);
            sendInventory();
            listeners.onHealth().accept(new HealthUpdate(20, 20));
            sendTime();
        }

        void sendTime() {
            listeners.onTime().accept(new TimeUpdate(dayTicks, Map.of(0, new TimeUpdate.Clock(dayTicks, 1))));
        }

        private Optional<ItemSlot> item(int slot) {
            int[] s = slots[slot];
            return s == null ? Optional.empty() : Optional.of(new ItemSlot(s[0], s[1], 0, false, Map.of()));
        }

        private void sendInventory() {
            List<Optional<ItemSlot>> all = new ArrayList<>();
            for (int i = 0; i < slots.length; i++) {
                all.add(item(i));
            }
            listeners.onInventory().accept(new InventoryUpdate.Contents(all, true));
            listeners.onInventory().accept(new InventoryUpdate.HeldSlot(held));
        }

        private void sendSlot(int slot) {
            listeners.onInventory().accept(new InventoryUpdate.Slot(slot, item(slot)));
        }

        private Optional<Integer> heldItem() {
            int[] s = slots[36 + held];
            return s == null ? Optional.empty() : Optional.of(s[0]);
        }

        /** A sheep's drops into its hands: a white wool and a mutton. */
        void pickUpKill() {
            give(itemOf(ItemClass.WOOL));
            give(itemNamedOrMinus("mutton"));
            sync();
        }

        private void give(int item) {
            int slot = SimItems.pickUp(slots, item);
            if (slot >= 0) {
                sendSlot(slot);
            } else {
                log.add(name + "'s inventory is full: " + item + " left on the ground");
            }
        }

        @Override
        public PlayState playState() {
            return new PlayState(players.size(), "minecraft:overworld", 0);
        }

        @Override
        public void reportPosition(double x, double y, double z, float yaw, float pitch, boolean onGround) {
            stream.act(() -> {
                position = new PlayerPosition(x, y, z);
                served.comeIntoView(x, z, VIEW).forEach(c -> listeners.onChunkUpdate().accept(SimChunks.chunk(SimServer.this::block, c[0], c[1]))); // as it crosses a chunk line
                // Trampling, as vanilla's farmland: landing on it from more than half a block turns it to
                // dirt (vanilla: a chance of the fall less half a block; here always).
                peakY = Math.max(peakY, y);
                if (onGround) {
                    int bx = (int) Math.floor(x), by = (int) Math.floor(y - 0.01), bz = (int) Math.floor(z);
                    if (peakY - y > 0.5 && block(bx, by, bz) == FARMLAND) {
                        set(bx, by, bz, DIRT);
                        log.add(name + " trampled the farmland at " + bx + "," + by + "," + bz + " falling from " + peakY + " to " + y);
                    }
                    peakY = y;
                }
            });
        }

        /** The highest it has been since it last stood on the ground. */
        private double peakY = Double.NEGATIVE_INFINITY;

        @Override
        public void endTick() {
        }

        @Override
        public void respawn() {
            clicks.closed(); // the new player starts on its own inventory, as the live session's does
            stream.act(() -> {
                open = null;
                openId = -1;
                // Kit dropped where it died - not modelled as items on the ground: it's gone.
                Arrays.fill(slots, null);
                health = 20;
                position = spawn;
                sendInventory();
                listeners.onHealth().accept(new HealthUpdate(health, 20));
                listeners.onPlayerPosition().accept(spawn);
            });
        }

        @Override
        public void attack(int entityId) {
            stream.act(() -> {
                double[] fell = Optional.ofNullable(animals.at(entityId)).map(double[]::clone).orElse(null);
                SimAnimals.Hit hit = animals.hit(entityId, position.x(), position.z(), heldItem().map(i -> i == ITEM_WOODEN_SWORD ? 4 : 1).orElse(1));
                if (hit == SimAnimals.Hit.OUT_OF_REACH) {
                    log.add(name + " REFUSED: attack on " + entityId + " out of reach");
                } else if (hit == SimAnimals.Hit.KILLED) {
                    players.values().forEach(p -> p.listeners.onEntitiesRemoved().accept(List.of(entityId)));
                    if (animals.drops.lie()) { // on the ground where it fell, picked up as the scenario says
                        int item = nextEntity++;
                        players.values().forEach(p -> p.listeners.onEntitySpawn().accept(new EntityUpdate(item, UUID.randomUUID(),
                                io.github.jayessdeesea.minecraft.bot.world.EntityTracker.ITEM_TYPE_ID, fell[0], fell[1], fell[2])));
                        animals.lie(item, name);
                    } else if (animals.drops.any()) {
                        pickUpKill(); // its drops walked onto at once: the hunter stands over them
                    }
                    log.add(name + " killed sheep " + entityId);
                }
                if (hit != SimAnimals.Hit.NONE) {
                    return;
                }
                int damage = heldItem().map(i -> i == ITEM_WOODEN_SWORD ? 4 : itemNamedOrMinus("stone_sword") == i ? 5 : 1).orElse(1);
                SimZombies.Hit struck = zombies.hit(entityId, position, damage);
                if (struck == SimZombies.Hit.OUT_OF_REACH) {
                    log.add(name + " REFUSED: attack on " + entityId + " out of reach");
                } else if (struck == SimZombies.Hit.KILLED) {
                    players.values().forEach(p -> p.listeners.onEntitiesRemoved().accept(List.of(entityId)));
                    log.add(name + " killed zombie " + entityId);
                }
            });
        }

        @Override
        public void sendChatCommand(String command) {
            log.add(name + " /" + command);
            // A whisper, as the server delivers one: to its one listener, from its sender.
            String[] words = command.split(" ", 3);
            if (words.length == 3 && words[0].equals("msg") && players.containsKey(words[1])) {
                players.get(words[1]).listeners.onChat().accept(new io.github.jayessdeesea.minecraft.protocol.ChatMessage(
                        OperatorOrders.offlineUuid(name), words[2]));
            }
        }

        @Override
        public void sendChat(String message) {
            log.add(name + ": " + message);
        }

        @Override
        public int acknowledged() {
            return stream.acked();
        }

        /** The cells its block acts wait on, and what this player was sent for each, as a connection keeps them. */
        final io.github.jayessdeesea.minecraft.protocol.WatchedCells watched = new io.github.jayessdeesea.minecraft.protocol.WatchedCells();

        @Override
        public void watch(int x, int y, int z) {
            watched.watch(x, y, z);
        }

        @Override
        public java.util.OptionalInt seen(int x, int y, int z) {
            return watched.seen(x, y, z);
        }

        @Override
        public void unwatch(int x, int y, int z) {
            watched.unwatch(x, y, z);
        }

        /** Its inventory's clicks sent, and the window it has heard opened, as the live session keeps them. */
        private final SimClicks clicks = new SimClicks();

        @Override
        public int clicksSent() {
            return clicks.sent();
        }

        @Override
        public boolean inventoryClickable() {
            return clicks.clickable();
        }

        @Override
        public int useBlock(int x, int y, int z) {
            int state = block(x, y, z);
            boolean window = state == CHEST || state == CRAFTING_TABLE || state == FURNACE;
            return stream.blockAct(window ? SimAnswers.Kind.WINDOW : SimAnswers.Kind.BLOCK, () -> useBlockNow(x, y, z));
        }

        private void useBlockNow(int x, int y, int z) {
            if (!SimDigs.reaches(position, x, y, z)) {
                log.add(name + " REFUSED: use of " + x + "," + y + "," + z + " from " + position);
                return;
            }
            int state = block(x, y, z);
            // A chest under a solid block doesn't open, as the server's: its lid can't lift.
            if (state == CHEST && block(x, y + 1, z) != AIR && block(x, y + 1, z) != CHEST && block(x, y + 1, z) != TORCH) {
                log.add(name + " REFUSED: the chest at " + x + "," + y + "," + z + " is under a block");
                return;
            }
            if (state == CHEST) {
                open = key(x, y, z);
                // A chest the world was made with holds nothing till something's put in: as the server's.
                chests.computeIfAbsent(open, k -> new int[CHEST_SLOTS][]);
                openId = nextId++;
                clicks.opened(openId);
                listeners.onContainer().accept(new ContainerUpdate.Opened(openId, GENERIC_9X3_MENU));
                sync();
                return;
            }
            if (io.github.jayessdeesea.minecraft.bot.world.WorldModel.gateState(state)) {
                set(x, y, z, io.github.jayessdeesea.minecraft.bot.world.WorldModel.shutGateState(state) ? state - 2 : state + 2); // any gate swings: its open state is two under its shut one (recorded ground has birch and spruce ones)
                return;
            }
            if (state == CRAFTING_TABLE || state == FURNACE) {
                open = key(x, y, z);
                openId = nextId++;
                tableGrid = new int[10][];
                clicks.opened(openId);
                listeners.onContainer().accept(new ContainerUpdate.Opened(openId, state == FURNACE ? FURNACE_MENU : CRAFTING_MENU));
                sync();
                return;
            }
            Optional<ItemClass> held = heldItem().flatMap(ItemClassRegistry::classOf);
            if (held.equals(Optional.of(ItemClass.CRAFTING_TABLE)) || held.equals(Optional.of(ItemClass.FURNACE))) {
                int px = x, py = y + 1, pz = z;
                if (block(px, py, pz) != AIR || bodyIn(px, py, pz)) {
                    return; // the server won't place into a block or a body
                }
                take(slots, 36 + this.held);
                boolean furnace = held.get() == ItemClass.FURNACE;
                set(px, py, pz, furnace ? FURNACE : CRAFTING_TABLE);
                if (furnace) {
                    furnaces.put(key(px, py, pz), new int[3][]);
                }
                log.add(name + " placed a " + held.get() + " at " + px + "," + py + "," + pz);
                sync();
                return;
            }
            throw new UnsupportedOperationException("simulated: using " + heldItem() + " on block " + state + " at " + x + "," + y + "," + z);
        }

        /** Whether a player's box is in the cell, the placer's own too: vanilla places no block whose box meets a body's. */
        private boolean bodyIn(int x, int y, int z) {
            return players.values().stream().anyMatch(p -> SiteGeometry.overlaps(new io.github.jayessdeesea.minecraft.command.Position(
                    p.position.x(), p.position.y(), p.position.z()), new io.github.jayessdeesea.minecraft.bot.nav.BlockPos(x, y, z)));
        }

        private boolean furnaceOpen() {
            return open != null && furnaces.containsKey(open);
        }

        private boolean chestOpen() {
            return open != null && chests.containsKey(open);
        }

        private int containerSize() {
            return furnaceOpen() ? 3 : chestOpen() ? CHEST_SLOTS : 10;
        }

        private int[][] holderFor(int window, int slot) {
            if (window == 0) {
                return slot >= 1 && slot <= 4 ? grid2 : slots;
            }
            return slot < containerSize() ? furnaceOpen() ? furnaces.get(open) : chestOpen() ? chests.get(open) : tableGrid : slots;
        }

        private int indexFor(int window, int slot) {
            return window == 0 || slot < containerSize() ? slot : slot - containerSize() + 9;
        }

        /** The inventory to the soldier: its own window, or through the open container's. */
        void sync() {
            if (open == null) {
                sendInventory();
                return;
            }
            int size = containerSize();
            int[][] own = furnaceOpen() ? furnaces.get(open) : chestOpen() ? chests.get(open) : tableGrid;
            List<Optional<ItemSlot>> window = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                window.add(stack(own[i]));
            }
            for (int slot = 9; slot < 45; slot++) {
                window.add(item(slot));
            }
            listeners.onContainer().accept(new ContainerUpdate.Contents(openId, 0, window, true));
        }

        private Optional<ItemSlot> stack(int[] s) {
            return s == null ? Optional.empty() : Optional.of(new ItemSlot(s[0], s[1], 0, false, Map.of()));
        }

        @Override
        public int useBlockFace(int x, int y, int z, BlockFace face) {
            return stream.blockAct(SimAnswers.Kind.BLOCK, () -> useBlockFaceNow(x, y, z, face));
        }

        private void useBlockFaceNow(int x, int y, int z, BlockFace face) {
            Optional<Integer> held = heldItem();
            Optional<ItemClass> using = held.flatMap(ItemClassRegistry::classOf);
            // A hoe tills dirt or grass with nothing on it; seeds go into farmland with nothing on it.
            if (using.equals(Optional.of(ItemClass.HOE)) || using.equals(Optional.of(ItemClass.SEEDS))) {
                if (!SimDigs.reaches(position, x, y, z) || block(x, y + 1, z) != AIR) {
                    return;
                }
                if (using.get() == ItemClass.HOE && (block(x, y, z) == DIRT || block(x, y, z) == GRASS)) {
                    set(x, y, z, FARMLAND);
                    log.add(name + " tilled " + x + "," + y + "," + z);
                } else if (using.get() == ItemClass.SEEDS && block(x, y, z) == FARMLAND) {
                    int[] s = slots[36 + this.held];
                    slots[36 + this.held] = s[1] == 1 ? null : new int[]{s[0], s[1] - 1};
                    sendSlot(36 + this.held);
                    set(x, y + 1, z, WHEAT_SPROUT);
                    crops.put(key(x, y + 1, z), new int[]{x, y + 1, z, (int) dayTicks});
                    log.add(name + " sowed " + x + "," + (y + 1) + "," + z);
                }
                return;
            }
            // A workshop's table or furnace goes in against a face like any block.
            Optional<ItemClass> station = held.flatMap(ItemClassRegistry::classOf)
                    .filter(c -> c == ItemClass.CRAFTING_TABLE || c == ItemClass.FURNACE || c == ItemClass.CHEST);
            Optional<Integer> block = station.<Integer>map(c -> c == ItemClass.FURNACE ? FURNACE : c == ItemClass.CHEST ? CHEST : CRAFTING_TABLE)
                    .or(() -> held.flatMap(SimItems::placesAs));
            if (block.isEmpty() && held.isEmpty()) { // an empty hand used on a block does nothing, as on the server
                return;
            } else if (block.isEmpty()) {
                throw new UnsupportedOperationException("simulated: using " + held + " on block " + block(x, y, z) + " at " + x + "," + y + "," + z);
            }
            int px = x + face.dx, py = y + face.dy, pz = z + face.dz;
            if (!SimDigs.reaches(position, x, y, z)) {
                log.add(name + " REFUSED: place at " + px + "," + py + "," + pz + " from " + position);
                sendSlot(36 + this.held);
                return;
            }
            boolean collides = block.get() != TORCH && block.get() != SPRUCE_SAPLING; // a body stops only a block it can't walk through
            if (block(x, y, z) == AIR || block(px, py, pz) != AIR && block(px, py, pz) != WATER || collides && bodyIn(px, py, pz)) {
                return; // nothing to place against, or somewhere taken - by a block or a body: the server ignores it
            }
            int[] s = slots[36 + this.held];
            slots[36 + this.held] = s[1] == 1 ? null : new int[]{s[0], s[1] - 1};
            sendSlot(36 + this.held);
            set(px, py, pz, block.get());
            if (block.get() == FURNACE) {
                furnaces.put(key(px, py, pz), new int[3][]);
            }
            if (block.get() == CHEST) {
                chests.put(key(px, py, pz), new int[CHEST_SLOTS][]);
            }
            log.add(name + " placed " + block.get() + " at " + px + "," + py + "," + pz);
        }

        @Override
        public int useItem(float yaw, float pitch) {
            return stream.blockAct(SimAnswers.Kind.BLOCK, () -> useItemNow(yaw, pitch));
        }

        private void useItemNow(float yaw, float pitch) {
            int bucket = SimBuckets.use(SimServer.this, position, yaw, pitch, heldItem().orElse(-1), e -> log.add(name + " " + e))
                    .orElseThrow(() -> new UnsupportedOperationException("simulated: using " + heldItem()));
            slots[36 + held] = new int[]{bucket, 1};
            sendSlot(36 + held);
        }

        @Override
        public void raiseShield(float yaw, float pitch) {
            stream.blockAct(SimAnswers.Kind.BLOCK, () -> { }); // a Use Item, under a sequence as live; the simulation keeps no shield
        }

        @Override
        public void releaseUseItem() {
            stream.act(() -> { }); // in its place among the acts; the simulation keeps no shield
        }

        @Override
        public void setSprinting(boolean sprinting) {
        }
        @Override public void swingArm() { } // the charge started over: the simulation keeps no charge

        /**
         * A click at {@code slot} of {@code window}: gated and counted as the live session does it, then handled as the
         * server does - one in the inventory's own window dropped unanswered while another is open.
         */
        private void clicked(int window, int slot, Runnable handled) {
            clicks.clicked(window, slot);
            stream.act(SimAnswers.Kind.SLOT, () -> {
                if (window != 0 || open == null) {
                    handled.run();
                }
            });
        }

        @Override
        public void quickMove(int window, int stateId, int slot) {
            clicked(window, slot, () -> quickMoveNow(window, slot));
        }

        private void quickMoveNow(int window, int slot) {
            if (window != 0 && window != openId) {
                return; // the server ignores a click for a window that isn't open
            }
            if (window != 0 && chestOpen()) {
                int[][] chest = chests.get(open);
                if (slot < CHEST_SLOTS) {
                    if (chest[slot] != null) {
                        SimItems.store(slots, name, chest[slot]);
                        chest[slot] = null;
                    }
                } else {
                    int from = slot - CHEST_SLOTS + 9;
                    for (int c = 0; c < CHEST_SLOTS && slots[from] != null; c++) {
                        if (chest[c] == null) {
                            chest[c] = slots[from];
                            slots[from] = null;
                        }
                    }
                }
                sync();
                return;
            }
            if (window != 0 && furnaceOpen()) {
                int[][] f = furnaces.get(open);
                if (slot < 3 && f[slot] != null) {
                    SimItems.store(slots, name, f[slot]);
                    f[slot] = null;
                } else if (slot >= 3) {
                    throw new UnsupportedOperationException("simulated: shift-click into a furnace");
                }
            } else if (slot == 0) {
                int[][] grid = window == 0 ? grid2 : tableGrid;
                int width = window == 0 ? 2 : 3;
                Optional<Recipe> recipe;
                while ((recipe = match(grid, width)).isPresent()) {
                    Recipe r = recipe.get();
                    for (int cell = 1; cell < grid.length; cell++) {
                        if (grid[cell] != null) {
                            take(grid, cell);
                        }
                    }
                    SimItems.store(slots, name, new int[]{r.item().map(SimItems::itemNamed).orElseGet(() -> itemOf(r.makes())), r.yield()});
                    log.add(name + " crafted " + r.name() + (window == 0 ? "" : " at " + open)); // at a table: its cell, by key
                }
            } else if (window == 0 && slot >= 5 && slot <= 8 || window == 0 && slot == 45) {
                throw new UnsupportedOperationException("simulated: shift-click out of slot " + slot);
            } else if (window == 0) {
                // Armour shift-clicked on: into the slot it fits, if that's empty.
                int[] s = slots[slot];
                OptionalInt fits = s == null ? OptionalInt.empty() : ItemClassRegistry.armourSlot(s[0]);
                if (fits.isEmpty()) {
                    throw new UnsupportedOperationException("simulated: shift-click of " + (s == null ? "nothing" : s[0]) + " in slot " + slot);
                }
                if (slots[fits.getAsInt()] == null) {
                    slots[fits.getAsInt()] = s;
                    slots[slot] = null;
                }
            } else {
                throw new UnsupportedOperationException("simulated: shift-click slot " + slot + " of a table");
            }
            sync();
        }

        @Override
        public void click(int window, int stateId, int slot, boolean right) {
            clicked(window, slot, () -> clickNow(window, slot, right));
        }

        private void clickNow(int window, int slot, boolean right) {
            if (window != 0 && window != openId) {
                return;
            }
            int[][] holder = holderFor(window, slot);
            int index = indexFor(window, slot);
            int[] there = holder[index];
            if (cursor == null) {
                if (there != null && !right) {
                    cursor = there;
                    holder[index] = null;
                }
            } else if (there == null || there[0] == cursor[0]) {
                int moving = right ? 1 : cursor[1];
                int count = there == null ? 0 : there[1];
                int fits = Math.min(moving, maxStack(cursor[0]) - count);
                holder[index] = new int[]{cursor[0], count + fits};
                cursor = cursor[1] - fits == 0 ? null : new int[]{cursor[0], cursor[1] - fits};
            } else {
                holder[index] = cursor;
                cursor = there;
            }
            sync();
        }

        @Override
        public void swapWithHotbar(int containerId, int stateId, int slot, int hotbarSlot) {
            clicked(containerId, slot, () -> swapWithHotbarNow(containerId, slot, hotbarSlot));
        }

        private void swapWithHotbarNow(int containerId, int slot, int hotbarSlot) {
            if (containerId != 0) {
                throw new UnsupportedOperationException("simulated: swap in container " + containerId);
            }
            int other = hotbarSlot == 40 ? 45 : 36 + hotbarSlot;
            int[] a = slots[slot];
            slots[slot] = slots[other];
            slots[other] = a;
            sync();
            log.add(name + " swapped slot " + slot + " with hotbar " + hotbarSlot);
        }

        @Override
        public void throwOne(int containerId, int stateId, int slot) {
            clicked(containerId, slot, () -> throwOneNow(containerId, slot));
        }

        private void throwOneNow(int containerId, int slot) {
            if (containerId != 0 || slots[slot] == null) {
                throw new UnsupportedOperationException("simulated: throwing from slot " + slot + " of " + containerId);
            }
            int item = slots[slot][0];
            take(slots, slot);
            sync();
            // Thrown toward a squadmate, it's picked up by the nearest one within a throw's reach.
            players.values().stream().filter(p -> p != this)
                    .filter(p -> Math.hypot(p.position.x() - position.x(), p.position.z() - position.z()) <= THROW_REACH)
                    .min(Comparator.comparingDouble(p -> Math.hypot(p.position.x() - position.x(), p.position.z() - position.z())))
                    .ifPresentOrElse(p -> {
                        p.give(item);
                        log.add(name + " threw " + item + " to " + p.name);
                    }, () -> log.add(name + " threw " + item + " on the ground"));
        }

        @Override
        public void throwStack(int containerId, int stateId, int slot) {
            clicked(containerId, slot, () -> throwStackNow(containerId, slot));
        }

        private void throwStackNow(int containerId, int slot) {
            if (containerId != 0 || slots[slot] == null) {
                throw new UnsupportedOperationException("simulated: throwing a stack from slot " + slot + " of " + containerId);
            }
            int[] stack = slots[slot];
            slots[slot] = null;
            sync();
            log.add(name + " threw away " + stack[1] + " of " + stack[0]);
        }

        /** This player's digging: when each dig began, and what finishing one does. */
        private final SimDigs digs;

        @Override
        public int startDigging(int x, int y, int z) {
            return stream.blockAct(SimAnswers.Kind.BLOCK, () -> digs.start(x, y, z));
        }

        @Override
        public int finishDigging(int x, int y, int z) {
            return stream.blockAct(SimAnswers.Kind.BLOCK, () -> digs.finish(x, y, z));
        }

        @Override
        public void closeContainer(int window) {
            clicks.closed();
            stream.act(() -> {
                int[][] grid = window == 0 ? grid2 : window == openId && !furnaceOpen() ? tableGrid : null;
                if (grid != null) {
                    for (int cell = 1; cell < grid.length; cell++) {
                        if (grid[cell] != null) {
                            SimItems.store(slots, name, grid[cell]);
                            grid[cell] = null;
                        }
                    }
                }
                if (cursor != null) {
                    SimItems.store(slots, name, cursor);
                    cursor = null;
                }
                if (open != null) { // whichever id is sent, as the server closes what is open
                    int closed = openId;
                    open = null;
                    openId = -1;
                    listeners.onContainer().accept(new ContainerUpdate.Closed(closed));
                }
                // As the server: what the grid and cursor gave back comes as slot updates, never a full Contents - that is
                // a click's answer.
                for (int slot = 0; slot < slots.length; slot++) {
                    sendSlot(slot);
                }
            });
        }

        @Override
        public void selectHotbarSlot(int hotbarSlot) {
            stream.act(() -> {
                held = hotbarSlot;
                listeners.onInventory().accept(new InventoryUpdate.HeldSlot(held));
            });
        }

        @Override
        public boolean isOpen() {
            return connected;
        }

        @Override
        public void close() {
            connected = false;
        }
    }
}
