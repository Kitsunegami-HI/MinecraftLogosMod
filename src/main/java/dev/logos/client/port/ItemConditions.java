package dev.logos.client.port;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.logos.LogosMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;

/**
 * Stands in for 26.1's {@code minecraft:condition} item model on {@code minecraft:has_component}: an item whose
 * definition in {@code assets/logos/items/} (the same files as on main) picks one model while its stack holds a
 * component and another while it does not (a written alchemy manuscript, an opened mana casket). Both models are baked
 * as extra models and the item's own model is wrapped to pick between them by the stack.
 */
@EventBusSubscriber(modid = LogosMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ItemConditions extends BakedModelWrapper<BakedModel> {
    /** One item's condition, as its definition reads. */
    private record Condition(ResourceLocation component, ModelResourceLocation onTrue, ModelResourceLocation onFalse) {}

    private static Map<ResourceLocation, Condition> conditions = Map.of();

    private final DataComponentType<?> component;
    private final BakedModel onTrue, onFalse;
    private final ItemOverrides overrides;

    private ItemConditions(DataComponentType<?> component, BakedModel onTrue, BakedModel onFalse) {
        super(onFalse);
        this.component = component;
        this.onTrue = onTrue;
        this.onFalse = onFalse;
        this.overrides = new ItemOverrides() {
            @Override
            public @Nullable BakedModel resolve(BakedModel model, ItemStack stack, @Nullable ClientLevel level, @Nullable LivingEntity entity, int seed) {
                BakedModel picked = stack.has(ItemConditions.this.component) ? ItemConditions.this.onTrue : ItemConditions.this.onFalse;
                return picked.getOverrides().resolve(picked, stack, level, entity, seed);
            }
        };
    }

    @Override
    public ItemOverrides getOverrides() {
        return overrides;
    }

    @SubscribeEvent
    static void register(ModelEvent.RegisterAdditional event) {
        conditions = read(Minecraft.getInstance().getResourceManager());
        conditions.values().forEach(c -> {
            event.register(c.onTrue());
            event.register(c.onFalse());
        });
    }

    @SubscribeEvent
    static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        conditions.forEach((item, c) -> {
            ModelResourceLocation inventory = ModelResourceLocation.inventory(item);
            BakedModel onTrue = models.get(c.onTrue()), onFalse = models.get(c.onFalse());
            DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(c.component());
            if (!models.containsKey(inventory) || onTrue == null || onFalse == null || type == null) {
                LogosMod.LOGGER.warn("Could not draw {} by {}: a model or the component is missing", item, c.component());
                return;
            }
            models.put(inventory, new ItemConditions(type, onTrue, onFalse));
        });
    }

    /** Every Logos item definition that is a {@code has_component} condition between two plain models. */
    private static Map<ResourceLocation, Condition> read(ResourceManager manager) {
        Map<ResourceLocation, Condition> out = new HashMap<>();
        manager.listResources("items", path -> path.getNamespace().equals(LogosMod.MODID) && path.getPath().endsWith(".json"))
                .forEach((path, resource) -> {
                    String name = path.getPath().substring("items/".length(), path.getPath().length() - ".json".length());
                    try (Reader reader = resource.openAsReader()) {
                        JsonObject model = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("model");
                        if (model == null || !"minecraft:condition".equals(string(model, "type"))
                                || !"minecraft:has_component".equals(string(model, "property"))) return;
                        ResourceLocation onTrue = plain(model.getAsJsonObject("on_true")), onFalse = plain(model.getAsJsonObject("on_false"));
                        if (onTrue == null || onFalse == null) return;
                        out.put(ResourceLocation.fromNamespaceAndPath(path.getNamespace(), name), new Condition(ResourceLocation.parse(string(model, "component")),
                                ModelResourceLocation.standalone(onTrue), ModelResourceLocation.standalone(onFalse)));
                    } catch (Exception e) {
                        LogosMod.LOGGER.warn("Could not read {}: {}", path, e.toString());
                    }
                });
        return out;
    }

    /** The model a {@code minecraft:model} branch draws; null for any other kind. */
    private static @Nullable ResourceLocation plain(@Nullable JsonObject branch) {
        return branch != null && "minecraft:model".equals(string(branch, "type")) ? ResourceLocation.parse(string(branch, "model")) : null;
    }

    private static @Nullable String string(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : null;
    }
}
