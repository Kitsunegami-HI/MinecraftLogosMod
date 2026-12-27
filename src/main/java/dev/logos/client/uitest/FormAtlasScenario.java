package dev.logos.client.uitest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.client.FieldVisuals;
import dev.logos.client.LogosFx;
import dev.logos.client.SurfaceAuras;
import dev.logos.client.VeinVisuals;
import dev.logos.lang.Element;
import dev.logos.runtime.Casting;
import dev.logos.runtime.ConstructEntity;
import dev.logos.runtime.FreeManaEntity;
import dev.logos.runtime.SpellInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Cast every form from actual compiled source, in Element order, with a fixed camera and no hand overlay.
 * Each stage gets its own test arena. The current take name also lets a local recorder sample rendered frames. */
public abstract class FormAtlasScenario implements UIScenario {
    private static final AABB STAGE = new AABB(-18,99,-12,18,123,19);
    private static final int[] ALL = {0,1,2,3,4,5,6}, FIRST = {0,1,2,3}, LAST = {4,5,6};
    private static final List<SpellInstance> SPELLS = new ArrayList<>();
    private static final List<ArmorStand> STANDS = new ArrayList<>();
    private static ArmorStand wand;
    private static String take;
    private boolean previous;

    public static String take() { return take; }

    @Override public void configure(ScenarioOptions o) {
        o.tags("logos","vfx","forms").guiScale(2).defaultTimeoutMs(20000).scenarioTimeoutMs(180000);
    }

