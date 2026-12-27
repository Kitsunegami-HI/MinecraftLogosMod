package dev.logos.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import dev.logos.LogosMod;
import dev.logos.client.ChargeVisuals;
import dev.logos.client.ClientCharges;
import dev.logos.client.FieldVisuals;
import dev.logos.client.LogosFx;
import dev.logos.lang.Element;
import dev.logos.net.FxPayload;
import dev.logos.net.FxPayload.Kind;
import dev.logos.runtime.Vfx;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Fixed camera, the same seven spells in sunlight, darkness and behind solid blocks. */
@LDLRegisterClient(name = "logos_spell_light", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
@EventBusSubscriber(modid = LogosMod.MODID, value = Dist.CLIENT)
public class SpellLightScenario implements UIScenario {
    private static final Element[] ELEMENTS = { Element.FIRE, Element.FROST, Element.LIGHTNING,
            Element.VOID, Element.ARCANE, Element.LIFE, Element.PHYSICAL };
    private static Kind running;
    private static int frame;
    private boolean gui;
    private CameraType view;

    @Override public void configure(ScenarioOptions o) {
        o.tags("logos", "vfx").guiScale(2).scenarioTimeoutMs(120_000);
    }

    private static void send(Kind kind, int i, int variant, float x, float y, float z, float a, float b, float c, float size) {
        LogosFx.handle(new FxPayload((byte)kind.ordinal(), (byte)ELEMENTS[i].ordinal(), (byte)variant,
                x, y, z, a, b, c, size, 50600 + i, -1, 0, -1));
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (running == null) return;
        for (int i = 0; i < ELEMENTS.length; i++) {
            float x = (i - 3) * 2.3f;
            if (running == Kind.TRAIL) {
                float f = frame * .14f;
                send(running, i, 0, x + .55f * (float)Math.sin(f), 100 + frame * .16f, 6,
                        .077f * (float)Math.cos(f), .16f, 0, .36f);
            } else if (running == Kind.BEAM_HOLD) {
                send(running, i, 0, x - .8f, 100.1f, 6, x + .8f, 105, 6, .38f);
            } else if (running == Kind.FIELD_HOLD && i < 3) {
                send(running, i + 3, 0, (i - 1) * 5, 101, 6, frame, 140, 30, 2.4f);
            }
        }
        frame++;
    }

    private static void start(Kind kind) {
        running = kind;
        frame = 0;
    }

    private static void stop() {
        for (int i = 0; i < ELEMENTS.length; i++) {
            Kind end = running == Kind.TRAIL ? Kind.TRAIL_END :
                    running == Kind.BEAM_HOLD ? Kind.BEAM_END : Kind.FIELD_END;
            send(end, i, 1, (i - 3) * 2.3f, 105, 6, 0, 0, 0, .36f);
        }
        running = null;
    }

    private static void volley(Kind kind) {
        for (int i = 0; i < ELEMENTS.length; i++) {
            float x = (i - 3) * 2.3f;
            if (kind == Kind.BEAM) send(kind, i, Vfx.RayEnd.BLOCK.ordinal(), x - .9f, 105, 6, x + .9f, 100.1f, 6, .3f);
            else send(kind, i, kind == Kind.BURST ? i + 1 : 0, x, 102.3f, 6, 0, 0, -1, .42f);
        }
    }

    @Override public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE).runCommand("time set noon").runCommand("weather clear")
                .clearArea(new BlockPos(0, 106, 5), 15)
                .fill(new BlockPos(-15, 99, -10), new BlockPos(15, 99, 20), Blocks.DEEPSLATE_TILES.defaultBlockState())
                .fill(new BlockPos(-15, 100, 10), new BlockPos(15, 110, 10), Blocks.STONE_BRICKS.defaultBlockState())
                .teleportPlayer(0, 100, -2, 0, -6).ticks(7)
                .step("stow hand", ctx -> {
                    gui = Minecraft.getInstance().options.hideGui;
                    view = Minecraft.getInstance().options.getCameraType();
                    Minecraft.getInstance().options.hideGui = true;
                    start(Kind.BEAM_HOLD);
                }).ticks(12).screenshot("light_day")
                .runCommand("time set midnight").ticks(10).screenshot("light_night")
                .fill(new BlockPos(-1, 100, 4), new BlockPos(0, 106, 4), Blocks.SMOOTH_STONE.defaultBlockState())
                .ticks(5).screenshot("light_depth")
                .fill(new BlockPos(-1, 100, 4), new BlockPos(0, 106, 4), Blocks.AIR.defaultBlockState())
                .step("stop and check wakes", ctx -> stop()).ticks(6)
                .check("no live beams", ctx -> LogosFx.drawnBeamLengths().isEmpty()).screenshot("light_echo")
                .step("launch", ctx -> { LogosFx.clearRays(); start(Kind.TRAIL); })
                .ticks(20).screenshot("light_flight")
                .step("end flights", ctx -> stop()).ticks(18)
                .step("rays", ctx -> volley(Kind.BEAM)).ticks(2).screenshot("light_rays")
                .step("contact", ctx -> { LogosFx.clearRays(); volley(Kind.PROJECTILE_IMPACT); })
                .ticks(3).screenshot("light_impacts").ticks(24)
                .step("effects", ctx -> volley(Kind.BURST)).ticks(4).screenshot("light_effects").ticks(28)
                .fill(new BlockPos(-1, 104, -2), new BlockPos(0, 104, -1), Blocks.DEEPSLATE_TILES.defaultBlockState())
                .teleportPlayer(0, 105, -1, 0, 42)
                .step("fields", ctx -> start(Kind.FIELD_HOLD)).ticks(22)
                .step("pulse", ctx -> volley(Kind.FIELD_PULSE)).ticks(5).screenshot("light_fields")
                .step("close", ctx -> stop()).ticks(38)
                .check("fields have faded", ctx -> FieldVisuals.all().isEmpty())
                .screenshot("light_clear")
                .teleportPlayer(.5, 100, 3, 0, 7)
                .fill(new BlockPos(-1, 104, -2), new BlockPos(0, 104, -1), Blocks.AIR.defaultBlockState())
                .server("hold a wand", sc -> sc.player().setItemInHand(InteractionHand.MAIN_HAND,
                        new ItemStack(LogosMod.MASTER_WAND.get())))
                .step("charge", ctx -> {
                    ChargeTour.camera(CameraType.THIRD_PERSON_FRONT);
                    ChargePreview.release(ChargeTour.player(), Element.ARCANE, 3, 34, 24);
                });
        ChargeTour.shot(ChargeTour.at(s, 26), "light_gather");
        ChargeTour.shot(ChargeTour.at(s, 40), "light_held");
        s.step("cast point", ctx -> {
            ChargeTour.camera(CameraType.FIRST_PERSON);
            Minecraft.getInstance().options.hideGui = false;
        }).ticks(4);
        ChargeTour.shot(s, "light_tip");
        ChargeTour.shot(ChargeTour.at(s, 61), "light_release");
        // Match ChargeTour's allowance for the last falling fragments in classic mode.
        ChargeTour.at(s, 34 + 24 + 50).check("charge ended", ctx -> !ChargePreview.busy() && ChargeVisuals.count() == 0);
        s.teardown("restore", ctx -> {
            running = null;
            ClientCharges.freeze(false);
            ChargePreview.abandon();
            if (view != null) ChargeTour.camera(view);
            Minecraft.getInstance().options.hideGui = gui;
            LogosFx.clearRays();
        });
    }
}
