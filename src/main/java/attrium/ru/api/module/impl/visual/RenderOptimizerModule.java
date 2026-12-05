package attrium.ru.api.module.impl.visual;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.NumberSetting;

/**
 * Configurable Frame-Pacing & Smart Particle/Entity Culling (Minecraft 1.21.11).
 *
 * Syncs all settings into volatile static primitives so ParticleCullingMixin and
 * EntityCullingMixin execute with zero allocations and zero lookups per call.
 */
public class RenderOptimizerModule extends Module {
    private static volatile RenderOptimizerModule instance;

    // Fast-path volatile primitives read directly by mixins
    public static volatile boolean particleCullingActive = true;
    public static volatile double particleDistSq = 24.0D * 24.0D;
    public static volatile boolean capCombatParticlesActive = true;
    public static volatile int maxCombatParticlesPerTick = 14;

    public static volatile boolean entityCullingActive = true;
    public static volatile double itemDistSq = 24.0D * 24.0D;
    public static volatile double armorStandDistSq = 16.0D * 16.0D;
    public static volatile double mobDistSq = 48.0D * 48.0D;

    private static long lastSyncMs = 0L;
    private static long lastParticleTick = -1L;
    private static int combatParticlesThisTick = 0;

    private final BooleanSetting particleCulling = register(new BooleanSetting(
            "Particle Culling",
            "Culls distant particles beyond Particle Distance.",
            true
    ));

    private final NumberSetting particleDistance = register(new NumberSetting(
            "Particle Distance",
            "Max render distance in blocks for newly spawned particles.",
            24.0D, 8.0D, 48.0D, 2.0D
    ));

    private final BooleanSetting capCombatParticles = register(new BooleanSetting(
            "Cap Combat Particles",
            "Caps crit, enchanted hit, sweep, and potion particles per tick in dense fights.",
            true
    ));

    private final NumberSetting maxCombatPerTick = register(new NumberSetting(
            "Max Combat / Tick",
            "Maximum combat particles spawned per tick before throttling.",
            14.0D, 4.0D, 40.0D, 2.0D
    ));

    private final BooleanSetting entityCulling = register(new BooleanSetting(
            "Entity Culling",
            "Skips rendering distant items, armor stands, and non-player mobs.",
            true
    ));

    private final NumberSetting itemDistance = register(new NumberSetting(
            "Item Distance",
            "Max render distance in blocks for dropped ground items.",
            24.0D, 8.0D, 48.0D, 2.0D
    ));

    private final NumberSetting armorStandDistance = register(new NumberSetting(
            "ArmorStand Distance",
            "Max render distance in blocks for armor stands.",
            16.0D, 6.0D, 32.0D, 2.0D
    ));

    private final NumberSetting mobDistance = register(new NumberSetting(
            "Mob Distance",
            "Max render distance in blocks for distant non-player mobs.",
            48.0D, 16.0D, 64.0D, 4.0D
    ));

    public RenderOptimizerModule() {
        super("RenderOptimizer", "Configurable particle throttling and entity distance culling for flat frame times.", ModuleCategory.VISUAL);
        instance = this;
        if (!this.isEnabled()) {
            this.setEnabled(true);
        }
        syncStaticCache();
    }

    public static RenderOptimizerModule getInstance() {
        return instance;
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        syncStaticCache();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        particleCullingActive = false;
        capCombatParticlesActive = false;
        entityCullingActive = false;
    }

    public static void syncIfDue() {
        long now = System.currentTimeMillis();
        if (now - lastSyncMs < 200L) {
            return;
        }
        lastSyncMs = now;
        RenderOptimizerModule mod = instance;
        if (mod != null) {
            mod.syncStaticCache();
        }
    }

    public void syncStaticCache() {
        boolean on = this.isEnabled();
        particleCullingActive = on && particleCulling.getValue();
        double pd = particleDistance.getValue();
        particleDistSq = pd * pd;

        capCombatParticlesActive = on && capCombatParticles.getValue();
        maxCombatParticlesPerTick = Math.max(1, maxCombatPerTick.getValue().intValue());

        entityCullingActive = on && entityCulling.getValue();
        double id = itemDistance.getValue();
        double ad = armorStandDistance.getValue();
        double md = mobDistance.getValue();
        itemDistSq = id * id;
        armorStandDistSq = ad * ad;
        mobDistSq = md * md;
    }

    public static boolean shouldThrottleParticle(ParticleOptions options, long gameTick) {
        if (!capCombatParticlesActive || options == null) {
            return false;
        }
        Object type = options.getType();
        if (type != ParticleTypes.CRIT
                && type != ParticleTypes.ENCHANTED_HIT
                && type != ParticleTypes.SWEEP_ATTACK
                && type != ParticleTypes.ENTITY_EFFECT) {
            return false;
        }
        if (gameTick != lastParticleTick) {
            lastParticleTick = gameTick;
            combatParticlesThisTick = 0;
        }
        combatParticlesThisTick++;
        return combatParticlesThisTick > maxCombatParticlesPerTick;
    }
}
