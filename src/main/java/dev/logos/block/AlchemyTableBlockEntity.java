package dev.logos.block;

import dev.logos.port.ProblemReporter;
import dev.logos.port.TagValueInput;
import dev.logos.port.TagValueOutput;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntUnaryOperator;

import javax.annotation.Nullable;

import dev.logos.LogosMod;
import dev.logos.alchemy.Process;
import dev.logos.alchemy.ProcessCard;
import dev.logos.alchemy.ProductionLine;
import dev.logos.item.ManaCasketItem;
import dev.logos.runtime.FreeManaEntity;
import dev.logos.runtime.Lifeforms;
import dev.logos.runtime.ManaVessel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import dev.logos.port.ValueInput;
import dev.logos.port.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.fluids.FluidStack;
import dev.logos.port.CombinedResourceHandler;
import dev.logos.port.RangedResourceHandler;
import dev.logos.port.ResourceHandler;
import dev.logos.port.FluidResource;
import dev.logos.port.FluidStacksResourceHandler;
import dev.logos.port.ItemResource;
import dev.logos.port.ItemStacksResourceHandler;
import dev.logos.port.Transaction;
import dev.logos.port.TransactionContext;

/**
 * 炼金术桌, kept on its main half: a raw-material area and a product area, a mana pool and a fluid
 * tank. Hoppers and other mods' pipes may only put into the raw area (or the fuel slot) and only
 * take from the product area; the tank is open both ways. The pool fills from mana fuel, from free
 * mana that drifts onto the table, and from a wand's holder. A 魔匣 in the fuel slot is opened and
 * gives what the pool lacks ({@link OpenedCasket}); its empty casket comes out among the products.
 * A Hermes case beside the table serves as more storage: cards take what they designate from it,
 * and whatever lands among the products goes on into it.
 */
public class AlchemyTableBlockEntity extends BlockEntity implements GeoBlockEntity, ManaVessel, dev.logos.port.RemovalSideEffects {
    public static final int RAW_SLOTS = 18, PRODUCT_SLOTS = 9, SLOTS = RAW_SLOTS + PRODUCT_SLOTS;
    public static final int MAX_MANA = 1000;
    /** Ten buckets. One fluid at a time. */
    public static final int TANK_CAPACITY = 10_000;
    /** How much of the free mana touching the table it keeps (a lifeform keeps 0.8, a player 0.5 by default). */
    static final double FREE_MANA_EFFICIENCY = 0.8;
    /** How much a wand hands over per use. */
    public static final int WAND_CHARGE = 100;
    /** Process cards a table can hold at once without apparatus racks. */
    public static final int MAX_CARDS = 4;
    /** The cards each apparatus rack standing on one of its halves adds. */
    public static final int RACK_CARDS = 2;
    /** The most cards any table holds: with a rack over each half. */
    public static final int MOST_CARDS = MAX_CARDS + 2 * RACK_CARDS;
    /** Changes reach watching clients at most this often, for the hourglass and the tank. */
    private static final int SYNC_INTERVAL = 5;
    private static final RawAnimation FERMENT = RawAnimation.begin().thenLoop("animation.alchemy_table.ferment");
    /** A lever's controller is this and its process's ordinal; the selectors are modelled in process order. */
    private static final String LEVER = "lever_";

    private final ItemStacksResourceHandler items = new ItemStacksResourceHandler(SLOTS) {
        @Override
        protected void onContentsChanged(int index, ItemStack previousContents) {
            setChanged();
        }
    };
    private final ItemStacksResourceHandler fuel = new ItemStacksResourceHandler(1) {
        @Override
        public boolean isValid(int index, ItemResource resource) {
            return fuelValue(resource.toStack()) > 0 || resource.getItem() instanceof ManaCasketItem;
        }

        @Override
        protected void onContentsChanged(int index, ItemStack previousContents) {
            setChanged();
        }
    };
    private final OpenedCasket casket = new OpenedCasket(this::changed);
    private final FluidStacksResourceHandler tank = new FluidStacksResourceHandler(1, TANK_CAPACITY) {
        @Override
        protected void onContentsChanged(int index, FluidStack previousContents) {
            changed();
        }
    };
    /** What hoppers and pipes see: fuel and raw materials in, products out. Fuel first, so fuel finds its slot. */
    private final ResourceHandler<ItemResource> automation = new CombinedResourceHandler<>(
            OneWay.in(fuel, 0, 1), OneWay.in(items, 0, RAW_SLOTS), OneWay.out(items, RAW_SLOTS, SLOTS));
    private final ResourceHandler<ItemResource> rawArea = RangedResourceHandler.of(items, 0, RAW_SLOTS);
    private final ResourceHandler<ItemResource> productArea = RangedResourceHandler.of(items, RAW_SLOTS, SLOTS);
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    /** The process cards laid on the table, in order; routes name a card by its place here. */
    private final List<ProcessCard> cards = new ArrayList<>();
    /** The Hermes cases touching either half, found again every tick on the server: products go on into them, and cards take from them. */
    private List<ResourceHandler<ItemResource>> cases = List.of();