    @Override public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE).runCommand("time set midnight").runCommand("weather clear")
                .runCommand("difficulty peaceful")
                .clearArea(new BlockPos(0,110,5),18)
                .fill(new BlockPos(-18,100,-12),new BlockPos(18,100,19),Blocks.DEEPSLATE_TILES.defaultBlockState())
                .fill(new BlockPos(-18,101,15),new BlockPos(18,116,15),Blocks.DEEPSLATE_BRICKS.defaultBlockState())
                .teleportPlayer(0,101,-2,0,-6)
                .server("a stationary source", sc -> {
                    wand = stand(sc.level(), new Vec3(-14,101,0),0);
                    wand.setInvisible(true);
                })
                .step("camera",ctx -> {
                    previous = Minecraft.getInstance().options.hideGui;
                    Minecraft.getInstance().options.hideGui = true;
                }).ticks(9);
        stage(s);
        s.server("clear the stage", sc -> { clear(sc.level()); wand.discard(); });
        s.teardown("restore",ctx -> {
            take = null;
            Minecraft.getInstance().options.hideGui = previous;
            LogosFx.clearRays();
            FieldVisuals.clear();
            VeinVisuals.clear();
            SurfaceAuras.clear();
            if (wand!=null) wand.discard();
            STANDS.forEach(ArmorStand::discard);
            STANDS.clear();
            SPELLS.clear();
        });
    }

    abstract void stage(ScenarioBuilder s);

    static ArmorStand stand(ServerLevel level, Vec3 at, float yaw) {
        var actor = EntityType.ARMOR_STAND.create(level,EntitySpawnReason.COMMAND);
        actor.setShowArms(true);
        actor.setNoGravity(true);
        actor.snapTo(at.x,at.y,at.z,yaw,0);
        level.addFreshEntity(actor);
        return actor;
    }

    static void clear(ServerLevel level) {
        for (SpellInstance spell : SPELLS) if (!spell.finished()) spell.terminate(Component.literal("end of take"),false);
        SPELLS.clear();
        STANDS.forEach(ArmorStand::discard);
        STANDS.clear();
        // Only the controlled, otherwise empty test stage.
        for(var mote:level.getEntitiesOfClass(FreeManaEntity.class,STAGE)) mote.discard();
    }

    static void camera(ScenarioBuilder s, int height, double z, float pitch) {
        if(height>101) {
            var block = BlockPos.containing(0,height-1,z);
            s.fill(block.west(),block,Blocks.BARRIER.defaultBlockState());
        }
        s.teleportPlayer(0,height,z,0,pitch).ticks(6);
    }

    private static String effect(Element el) {
        return el==Element.LIFE ? "(heal target 1)" : "(damage target 1 "+el.name().toLowerCase(Locale.ROOT)+")";
    }

    static void cast(ArmorStand caster, Vec3 at, Element el, String form) {
        var spell=Casting.compile("(spell :mana 400 "+form.replace("@",effect(el))+")");
        if(spell.body().getFirst().element != el) throw new AssertionError("element "+el+" in "+form);
        SpellInstance inst=Casting.castAs(caster,spell,400,0,null,at,true);
        if(inst==null || inst.dead) throw new AssertionError("refused "+form);
        SPELLS.add(inst);
    }

    static void row(ServerContext sc, int[] indices, double spacing, double y, double z, String form) {
        for (int i=0;i<indices.length;i++) {
            Vec3 p=new Vec3(((indices.length-1)*.5-i)*spacing,y,z);
            cast(wand,p,Element.values()[indices[i]],form);
        }
    }

    static void start(ScenarioBuilder s,String name) {
        s.step("start "+name,ctx -> take=name).ticks(2);
    }

    static void end(ScenarioBuilder s,String name) {
        s.step("stop "+name,ctx -> take=null)
                .server("release "+name,sc -> clear(sc.level())).ticks(4)
                .step("clear wakes",ctx -> {
                    LogosFx.clearRays();
                    SurfaceAuras.clear();
                    FieldVisuals.clear();
                    VeinVisuals.clear();
                }).ticks(4);
    }

    @LDLRegisterClient(name="logos_atlas_air", group="logos", registry=UIScenario.REGISTRY,
            environment=RegistrationEnvironment.DEV_ONLY)
    public static class Air extends FormAtlasScenario {
        @Override void stage(ScenarioBuilder s) {
            start(s,"flight");
            for (int j=0;j<2;j++) {
                s.server("seven flights",sc -> row(sc,ALL,2.55,101.47,6,"(projectile :from here :dir up :speed 0.16 :size 0.42 :life 2.4 (on-hit @))"))
                        .ticks(14).check("seven trails",ctx -> LogosFx.drawnTrails().size()==7);
                if(j==0) s.screenshot("flight");
                s.ticks(38);
            }
            end(s,"flight");
            start(s,"rays");
            for(int j=0;j<3;j++) {
                s.server("instant strikes",sc -> row(sc,ALL,2.55,106.24,6,"(ray :from here :dir down :range 7 (on-hit @))"))
                        .ticks(1).check("seven instantaneous rays",ctx -> LogosFx.liveRays()>=7);
                if (j==0) s.screenshot("rays");
                s.ticks(24);
            }
            end(s,"rays");
            start(s,"beams");
            s.server("sustained streams",sc -> row(sc,ALL,2.55,101.28,6,"(beam :from here :dir up :range 5 :radius 0.41 :life 3 (on-hit @))"))
                    .ticks(16).check("seven beams",ctx -> LogosFx.drawnBeamLengths().size()==7)
                    .screenshot("beams").ticks(51).ticks(19);
            end(s,"beams");
            start(s,"impact");
            for(int j=0;j<3;j++) {
                s.server("collision", sc -> row(sc,ALL,2.55,105.6,6,"(projectile :from here :dir down :speed 0.32 :size 0.32 :life 2 (on-hit @))"))
                        .ticks(16);
                if(j==0) s.screenshot("impact");
                s.ticks(19);
            }
            end(s,"impact");
        }
    }

    @LDLRegisterClient(name="logos_atlas_ground",group="logos",registry=UIScenario.REGISTRY,
            environment=RegistrationEnvironment.DEV_ONLY)
    public static class Ground extends FormAtlasScenario {
        @Override void stage(ScenarioBuilder s) {
            camera(s,107,-1.2,43);
            start(s,"vein");
            for(int j=0;j<2;j++) {
                s.server("passing",sc -> row(sc,ALL,2.36,102,1.7,"(vein :speed 0.19 :range 9 :height 1.67 :width 1.29 (on-hit @))"))
                        .ticks(18).check("seven passing heads",ctx -> VeinVisuals.all().size()==7);
                if(j==0) s.screenshot("vein");
                s.ticks(40);
            }
            end(s,"vein");
            start(s,"linger");
            s.server("lingering",sc -> row(sc,ALL,2.38,102,2.4,"(vein :speed 0.19 :range 7 :height 1.66 :width 1.24 :linger 2.4 (on-hit @))"))
                    .ticks(32).check("seven growing paths",ctx -> VeinVisuals.all().size()==7)
                    .screenshot("linger").ticks(59);
            end(s,"linger");
            camera(s,108,2.7,69);
            for (int[] indices : List.of(FIRST,LAST)) {
                String name=indices==FIRST ? "field1":"field2";
                start(s,name);
                s.server("pulsing "+name,sc -> row(sc,indices,4.72,102,6,"(field :at here :radius 2.25 :life 3.6 :every 0.95 (on-enter @))"))
                        .ticks(26).check("fields open",ctx -> FieldVisuals.all().size()==indices.length)
                        .screenshot(name).ticks(48).ticks(20);
                end(s,name);
            }
        }
    }

    @LDLRegisterClient(name="logos_atlas_construct",group="logos",registry=UIScenario.REGISTRY,
            environment=RegistrationEnvironment.DEV_ONLY)
    public static class Shields extends FormAtlasScenario {
        @Override void stage(ScenarioBuilder s) {
            for(String geometry : List.of("box :width 1.49 :height 2 :depth 1.22","wall :width 2.03 :height 3.2",
                    "plane :width 1.77 :depth 2.68","dome :radius 1.1","disk :radius 1.03","disk :radius 1.03 :sigil")) {
                String name=geometry.contains("sigil") ? "sigil" : geometry.split(" ")[0];
                if(name.equals("plane")) camera(s,109,2.6,65);
                else if(name.equals("dome")) camera(s,104,-3.65,22);
                else camera(s,103,-2.7,10);
                start(s,name);
                s.server("form "+name,sc -> row(sc,ALL,2.59,name.equals("dome")?101.11:103.04,6,
                        "(construct :shape "+geometry+" :at here :life 3.8 (on-block @))"))
                        .ticks(15).check("seven "+name,ctx -> ConstructEntity.near(Minecraft.getInstance().level,STAGE).size()==7)
                        .screenshot(name).ticks(29);
                end(s,name);
            }
        }
    }

    @LDLRegisterClient(name="logos_atlas_fan",group="logos",registry=UIScenario.REGISTRY,
            environment=RegistrationEnvironment.DEV_ONLY)
    public static class Fans extends FormAtlasScenario {
        @Override void stage(ScenarioBuilder s) {
            camera(s,106,4.37,76);
            for(int[] indices:List.of(FIRST,LAST)) {
                String name=indices==FIRST?"split1":"split2";
                start(s,name);
                for(int j=0;j<3;j++) {
                    s.server("fans",sc -> row(sc,indices,3.34,101.9,4.91,
                            "(split 5 :spread 114 (delay 0.35 (projectile :dir aim :from here :size 0.16 :speed 0.12 :life 0.65 (on-hit @))))"))
                            .ticks(3);
                    if(j==0) s.screenshot(name);
                    s.ticks(6).check("five per fan",ctx -> LogosFx.drawnTrails().size()==indices.length*5).ticks(18);
                }
                end(s,name);
            }
        }
    }

    @LDLRegisterClient(name="logos_atlas_wrap",group="logos",registry=UIScenario.REGISTRY,
            environment=RegistrationEnvironment.DEV_ONLY)
    public static class Hands extends FormAtlasScenario {
        @Override void stage(ScenarioBuilder s) {
            s.runCommand("time set 12800");
            camera(s,101,2.49,10);
            for(int[] indices:List.of(FIRST,LAST)) {
                String name=indices==FIRST?"wrap1":"wrap2";
                s.server("swords",sc -> {
                    for(int i=0;i<indices.length;i++) {
                        Vec3 p=new Vec3(.41+((indices.length-1)*.5-i)*1.57,101.33,5.8);
                        ArmorStand holder=stand(sc.level(),p,90);
                        holder.setRightArmPose(new net.minecraft.core.Rotations(-32,0,0));
                        STANDS.add(holder);
                        holder.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.IRON_SWORD));
                        cast(holder,p,Element.values()[indices[i]],"(imbue :life 12 (on-hit @))");
                    }
                }).waitUntil("all wraps",ctx -> SurfaceAuras.emitters()>=indices.length)
                        .ticks(24);
                start(s,name);
                s.ticks(24).screenshot(name).ticks(41);
                s.step("cut",ctx -> take=null)
                        .server("fists",sc -> STANDS.forEach(actor -> {
                            actor.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
                            actor.setRightArmPose(new net.minecraft.core.Rotations(-53,0,0));
                        }))
                        .ticks(10);
                start(s,name+"fist");
                s.ticks(16).screenshot(name+"fist").ticks(29);
                end(s,name);
            }
        }
    }

    @LDLRegisterClient(name="logos_atlas_detail",group="logos",registry=UIScenario.REGISTRY,
            environment=RegistrationEnvironment.DEV_ONLY)
    public static class Detail extends FormAtlasScenario {
        @Override void stage(ScenarioBuilder s) {
            camera(s,103,0,25);
            s.server("face east along the stage",sc -> wand.snapTo(-14,101,0,90,0));
            for (Element el : List.of(Element.PHYSICAL,Element.FROST,Element.LIFE)) {
                String name="detail_"+el.name().toLowerCase(Locale.ROOT);
                start(s,name);
                s.server("surface front",sc -> cast(wand,new Vec3(5,102,4.72),el,
                        "(vein :speed 0.21 :range 10 :height 1.95 :width 1.34 (on-hit @))"))
                        .ticks(20).screenshot(name+"_pass").ticks(34)
                        .server("rooted path",sc -> cast(wand,new Vec3(5,102,4.72),el,
                                "(vein :speed 0.22 :range 10 :height 1.91 :width 1.55 :linger 2.8 (on-hit @))"))
                        .ticks(42).screenshot(name+"_garden").ticks(58);
                end(s,name);
            }
        }
    }
}
