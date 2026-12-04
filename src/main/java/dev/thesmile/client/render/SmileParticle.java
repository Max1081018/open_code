package dev.thesmile.client.render;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleFactory;
import net.minecraft.client.particle.ParticleTextureSheet;
import net.minecraft.client.particle.SpriteBillboardParticle;
import net.minecraft.client.particle.SpriteProvider;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.SimpleParticleType;
import net.minecraft.util.math.MathHelper;

/**
 * The three particles of the mod, one class.
 * <ul>
 *   <li>WISP: pale threads that rise from White Smile and fade, never quite still.</li>
 *   <li>ASH: black flakes that drift down off Black Smile when it moves.</li>
 *   <li>GLYPH: marks that turn slowly above an altar while a ritual runs.</li>
 * </ul>
 */
public class SmileParticle extends SpriteBillboardParticle {
    public enum Kind {
        WISP, ASH, GLYPH
    }

    private final Kind kind;
    private final SpriteProvider sprites;
    private final float baseAlpha;
    private final float spin;

    protected SmileParticle(ClientWorld world, double x, double y, double z, double vx, double vy, double vz,
                            Kind kind, SpriteProvider sprites) {
        super(world, x, y, z, vx, vy, vz);
        this.kind = kind;
        this.sprites = sprites;
        this.collidesWithWorld = false;
        this.velocityMultiplier = 0.94f;
        switch (kind) {
            case WISP -> {
                this.maxAge = 30 + this.random.nextInt(30);
                this.velocityX = vx * 0.3 + (this.random.nextDouble() - 0.5) * 0.01;
                this.velocityY = 0.012 + this.random.nextDouble() * 0.015;
                this.velocityZ = vz * 0.3 + (this.random.nextDouble() - 0.5) * 0.01;
                this.scale = 0.06f + this.random.nextFloat() * 0.05f;
                this.baseAlpha = 0.55f;
                this.gravityStrength = -0.002f;
            }
            case ASH -> {
                this.maxAge = 40 + this.random.nextInt(40);
                this.velocityX = (this.random.nextDouble() - 0.5) * 0.02;
                this.velocityY = -0.01 - this.random.nextDouble() * 0.01;
                this.velocityZ = (this.random.nextDouble() - 0.5) * 0.02;
                this.scale = 0.035f + this.random.nextFloat() * 0.04f;
                this.baseAlpha = 0.9f;
                this.gravityStrength = 0.004f;
            }
            default -> {
                this.maxAge = 40 + this.random.nextInt(20);
                this.velocityX = vx;
                this.velocityY = 0.02 + Math.abs(vy) * 0.5;
                this.velocityZ = vz;
                this.scale = 0.1f + this.random.nextFloat() * 0.06f;
                this.baseAlpha = 0.85f;
                this.gravityStrength = -0.001f;
            }
        }
        this.spin = (this.random.nextFloat() - 0.5f) * (kind == Kind.GLYPH ? 0.12f : 0.05f);
        this.angle = this.random.nextFloat() * MathHelper.TAU;
        this.prevAngle = this.angle;
        this.alpha = 0.0f;
        this.setSpriteForAge(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.dead) {
            return;
        }
        this.setSpriteForAge(this.sprites);
        this.prevAngle = this.angle;
        this.angle += this.spin;
        float life = (float) this.age / this.maxAge;
        float fadeIn = MathHelper.clamp(life / 0.15f, 0.0f, 1.0f);
        float fadeOut = MathHelper.clamp((1.0f - life) / 0.4f, 0.0f, 1.0f);
        this.alpha = this.baseAlpha * Math.min(fadeIn, fadeOut);
        if (this.kind == Kind.WISP) {
            this.velocityX += MathHelper.sin(this.age * 0.3f) * 0.0015;
            this.velocityZ += MathHelper.cos(this.age * 0.27f) * 0.0015;
        }
    }

    @Override
    public ParticleTextureSheet getType() {
        return ParticleTextureSheet.PARTICLE_SHEET_TRANSLUCENT;
    }

    @Override
    protected int getBrightness(float tint) {
        // Wisps and glyphs carry their own light; ash takes the world's.
        return this.kind == Kind.ASH ? super.getBrightness(tint) : 0xF000F0;
    }

    public record Factory(SpriteProvider sprites, Kind kind) implements ParticleFactory<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientWorld world, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new SmileParticle(world, x, y, z, vx, vy, vz, this.kind, this.sprites);
        }
    }
}