    private double mana;
    private boolean enabled = true;
    /** The processes some card is working, a bit each by ordinal: what the table animates. Not saved, worked out every tick. */
    private int working;
    private boolean dirty;

    public AlchemyTableBlockEntity(BlockPos pos, BlockState state) {
        super(LogosMod.ALCHEMY_TABLE_BE.get(), pos, state);
    }

    public ItemStacksResourceHandler items() {
        return items;
    }

    public ItemStacksResourceHandler fuel() {
        return fuel;
    }

    /** The 魔匣 taken from the fuel slot, for the screen; nothing can be put in or taken out. */
    public ItemStacksResourceHandler openedCasket() {
        return casket.slot();
    }

    public FluidStacksResourceHandler tank() {
        return tank;
    }

    public ResourceHandler<ItemResource> automation() {
        return automation;
    }

    /** The raw-material area: where pipes put things and where empty bottles come back. */
    public ResourceHandler<ItemResource> rawArea() {
        return rawArea;
    }

    public ResourceHandler<ItemResource> productArea() {
        return productArea;
    }

    /** Where cards find the items they designate: the table's own storage, then the Hermes cases beside it. */
    public List<ResourceHandler<ItemResource>> stores() {
        if (cases.isEmpty()) return List.of(items);
        List<ResourceHandler<ItemResource>> stores = new ArrayList<>(cases);
        stores.addFirst(items);
        return stores;
    }

    /** Each kind of thing the Hermes cases beside the table hold, for the screen's designation list; known on the server. */
    public List<ItemResource> caseStock() {
        List<ItemResource> stock = new ArrayList<>();
        for (ResourceHandler<ItemResource> box : cases) {
            for (int i = 0; i < box.size(); i++) {
                ItemResource r = box.getResource(i);
                if (!r.isEmpty() && !stock.contains(r)) stock.add(r);
            }
        }
        return stock;
    }

    public List<ProcessCard> cards() {
        return Collections.unmodifiableList(cards);
    }

    /** Lays a card of {@code process} on the table, in the next free place on the canvas; null when it is already full ({@link #cardCap}). */
    public @Nullable ProcessCard addCard(Process process) {
        return addCard(process, AlchemyTableUI.defaultX(cards.size()), AlchemyTableUI.defaultY(cards.size()));
    }

    /**
     * Lays a card of {@code process} on the table at ({@code x}, {@code y}) on its canvas; null when it
     * is already full ({@link #cardCap}), or for a process whose block (a blast furnace, a cauldron, a lit beacon) is not beside it.
     */
    public @Nullable ProcessCard addCard(Process process, int x, int y) {
        if (cards.size() >= cardCap() || !hasStation(process)) return null;
        ProcessCard card = new ProcessCard(process);
        card.moveTo(x, y);
        card.onChange(this::changed);
        cards.add(card);
        changed();
        return card;
    }

    /** Takes card {@code index} off: what it holds goes into storage (or drops if there is no room), and routes to it are undone. */
    public void removeCard(int index) {
        ProcessCard card = cards.remove(index);
        for (ItemStack s : card.contents()) {
            int left = s.getCount();
            try (Transaction tx = Transaction.openRoot()) {
                left -= rawArea.insert(ItemResource.of(s), left, tx);
                if (left > 0) left -= productArea.insert(ItemResource.of(s), left, tx);
                tx.commit();
            }
            if (left > 0 && level != null) Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY() + 1, worldPosition.getZ(), s.copyWithCount(left));
        }
        for (ProcessCard other : cards) other.cardRemoved(index);
        changed();
    }

    /** The cards as a production line, to be written down (in an alchemy manuscript); null while there are none. */
    public @Nullable ProductionLine line() {
        return cards.isEmpty() ? null : new ProductionLine(cards.stream().map(ProcessCard::plan).toList());
    }

    /**
     * Lays out {@code line}'s cards, empty, on a table that has none and room for them all ({@link #cardCap}); returns
     * whether it did. Their blocks are not asked for: a card whose block is not beside the table waits,
     * saying so. A line comes from an item, whose data can be forged, so it is put right as it is laid.
     */
    public boolean lay(ProductionLine line) {
        int count = line.steps().size();
        if (!cards.isEmpty() || count > cardCap()) return false;
        for (int i = 0; i < count; i++) {
            ProcessCard card = ProcessCard.of(fitted(line.steps().get(i), i, count));
            card.onChange(this::changed);
            cards.add(card);
        }
        changed();
        return true;
    }

    /**
     * Step {@code index} of a line of {@code count}, kept on the canvas (where the table puts its {@code index}th card
     * when the step leaves its place out) and routed only to keeping, the product area or another card of the line.
     * Its lock stays as written: one to a recipe that is not there (or not of its process) only holds the card, saying so.
     */
    private static ProductionLine.Step fitted(ProductionLine.Step step, int index, int count) {
        IntUnaryOperator target = t -> t == ProcessCard.KEEP || t == ProcessCard.PRODUCTS || t >= 0 && t < count && t != index ? t : ProcessCard.KEEP;
        return new ProductionLine.Step(step.process(), AlchemyTableUI.clampX(step.x().orElse(AlchemyTableUI.defaultX(index))),
                AlchemyTableUI.clampY(step.y().orElse(AlchemyTableUI.defaultY(index))), step.designations(), step.products(),
                step.routes().stream().map(r -> new ProcessCard.Route(r.product(), target.applyAsInt(r.target()))).toList(), target.applyAsInt(step.defaultRoute()), step.recipe());
    }

    /** Whether some card of {@code process} is mid-craft; known on clients too, a moment late. */
    public boolean isWorking(Process process) {
        return (working & 1 << process.ordinal()) != 0;
    }

    public FluidStack fluid() {
        return tank.getResource(0).toStack(tank.getAmountAsInt(0));
    }

    /** Pours the tank away. */
    public void clearTank() {
        tank.set(0, FluidResource.EMPTY, 0);
    }

    @Override
    public double mana() {
        return mana;
    }

    @Override
    public double maxMana() {
        return MAX_MANA;
    }

    public void setMana(double mana) {
        this.mana = Math.clamp(mana, 0, MAX_MANA);
        changed();
    }

    @Override
    public double receiveMana(double amount) {
        double taken = Math.clamp(amount, 0, MAX_MANA - mana);
        if (taken > 0) setMana(mana + taken);
        return taken;
    }

    /** The mana a fuel item gives the table; unstable fuel (a tainted shard) is not accepted. */
    public static int fuelValue(ItemStack stack) {
        Lifeforms.ManaFuel f = stack.getItemHolder().getData(LogosMod.MANA_FUEL);
        return f == null || f.unstable() ? 0 : (int) f.mana();
    }

    /** Every tick on the server: burn fuel that fits, work the process cards, take in free mana on the table, and tell clients what changed. */
    public static void serverTick(Level level, BlockPos pos, BlockState state, AlchemyTableBlockEntity table) {
        table.cases = table.adjacentCases();
        table.casket.work(table.fuel, MAX_MANA - table.mana, table::receiveMana, table::putProduct);
        ItemStack f = table.fuel.getResource(0).toStack(table.fuel.getAmountAsInt(0));
        int value = fuelValue(f);
        // Only burnt when it all fits, so no fuel is wasted.
        if (value > 0 && table.mana + value <= MAX_MANA) {
            table.fuel.set(0, table.fuel.getResource(0), f.getCount() - 1);
            table.setMana(table.mana + value);
        }
        int working = 0;
        // Switched off, or held by a redstone signal: the cards wait where they are.
        Component halt = !table.enabled ? Component.translatable("logos.alchemy_card.switched_off")
                : table.powered() ? Component.translatable("logos.alchemy_card.redstone") : null;
        int cap = table.cardCap();
        for (int i = 0; i < table.cards.size(); i++) {
            ProcessCard card = table.cards.get(i);
            // A card the table no longer has room for (a rack was taken off) waits for it, as one waits for its station.
            Component wait = halt != null ? halt : i >= cap ? Component.translatable("logos.alchemy_card.no_rack")
                    : table.hasStation(card.process) ? null : card.process.missingStation();
            if (wait != null) {
                card.pause(wait);
                continue;
            }
            if (card.tick(table) && card.process.onTable()) table.triggerAnim(LEVER + card.process.ordinal(), "press");
            if (card.working()) working |= 1 << card.process.ordinal();
        }
        if (working != table.working) {
            table.working = working;
            table.dirty = true;
        }
        table.unloadProducts();
        if (level.getGameTime() % 10 == 0 && table.mana < MAX_MANA) {
            for (FreeManaEntity orb : level.getEntitiesOfClass(FreeManaEntity.class, table.reach())) {
                orb.drainInto(table, FREE_MANA_EFFICIENCY);
            }
        }
        if (table.dirty && level.getGameTime() % SYNC_INTERVAL == 0) {
            table.dirty = false;
            level.sendBlockUpdated(pos, state, state, 3);
        }
    }

    /** What has landed in the product area goes on into the Hermes cases beside the table, as much as they take. */
    private void unloadProducts() {
        if (cases.isEmpty()) return;
        for (int i = RAW_SLOTS; i < SLOTS; i++) {
            ItemResource product = items.getResource(i);
            if (product.isEmpty()) continue;
            try (Transaction tx = Transaction.openRoot()) {
                int amount = items.getAmountAsInt(i), moved = 0;
                for (ResourceHandler<ItemResource> box : cases) if (moved < amount) moved += box.insert(product, amount - moved, tx);
                if (moved > 0 && items.extract(i, product, moved, tx) == moved) tx.commit();
            }
        }
    }

    /** Puts {@code stack} among the products, all of it or nothing; answers how many went in. */
    private int putProduct(ItemStack stack) {
        try (Transaction tx = Transaction.openRoot()) {
            int in = productArea.insert(ItemResource.of(stack), stack.getCount(), tx);
            if (in < stack.getCount()) return 0;
            tx.commit();
            return in;
        }
    }

    /** Whether the processes may run: the table's own switch (redstone can still hold it). */
    public boolean enabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        changed();
    }

    /** A redstone signal into either half stops the processes. */
    public boolean powered() {
        return level != null && (level.hasNeighborSignal(worldPosition) || level.hasNeighborSignal(AlchemyTableBlock.otherHalf(worldPosition, getBlockState())));
    }

    /**
     * Whether {@code process} can be worked here: always for the table's own apparatus, else while the
     * block that works it (a blast furnace, a cauldron, a lit beacon; vanilla's or another mod's kind of one) touches either half.
     */
    public boolean hasStation(Process process) {
        if (process.onTable()) return true;
        if (level == null) return false;
        for (BlockPos half : List.of(worldPosition, AlchemyTableBlock.otherHalf(worldPosition, getBlockState()))) {
            for (Direction d : Direction.values()) {
                if (process.worksAt(level, half.relative(d))) return true;
            }
        }
        return false;
    }

    /** The storage of each Hermes case touching either half. */
    private List<ResourceHandler<ItemResource>> adjacentCases() {
        List<ResourceHandler<ItemResource>> found = new ArrayList<>();
        for (BlockPos half : List.of(worldPosition, AlchemyTableBlock.otherHalf(worldPosition, getBlockState()))) {
            for (Direction d : Direction.values()) {
                if (level.getBlockEntity(half.relative(d)) instanceof HermesCaseBlockEntity box && !found.contains(box.storage())) found.add(box.storage());
            }
        }
        return found;
    }

    /**
     * How many process cards the table has room for: {@link #MAX_CARDS}, and {@link #RACK_CARDS} more for
     * each apparatus rack standing on it. Read from the blocks above it, so clients know it as well.
     */
    public int cardCap() {
        int cap = MAX_CARDS;
        if (level == null) return cap;
        for (BlockPos half : List.of(worldPosition, AlchemyTableBlock.otherHalf(worldPosition, getBlockState()))) {
            if (level.getBlockState(half.above()).getBlock() instanceof ApparatusRackBlock) cap += RACK_CARDS;
        }
        return cap;
    }

    /** Both halves of the table and a little above them. */
    private AABB reach() {
        BlockPos side = AlchemyTableBlock.otherHalf(worldPosition, getBlockState());
        return new AABB(worldPosition).minmax(new AABB(side)).inflate(0.5, 1, 0.5);
    }

    /** Saved, and shown to watching clients a moment later. */
    private void changed() {
        setChanged();
        dirty = true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        ValueOutput output = TagValueOutput.of(tag, registries);
        super.saveAdditional(tag, registries);
        items.serialize(output.child("items"));
        fuel.serialize(output.child("fuel"));
        casket.save(output);
        tank.serialize(output.child("tank"));
        output.putDouble("mana", mana);
        output.putBoolean("enabled", enabled);
        ValueOutput.ValueOutputList list = output.childrenList("cards");
        for (ProcessCard card : cards) card.save(list.addChild());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        ValueInput input = TagValueInput.create(ProblemReporter.DISCARDING, registries, tag);
        super.loadAdditional(tag, registries);
        input.child("items").ifPresent(items::deserialize);
        input.child("fuel").ifPresent(fuel::deserialize);
        casket.load(input);
        input.child("tank").ifPresent(tank::deserialize);
        mana = input.getDoubleOr("mana", 0);
        enabled = input.getBooleanOr("enabled", true);
        working = input.getIntOr("working", 0);
        cards.clear();
        for (ValueInput c : input.childrenListOrEmpty("cards")) {
            ProcessCard card = ProcessCard.load(c);
            if (card == null) continue;
            card.onChange(this::changed);
            cards.add(card);
        }
    }

    /** Clients draw the hourglass and the tank, so they get the pool and the tank (and, simply, the rest), and which processes are working. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        tag.putInt("working", working);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level == null) return;
        for (var handler : new ItemStacksResourceHandler[] {items, fuel}) {
            for (int i = 0; i < handler.size(); i++) {
                ItemStack s = handler.getResource(i).toStack(handler.getAmountAsInt(i));
                if (!s.isEmpty()) Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), s);
            }
        }
        for (ProcessCard card : cards) {
            for (ItemStack s : card.contents()) Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), s);
        }
        casket.drop(level, pos);
    }

    /**
     * The airlock bubbles while something ferments. Each process has a selector lever, pressed (a
     * triggered animation, sent from the server) when a card of that process finishes a craft. The
     * levers have no state of their own, so a press ending on the rest pose needs no hand-back.
     * The still's flame is the renderer's, from {@link #isWorking}.
     */
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<AlchemyTableBlockEntity>(this, "ferment", 4,
                test -> isWorking(Process.FERMENT) ? test.setAndContinue(FERMENT) : PlayState.STOP));
        for (Process p : Process.values()) {
            if (!p.onTable()) continue;
            controllers.add(new AnimationController<AlchemyTableBlockEntity>(this, LEVER + p.ordinal(), 0, test -> PlayState.STOP)
                    .triggerableAnim("press", RawAnimation.begin().thenPlay("animation.alchemy_table.select_" + p.ordinal())));
        }
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    /** A range of a handler that can only be put into, or only taken from. */
    static final class OneWay extends RangedResourceHandler<ItemResource> {
        private final boolean in;

        private OneWay(ResourceHandler<ItemResource> delegate, int start, int end, boolean in) {
            super(delegate, start, end);
            this.in = in;
        }

        static OneWay in(ResourceHandler<ItemResource> delegate, int start, int end) {
            return new OneWay(delegate, start, end, true);
        }

        static OneWay out(ResourceHandler<ItemResource> delegate, int start, int end) {
            return new OneWay(delegate, start, end, false);
        }

        @Override
        public boolean isValid(int index, ItemResource resource) {
            return in && super.isValid(index, resource);
        }

        @Override
        public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
            return in ? super.insert(index, resource, amount, transaction) : 0;
        }

        @Override
        public int insert(ItemResource resource, int amount, TransactionContext transaction) {
            return in ? super.insert(resource, amount, transaction) : 0;
        }

        @Override
        public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
            return in ? 0 : super.extract(index, resource, amount, transaction);
        }

        @Override
        public int extract(ItemResource resource, int amount, TransactionContext transaction) {
            return in ? 0 : super.extract(resource, amount, transaction);
        }
    }
}
