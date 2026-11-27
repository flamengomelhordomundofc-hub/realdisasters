package com.realdisasters.entity;

import com.realdisasters.RealDisastersMod.DisasterType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

import java.util.List;

public class DisasterEntity extends Entity {
    private static final EntityDataAccessor<Integer> DATA_TYPE =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_AGE =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_MAX_AGE =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_DIR_X =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_DIR_Z =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_PHASE =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_IMPACT_TICK =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_FLASH =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_TARGET_X =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_TARGET_Y =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_TARGET_Z =
            SynchedEntityData.defineId(DisasterEntity.class, EntityDataSerializers.FLOAT);

    private int craterRingStep = 0;

    public DisasterEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.noCulling = true;
    }

    public void configure(DisasterType type, double tx, double ty, double tz, float dirX, float dirZ) {
        this.entityData.set(DATA_TYPE, type.ordinal());
        this.entityData.set(DATA_AGE, 0);
        this.entityData.set(DATA_MAX_AGE, type.getDefaultDuration());
        this.entityData.set(DATA_DIR_X, dirX);
        this.entityData.set(DATA_DIR_Z, dirZ);
        this.entityData.set(DATA_PHASE, 0);
        this.entityData.set(DATA_IMPACT_TICK, -1);
        this.entityData.set(DATA_FLASH, 0.0F);
        this.entityData.set(DATA_TARGET_X, (float) tx);
        this.entityData.set(DATA_TARGET_Y, (float) ty);
        this.entityData.set(DATA_TARGET_Z, (float) tz);

        if (type == DisasterType.METEOR) {
            // Nasce alto na atmosfera vindo em angulo diagonal direto para o alvo!
            double startX = tx - dirX * 92.0D;
            double startY = ty + 132.0D;
            double startZ = tz - dirZ * 92.0D;
            this.setPos(startX, startY, startZ);
            Vec3 delta = new Vec3(tx - startX, ty - startY, tz - startZ).normalize().scale(2.15D);
            this.setDeltaMovement(delta);
        } else {
            this.setPos(tx, ty, tz);
            this.setDeltaMovement(Vec3.ZERO);
        }
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_TYPE, 0);
        this.entityData.define(DATA_AGE, 0);
        this.entityData.define(DATA_MAX_AGE, 600);
        this.entityData.define(DATA_DIR_X, 0.0F);
        this.entityData.define(DATA_DIR_Z, 1.0F);
        this.entityData.define(DATA_PHASE, 0);
        this.entityData.define(DATA_IMPACT_TICK, -1);
        this.entityData.define(DATA_FLASH, 0.0F);
        this.entityData.define(DATA_TARGET_X, 0.0F);
        this.entityData.define(DATA_TARGET_Y, 64.0F);
        this.entityData.define(DATA_TARGET_Z, 0.0F);
    }

    public DisasterType getDisasterType() {
        return DisasterType.byId(this.entityData.get(DATA_TYPE));
    }

    public int getAge() {
        return this.entityData.get(DATA_AGE);
    }

    public int getMaxAge() {
        return this.entityData.get(DATA_MAX_AGE);
    }

    public float getDirX() {
        return this.entityData.get(DATA_DIR_X);
    }

    public float getDirZ() {
        return this.entityData.get(DATA_DIR_Z);
    }

    public int getPhase() {
        return this.entityData.get(DATA_PHASE);
    }

    public int getImpactTick() {
        return this.entityData.get(DATA_IMPACT_TICK);
    }

    public float getFlash() {
        return this.entityData.get(DATA_FLASH);
    }

    public Vec3 getTargetPos() {
        return new Vec3(
                this.entityData.get(DATA_TARGET_X),
                this.entityData.get(DATA_TARGET_Y),
                this.entityData.get(DATA_TARGET_Z)
        );
    }

    @Override
    public void tick() {
        super.tick();
        this.xo = this.getX();
        this.yo = this.getY();
        this.zo = this.getZ();

        int age = getAge();
        int maxAge = getMaxAge();

        if (!this.level().isClientSide) {
            this.entityData.set(DATA_AGE, age + 1);
            float fl = getFlash();
            if (fl > 0.01F) {
                this.entityData.set(DATA_FLASH, fl * 0.84F);
            } else if (fl > 0.0F) {
                this.entityData.set(DATA_FLASH, 0.0F);
            }
            if (age >= maxAge) {
                this.discard();
                return;
            }
        }

        switch (getDisasterType()) {
            case TORNADO -> tickTornado(age, maxAge);
            case METEOR -> tickMeteor(age, maxAge);
            case TSUNAMI -> tickTsunami(age, maxAge);
            case EARTHQUAKE -> tickEarthquake(age, maxAge);
            case VOLCANO -> tickVolcano(age, maxAge);
            default -> {
                if (!this.level().isClientSide) this.discard();
            }
        }
    }

    // =========================================================================
    // 1. TORNADO EF5 — SUPERCELULA + VORTICE DE RANKINE REALISTA
    // =========================================================================
    private void tickTornado(int age, int maxAge) {
        float lifeScale = computeLifeEnvelope(age, maxAge, 85.0F, 90.0F);

        if (!this.level().isClientSide) {
            // Trajetoria organica suave acompanhando o relevo
            float steer = Mth.sin(age * 0.016F + this.getId() * 0.7F) * 0.32F;
            float baseDx = getDirX();
            float baseDz = getDirZ();
            float cos = Mth.cos(steer);
            float sin = Mth.sin(steer);
            double moveX = (baseDx * cos - baseDz * sin) * 0.23D * lifeScale;
            double moveZ = (baseDx * sin + baseDz * cos) * 0.23D * lifeScale;

            double nx = this.getX() + moveX;
            double nz = this.getZ() + moveZ;
            int groundY = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(nx), Mth.floor(nz));
            double ny = Mth.lerp(0.18D, this.getY(), groundY);
            this.setPos(nx, ny, nz);

            // Fisica de Vortice de Rankine em entidades (mobs, itens, blocos voadores, players Survival)
            if (lifeScale > 0.2F) {
                AABB suctionBox = new AABB(
                        nx - 40, ny - 8, nz - 40,
                        nx + 40, ny + 76, nz + 40
                );
                List<Entity> entities = this.level().getEntities(this, suctionBox, e ->
                        !(e instanceof DisasterEntity) && !isProtectedCreativePlayer(e)
                );

                for (Entity e : entities) {
                    double dx = e.getX() - nx;
                    double dz = e.getZ() - nz;
                    double dy = e.getY() - ny;
                    double distHoriz = Math.sqrt(dx * dx + dz * dz);
                    if (distHoriz > 39.0D || distHoriz < 0.05D) continue;

                    double coreR = 7.5D + Math.max(0.0D, dy) * 0.20D;
                    double pullFactor = (1.0D - distHoriz / 39.0D) * lifeScale;

                    // Velocidade tangencial ciclonica (sentido anti-horario)
                    double tx = -dz / distHoriz;
                    double tz = dx / distHoriz;
                    double swirlSpeed = (distHoriz < coreR
                            ? (distHoriz / coreR) * 0.44D
                            : (coreR / distHoriz) * 0.46D) * lifeScale;

                    // Succao radial para dentro perto do solo, ejeccao centrifuga no topo
                    double radialAccel = (dy > 48.0D) ? 0.14D : -0.22D * pullFactor;
                    double rx = (dx / distHoriz) * radialAccel;
                    double rz = (dz / distHoriz) * radialAccel;

                    // Corrente ascendente forte dentro do funil
                    double lift = (distHoriz < coreR * 1.45D)
                            ? (0.14D + 0.17D * (1.0D - Math.min(1.0D, dy / 62.0D))) * lifeScale
                            : 0.02D * pullFactor;

                    Vec3 vel = e.getDeltaMovement();
                    double nvx = Mth.clamp(vel.x * 0.72D + tx * swirlSpeed + rx, -1.8D, 1.8D);
                    double nvy = Mth.clamp(vel.y * 0.78D + lift, -0.9D, 1.25D);
                    double nvz = Mth.clamp(vel.z * 0.72D + tz * swirlSpeed + rz, -1.8D, 1.8D);
                    e.setDeltaMovement(nvx, nvy, nvz);
                    e.hurtMarked = true;
                    e.fallDistance = Math.max(0.0F, e.fallDistance - 0.8F);

                    if (e instanceof FallingBlockEntity fb) {
                        fb.time = Math.min(fb.time, 5); // Mantem bloco girando no ar!
                    }
                    if (e instanceof LivingEntity living && distHoriz < 6.0D && age % 18 == 0) {
                        living.hurt(this.level().damageSources().generic(), 2.5F);
                    }
                }

                // Arrancar blocos reais (otimizado com limite de FallingBlocks para 0 lag!)
                if (age % 2 == 0) {
                    int existingDebris = this.level().getEntitiesOfClass(
                            FallingBlockEntity.class,
                            new AABB(nx - 32, ny - 6, nz - 32, nx + 32, ny + 70, nz + 32)
                    ).size();

                    int budget = Math.max(0, 42 - existingDebris);
                    int picks = Math.min(budget, 8);
                    for (int i = 0; i < picks; i++) {
                        double angle = this.random.nextDouble() * Math.PI * 2.0D;
                        double r = 2.0D + this.random.nextDouble() * 12.5D * lifeScale;
                        int bx = Mth.floor(nx + Math.cos(angle) * r);
                        int bz = Mth.floor(nz + Math.sin(angle) * r);
                        int by = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz) - 1;
                        BlockPos pos = new BlockPos(bx, by, bz);
                        BlockState state = this.level().getBlockState(pos);

                        if (canTornadoRip(state, pos)) {
                            if (state.is(BlockTags.LEAVES) || state.canBeReplaced() || state.is(BlockTags.FLOWERS)) {
                                this.level().setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                            } else {
                                FallingBlockEntity fb = FallingBlockEntity.fall(this.level(), pos, state);
                                if (fb != null) {
                                    fb.dropItem = false;
                                    fb.time = 1;
                                    double tx = -Math.sin(angle);
                                    double tz = Math.cos(angle);
                                    fb.setDeltaMovement(tx * 0.65D, 0.55D + this.random.nextDouble() * 0.45D, tz * 0.65D);
                                }
                            }
                        }
                    }
                }
            }

            // Relampagos na nuvem supercelula
            if (age % 55 == 20 && this.random.nextFloat() < 0.68F && this.level() instanceof ServerLevel sl) {
                this.entityData.set(DATA_FLASH, 1.0F);
                sl.playSound(null, nx, ny + 40, nz, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 4.5F, 0.72F + this.random.nextFloat() * 0.25F);
                if (this.random.nextFloat() < 0.55F) {
                    double la = this.random.nextDouble() * Math.PI * 2.0D;
                    double lr = 18.0D + this.random.nextDouble() * 34.0D;
                    double lx = nx + Math.cos(la) * lr;
                    double lz = nz + Math.sin(la) * lr;
                    int ly = sl.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(lx), Mth.floor(lz));
                    LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(sl);
                    if (bolt != null) {
                        bolt.moveTo(lx, ly, lz);
                        sl.addFreshEntity(bolt);
                    }
                }
            }

            // Som continuo de vento extremo / rugido do tornado
            if (age % 12 == 0) {
                this.level().playSound(null, nx, ny + 8, nz, SoundEvents.ELYTRA_FLYING, SoundSource.WEATHER, 2.8F * lifeScale, 0.52F + this.random.nextFloat() * 0.15F);
            }
            if (age % 28 == 0) {
                this.level().playSound(null, nx, ny + 18, nz, SoundEvents.WEATHER_RAIN_ABOVE, SoundSource.WEATHER, 3.2F * lifeScale, 0.55F);
            }
        } else {
            // Particulas no cliente: detritos e poeira girando na base + nuvem de condensacao
            for (int i = 0; i < 6; i++) {
                double a = (age * 0.35D) + i * 1.05D + this.random.nextDouble() * 0.5D;
                double r = (4.0D + this.random.nextDouble() * 14.0D) * lifeScale;
                double px = this.getX() + Math.cos(a) * r;
                double pz = this.getZ() + Math.sin(a) * r;
                double py = this.getY() + this.random.nextDouble() * 5.0D;
                double vx = -Math.sin(a) * 0.45D;
                double vz = Math.cos(a) * 0.45D;
                this.level().addAlwaysVisibleParticle(
                        i % 2 == 0 ? ParticleTypes.CAMPFIRE_COSY_SMOKE : ParticleTypes.POOF,
                        true, px, py, pz, vx, 0.16D + this.random.nextDouble() * 0.18D, vz
                );
            }
        }
    }

    private boolean canTornadoRip(BlockState state, BlockPos pos) {
        if (state.isAir() || !state.getFluidState().isEmpty()) return false;
        if (state.is(Blocks.BEDROCK) || state.is(Blocks.OBSIDIAN) || state.is(Blocks.CRYING_OBSIDIAN)) return false;
        if (this.level().getBlockEntity(pos) != null) return false;
        float speed = state.getDestroySpeed(this.level(), pos);
        return speed >= 0.0F && speed <= 5.5F;
    }

    // =========================================================================
    // 2. METEORO 3D REALISTA — REENTRADA ATMOSFERICA + CRATERA + ONDA DE CHOQUE
    // =========================================================================
    private void tickMeteor(int age, int maxAge) {
        int phase = getPhase();

        if (phase == 0) {
            // Descendo rasgando a atmosfera!
            Vec3 vel = this.getDeltaMovement();
            if (vel.lengthSqr() < 0.01D) {
                Vec3 tgt = getTargetPos();
                vel = tgt.subtract(this.position()).normalize().scale(2.15D);
                this.setDeltaMovement(vel);
            }

            double nx = this.getX() + vel.x;
            double ny = this.getY() + vel.y;
            double nz = this.getZ() + vel.z;
            this.setPos(nx, ny, nz);

            if (!this.level().isClientSide) {
                // Brilho atmosferico crescente durante a reentrada
                Vec3 tgt = getTargetPos();
                double distToTarget = this.position().distanceTo(tgt);
                if (distToTarget < 65.0D) {
                    this.entityData.set(DATA_FLASH, Mth.clamp((float) (1.0D - distToTarget / 65.0D) * 0.55F, 0.0F, 0.55F));
                }

                if (age % 6 == 0) {
                    this.level().playSound(null, nx, ny, nz, SoundEvents.BLAZE_SHOOT, SoundSource.WEATHER, 4.5F, 0.45F);
                    this.level().playSound(null, nx, ny, nz, SoundEvents.ELYTRA_FLYING, SoundSource.WEATHER, 4.0F, 0.48F);
                }

                // Verifica impacto com terreno solido
                BlockPos checkPos = BlockPos.containing(nx, ny - 2.0D, nz);
                BlockState hitState = this.level().getBlockState(checkPos);
                boolean hitGround = (!hitState.isAir() && hitState.getFluidState().isEmpty())
                        || ny <= tgt.y + 1.5D
                        || ny <= this.level().getMinBuildHeight() + 6;

                if (hitGround) {
                    triggerMeteorImpact(nx, ny, nz, age);
                }
            } else {
                // Rastro incandescente visivel de longa distancia (tipo Chelyabinsk!)
                Vec3 back = vel.normalize().scale(-1.0D);
                for (int i = 0; i < 8; i++) {
                    double off = i * 0.75D;
                    double spread = 1.6D + i * 0.32D;
                    double px = nx + back.x * off + (this.random.nextDouble() - 0.5D) * spread;
                    double py = ny + back.y * off + (this.random.nextDouble() - 0.5D) * spread;
                    double pz = nz + back.z * off + (this.random.nextDouble() - 0.5D) * spread;
                    this.level().addAlwaysVisibleParticle(
                            i < 3 ? ParticleTypes.FLAME : ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                            true, px, py, pz,
                            (this.random.nextDouble() - 0.5D) * 0.15D,
                            0.04D + this.random.nextDouble() * 0.06D,
                            (this.random.nextDouble() - 0.5D) * 0.15D
                    );
                }
                this.level().addAlwaysVisibleParticle(ParticleTypes.LAVA, true, nx, ny, nz, 0, 0, 0);
            }
        } else {
            // FASE 1: Pos-impacto — escavacao progressiva da cratera sem lag + cogumelo de fumaca
            int sinceImpact = age - getImpactTick();
            if (!this.level().isClientSide) {
                if (craterRingStep <= 18) {
                    carveCraterSlice(craterRingStep);
                    caraterRimAndScortch(craterRingStep);
                    craterRingStep++;
                }
                if (sinceImpact > 130) {
                    this.discard();
                }
            } else {
                if (sinceImpact < 85) {
                    double spread = 4.0D + sinceImpact * 0.25D;
                    for (int i = 0; i < 6; i++) {
                        double a = this.random.nextDouble() * Math.PI * 2.0D;
                        double r = this.random.nextDouble() * spread * 0.6D;
                        this.level().addAlwaysVisibleParticle(
                                i % 3 == 0 ? ParticleTypes.FLAME : ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                                true,
                                this.getX() + Math.cos(a) * r,
                                this.getY() + 1.5D + sinceImpact * 0.35D,
                                this.getZ() + Math.sin(a) * r,
                                (this.random.nextDouble() - 0.5D) * 0.14D,
                                0.22D + this.random.nextDouble() * 0.15D,
                                (this.random.nextDouble() - 0.5D) * 0.14D
                        );
                    }
                }
            }
        }
    }

    private void triggerMeteorImpact(double ix, double iy, double iz, int age) {
        this.entityData.set(DATA_PHASE, 1);
        this.entityData.set(DATA_IMPACT_TICK, age);
        this.entityData.set(DATA_FLASH, 1.0F);
        this.setDeltaMovement(Vec3.ZERO);
        this.craterRingStep = 0;

        // Som estratosferico em camadas (explosao + trovao + sub-grave sismico)
        this.level().playSound(null, ix, iy, iz, SoundEvents.GENERIC_EXPLODE, SoundSource.WEATHER, 8.0F, 0.42F);
        this.level().playSound(null, ix, iy, iz, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 8.0F, 0.55F);
        this.level().playSound(null, ix, iy, iz, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.WEATHER, 5.5F, 0.40F);

        if (this.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, ix, iy + 2.0D, iz, 12, 6.0D, 3.0D, 6.0D, 0.1D);
        }

        // Onda de choque real empurrando todas as entidades num raio de 54 blocos
        AABB blastBox = new AABB(ix - 54, iy - 24, iz - 54, ix + 54, iy + 40, iz + 54);
        List<Entity> affected = this.level().getEntities(this, blastBox, e ->
                !(e instanceof DisasterEntity) && !isProtectedCreativePlayer(e)
        );
        for (Entity e : affected) {
            double dx = e.getX() - ix;
            double dy = (e.getY() + 1.0D) - iy;
            double dz = e.getZ() - iz;
            double dist = Math.max(2.0D, Math.sqrt(dx * dx + dy * dy + dz * dz));
            if (dist > 54.0D) continue;
            double power = (1.0D - dist / 54.0D);
            double impulse = power * power * 3.1D;
            e.setDeltaMovement(
                    e.getDeltaMovement().add(
                            (dx / dist) * impulse,
                            0.45D + power * 1.45D,
                            (dz / dist) * impulse
                    )
            );
            e.hurtMarked = true;
            if (dist < 26.0D) {
                e.setSecondsOnFire(8);
                if (e instanceof LivingEntity living) {
                    living.hurt(this.level().damageSources().explosion(this, this), (float) (power * 28.0D));
                }
            }
        }

        // Ejecta: 26 blocos incandescentes voando em arcos parabolicos!
        BlockState[] ejectaStates = {
                Blocks.MAGMA_BLOCK.defaultBlockState(),
                Blocks.BASALT.defaultBlockState(),
                Blocks.BLACKSTONE.defaultBlockState(),
                Blocks.COBBLESTONE.defaultBlockState()
        };
        for (int i = 0; i < 26; i++) {
            double a = this.random.nextDouble() * Math.PI * 2.0D;
            double speed = 0.45D + this.random.nextDouble() * 1.15D;
            BlockPos spawnPos = BlockPos.containing(ix + Math.cos(a) * 2.5D, iy + 2.5D, iz + Math.sin(a) * 2.5D);
            BlockState st = ejectaStates[this.random.nextInt(ejectaStates.length)];
            if (this.level().getBlockState(spawnPos).isAir()) {
                this.level().setBlock(spawnPos, st, 2);
                FallingBlockEntity fb = FallingBlockEntity.fall(this.level(), spawnPos, st);
                if (fb != null) {
                    fb.dropItem = false;
                    fb.time = 1;
                    fb.setDeltaMovement(Math.cos(a) * speed, 0.75D + this.random.nextDouble() * 0.95D, Math.sin(a) * speed);
                }
            }
        }
    }

    private void carveCraterSlice(int r) {
        int maxR = 16;
        if (r > maxR) return;
        int cx = Mth.floor(this.getX());
        int cy = Mth.floor(this.getY());
        int cz = Mth.floor(this.getZ());

        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d < r - 0.6D || d > r + 0.6D || d > maxR) continue;

                double norm = d / (double) maxR;
                int depth = (int) Math.round((1.0D - norm * norm) * 9.5D);
                int topClear = (int) Math.round((1.0D - norm * 0.6D) * 7.0D);

                for (int y = -depth; y <= topClear; y++) {
                    BlockPos p = new BlockPos(cx + x, cy + y, cz + z);
                    BlockState st = this.level().getBlockState(p);
                    if (st.is(Blocks.BEDROCK)) continue;

                    if (y == -depth) {
                        if (d < 4.5D) {
                            this.level().setBlock(p, this.random.nextFloat() < 0.68F
                                    ? Blocks.LAVA.defaultBlockState()
                                    : Blocks.MAGMA_BLOCK.defaultBlockState(), 3);
                        } else if (d < 10.5D) {
                            float f = this.random.nextFloat();
                            BlockState floor = f < 0.35F ? Blocks.MAGMA_BLOCK.defaultBlockState()
                                    : (f < 0.70F ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.BASALT.defaultBlockState());
                            this.level().setBlock(p, floor, 3);
                        } else {
                            this.level().setBlock(p, this.random.nextFloat() < 0.55F
                                    ? Blocks.BASALT.defaultBlockState()
                                    : Blocks.COARSE_DIRT.defaultBlockState(), 3);
                        }
                    } else {
                        if (!st.isAir()) {
                            this.level().setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                        }
                    }
                }
                // Fogo esparso na borda chamuscada
                if (d > 5.0D && this.random.nextFloat() < 0.22F) {
                    BlockPos firePos = new BlockPos(cx + x, cy - depth + 1, cz + z);
                    if (this.level().getBlockState(firePos).isAir()) {
                        this.level().setBlock(firePos, Blocks.FIRE.defaultBlockState(), 3);
                    }
                }
            }
        }
    }

    private void caraterRimAndScortch(int r) {
        if (r < 15 || r > 18) return;
        int cx = Mth.floor(this.getX());
        int cz = Mth.floor(this.getZ());
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d < r - 0.5D || d > r + 0.5D) continue;
                int hy = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx + x, cz + z);
                BlockPos top = new BlockPos(cx + x, hy, cz + z);
                if (this.random.nextFloat() < 0.55F && this.level().getBlockState(top).isAir()) {
                    this.level().setBlock(top, this.random.nextFloat() < 0.5F
                            ? Blocks.BASALT.defaultBlockState()
                            : Blocks.COBBLESTONE.defaultBlockState(), 2);
                    if (this.random.nextFloat() < 0.22F) {
                        this.level().setBlock(top.above(), Blocks.FIRE.defaultBlockState(), 3);
                    }
                }
            }
        }
    }

    // =========================================================================
    // 3. TSUNAMI — ONDA OCEANICA GIGANTE 3D + INUNDACAO REAL
    // =========================================================================
    private void tickTsunami(int age, int maxAge) {
        float lifeScale = computeLifeEnvelope(age, maxAge, 28.0F, 45.0F);
        float dx = getDirX();
        float dz = getDirZ();
        float rightX = -dz;
        float rightZ = dx;

        if (!this.level().isClientSide) {
            // Avanca a muralha de agua constantemente
            double speed = 0.62D;
            double nx = this.getX() + dx * speed;
            double nz = this.getZ() + dz * speed;
            int centerGround = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(nx), Mth.floor(nz));
            double ny = Mth.lerp(0.22D, this.getY(), centerGround);
            this.setPos(nx, ny, nz);

            // Forca hidraulica brutal em entidades atingidas pela onda
            AABB waveBox = new AABB(nx - 44, ny - 6, nz - 44, nx + 44, ny + 26, nz + 44);
            List<Entity> entities = this.level().getEntities(this, waveBox, e ->
                    !(e instanceof DisasterEntity) && !isProtectedCreativePlayer(e)
            );
            for (Entity e : entities) {
                double relX = e.getX() - nx;
                double relZ = e.getZ() - nz;
                double forward = relX * dx + relZ * dz;
                double lateral = relX * rightX + relZ * rightZ;
                double height = e.getY() - ny;

                if (Math.abs(lateral) <= 37.0D && forward >= -22.0D && forward <= 10.0D && height >= -3.0D && height <= 22.0D * lifeScale) {
                    double crestBoost = (forward > -4.0D) ? 0.34D : 0.12D;
                    Vec3 vel = e.getDeltaMovement();
                    e.setDeltaMovement(
                            Mth.clamp(vel.x * 0.55D + dx * 0.92D * lifeScale, -2.0D, 2.0D),
                            Mth.clamp(vel.y * 0.65D + crestBoost * lifeScale, -0.5D, 0.85D),
                            Mth.clamp(vel.z * 0.55D + dz * 0.92D * lifeScale, -2.0D, 2.0D)
                    );
                    e.hurtMarked = true;
                    e.clearFire();
                    if (e instanceof LivingEntity living && age % 16 == 0) {
                        living.hurt(this.level().damageSources().drown(), 3.0F);
                    }
                }
            }

            // Inundacao real + destruicao de blocos frageis na crista (otimizado)
            if (age % 2 == 0 && lifeScale > 0.35F) {
                int halfSpan = 32;
                for (int s = -halfSpan; s <= halfSpan; s += 2) {
                    double sx = nx + rightX * s + dx * (1.5D + this.random.nextDouble() * 2.0D);
                    double sz = nz + rightZ * s + dz * (1.5D + this.random.nextDouble() * 2.0D);
                    int bx = Mth.floor(sx);
                    int bz = Mth.floor(sz);
                    int groundY = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);

                    // Destroi vegetacao, vidros, cercas, portas e tochas no impacto
                    for (int h = 0; h <= 7; h++) {
                        BlockPos bp = new BlockPos(bx, groundY + h, bz);
                        BlockState st = this.level().getBlockState(bp);
                        if (isTsunamiBreakable(st)) {
                            this.level().setBlock(bp, Blocks.AIR.defaultBlockState(), 2);
                        }
                    }

                    // Coloca agua real inundando o solo por onde a onda passa!
                    if ((s & 2) == 0 && Math.abs(groundY - ny) < 16.0D) {
                        BlockPos waterPos = new BlockPos(bx, groundY, bz);
                        BlockState existing = this.level().getBlockState(waterPos);
                        if (existing.isAir() || existing.canBeReplaced()) {
                            this.level().setBlock(waterPos, Blocks.WATER.defaultBlockState(), 3);
                        }
                        if (this.random.nextFloat() < 0.35F) {
                            BlockPos upper = waterPos.above();
                            if (this.level().getBlockState(upper).isAir()) {
                                this.level().setBlock(upper, Blocks.WATER.defaultBlockState(), 3);
                            }
                        }
                    }
                }
            }

            // Rugido continuo do oceano quebrando
            if (age % 10 == 0) {
                this.level().playSound(null, nx, ny + 8, nz, SoundEvents.GENERIC_SPLASH, SoundSource.WEATHER, 4.0F * lifeScale, 0.45F + this.random.nextFloat() * 0.15F);
            }
            if (age % 24 == 0) {
                this.level().playSound(null, nx, ny + 6, nz, SoundEvents.WEATHER_RAIN_ABOVE, SoundSource.WEATHER, 4.5F * lifeScale, 0.50F);
            }
        } else {
            // Spray marinho e espuma densa na crista e na base da onda
            for (int i = 0; i < 14; i++) {
                double lateral = (this.random.nextDouble() - 0.5D) * 70.0D;
                boolean topFoam = i < 7;
                double px = this.getX() + rightX * lateral + dx * (topFoam ? 4.5D : 6.5D);
                double py = this.getY() + (topFoam ? (17.0D + this.random.nextDouble() * 4.5D) * lifeScale : 1.0D + this.random.nextDouble() * 3.0D);
                double pz = this.getZ() + rightZ * lateral + dz * (topFoam ? 4.5D : 6.5D);
                this.level().addAlwaysVisibleParticle(
                        topFoam ? ParticleTypes.CLOUD : ParticleTypes.SPLASH,
                        true, px, py, pz,
                        dx * 0.55D + (this.random.nextDouble() - 0.5D) * 0.15D,
                        topFoam ? 0.08D : 0.28D,
                        dz * 0.55D + (this.random.nextDouble() - 0.5D) * 0.15D
                );
            }
        }
    }

    private boolean isTsunamiBreakable(BlockState st) {
        if (st.isAir() || !st.getFluidState().isEmpty()) return false;
        return st.canBeReplaced()
                || st.is(BlockTags.LEAVES)
                || st.is(BlockTags.FLOWERS)
                || st.is(BlockTags.FENCES)
                || st.is(BlockTags.DOORS)
                || st.is(Blocks.GLASS)
                || st.is(Blocks.GLASS_PANE)
                || st.is(Blocks.TORCH)
                || st.is(Blocks.WALL_TORCH);
    }

    // =========================================================================
    // 4. TERREMOTO MAGNITUDE 9.0 — ONDAS P/S + FISSURAS TECTONICAS REAIS
    // =========================================================================
    private void tickEarthquake(int age, int maxAge) {
        boolean sWave = age >= 55;
        if (!this.level().isClientSide) {
            if (sWave && getPhase() == 0) {
                this.entityData.set(DATA_PHASE, 1);
                this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.WARDEN_ROAR, SoundSource.WEATHER, 4.0F, 0.42F);
            }

            // Som de rachaduras profundas
            if (age % 12 == 0) {
                this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.STONE_BREAK, SoundSource.BLOCKS, sWave ? 3.5F : 1.8F, 0.42F + this.random.nextFloat() * 0.18F);
            }
            if (sWave && age % 35 == 0) {
                this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.GENERIC_EXPLODE, SoundSource.WEATHER, 3.0F, 0.35F);
            }

            // Abertura progressiva de 3 falhas tectonicas ramificadas
            if (sWave && age < maxAge - 30 && age % 2 == 0) {
                double progress = (age - 55) * 0.34D; // Alcanca ~45 blocos!
                for (int branch = 0; branch < 3; branch++) {
                    double baseAngle = (this.getId() * 1.13D) + branch * (Math.PI * 2.0D / 3.0D);
                    double zigzag = Math.sin(progress * 0.28D + branch * 2.1D) * 0.42D;
                    double fx = this.getX() + Math.cos(baseAngle + zigzag) * progress;
                    double fz = this.getZ() + Math.sin(baseAngle + zigzag) * progress;
                    crackFaultPoint(Mth.floor(fx), Mth.floor(fz), progress);
                }
            }

            // Solavancos sismicos em entidades no solo
            if (sWave && age % 8 == 0) {
                AABB quakeBox = new AABB(
                        this.getX() - 48, this.getY() - 16, this.getZ() - 48,
                        this.getX() + 48, this.getY() + 24, this.getZ() + 48
                );
                List<Entity> entities = this.level().getEntities(this, quakeBox, e ->
                        !(e instanceof DisasterEntity) && !isProtectedCreativePlayer(e) && e.onGround()
                );
                for (Entity e : entities) {
                    double dist = e.distanceTo(this);
                    if (dist > 48.0D) continue;
                    double str = (1.0D - dist / 48.0D) * 0.42D;
                    e.setDeltaMovement(
                            e.getDeltaMovement().add(
                                    (this.random.nextDouble() - 0.5D) * str,
                                    0.18D + str * 0.55D,
                                    (this.random.nextDouble() - 0.5D) * str
                            )
                    );
                    e.hurtMarked = true;
                }
            }
        } else {
            // Poeira sismica subindo das rachaduras
            int count = sWave ? 10 : 3;
            for (int i = 0; i < count; i++) {
                double a = this.random.nextDouble() * Math.PI * 2.0D;
                double r = this.random.nextDouble() * (sWave ? 36.0D : 20.0D);
                double px = this.getX() + Math.cos(a) * r;
                double pz = this.getZ() + Math.sin(a) * r;
                int py = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(px), Mth.floor(pz));
                this.level().addAlwaysVisibleParticle(
                        ParticleTypes.CAMPFIRE_COSY_SMOKE, true,
                        px, py + 0.4D, pz,
                        (this.random.nextDouble() - 0.5D) * 0.08D,
                        0.09D + this.random.nextDouble() * 0.12D,
                        (this.random.nextDouble() - 0.5D) * 0.08D
                );
            }
        }
    }

    private void crackFaultPoint(int cx, int cz, double dist) {
        int halfWidth = dist < 24.0D ? 2 : 1;
        int depth = Math.max(3, (int) (8.5D - dist * 0.11D));

        for (int dx = -halfWidth; dx <= halfWidth; dx++) {
            for (int dz = -halfWidth; dz <= halfWidth; dz++) {
                if (dx * dx + dz * dz > halfWidth * halfWidth + 1) continue;
                int bx = cx + dx;
                int bz = cz + dz;
                int topY = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) - 1;

                for (int y = 0; y < depth; y++) {
                    BlockPos p = new BlockPos(bx, topY - y, bz);
                    BlockState st = this.level().getBlockState(p);
                    if (st.isAir() || st.is(Blocks.BEDROCK) || !st.getFluidState().isEmpty()) continue;

                    if (y == 0 && this.random.nextFloat() < 0.18F) {
                        FallingBlockEntity fb = FallingBlockEntity.fall(this.level(), p, st);
                        if (fb != null) {
                            fb.dropItem = false;
                            fb.time = 1;
                        }
                    } else {
                        this.level().setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                    }
                }

                // Fratura rochas nas bordas
                BlockPos rim = new BlockPos(bx + (this.random.nextBoolean() ? 2 : -2), topY, bz);
                BlockState rimState = this.level().getBlockState(rim);
                if (rimState.is(Blocks.STONE) || rimState.is(Blocks.GRASS_BLOCK)) {
                    this.level().setBlock(rim, rimState.is(Blocks.STONE)
                            ? Blocks.COBBLESTONE.defaultBlockState()
                            : Blocks.COARSE_DIRT.defaultBlockState(), 2);
                }
            }
        }
    }

    // =========================================================================
    // 5. ERUPCAO VULCANICA PLINIANA — CRATERA + BOMBAS DE LAVA + FLUXO PIROCLASTICO
    // =========================================================================
    private void tickVolcano(int age, int maxAge) {
        float lifeScale = computeLifeEnvelope(age, maxAge, 40.0F, 90.0F);
        int cx = Mth.floor(this.getX());
        int cy = Mth.floor(this.getY());
        int cz = Mth.floor(this.getZ());

        if (!this.level().isClientSide) {
            // Forma cone vulcanico e garganta de magma nos primeiros 25 ticks
            if (age == 5) {
                buildVolcanoVent(cx, cy, cz);
                this.entityData.set(DATA_FLASH, 0.9F);
                this.level().playSound(null, cx, cy, cz, SoundEvents.GENERIC_EXPLODE, SoundSource.WEATHER, 7.0F, 0.42F);
                this.level().playSound(null, cx, cy, cz, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 7.0F, 0.55F);
            }

            // Lanca bombas vulcanicas incandescentes em arcos balisticos!
            if (age > 10 && age < maxAge - 70 && age % 7 == 0) {
                int bombs = 2 + this.random.nextInt(2);
                for (int i = 0; i < bombs; i++) {
                    double a = this.random.nextDouble() * Math.PI * 2.0D;
                    double hSpeed = 0.40D + this.random.nextDouble() * 0.95D;
                    double vSpeed = 1.05D + this.random.nextDouble() * 0.70D;
                    BlockPos launchPos = new BlockPos(cx + Mth.floor(Math.cos(a) * 2.0D), cy + 5, cz + Mth.floor(Math.sin(a) * 2.0D));
                    BlockState bombState = this.random.nextFloat() < 0.65F
                            ? Blocks.MAGMA_BLOCK.defaultBlockState()
                            : Blocks.BLACKSTONE.defaultBlockState();
                    if (this.level().getBlockState(launchPos).isAir()) {
                        this.level().setBlock(launchPos, bombState, 2);
                        FallingBlockEntity fb = FallingBlockEntity.fall(this.level(), launchPos, bombState);
                        if (fb != null) {
                            fb.dropItem = false;
                            fb.time = 1;
                            fb.setDeltaMovement(Math.cos(a) * hSpeed, vSpeed, Math.sin(a) * hSpeed);
                        }
                    }
                }
            }

            // Incendia focos isolados de queda de cinzas quentes / lava
            if (age > 25 && age < maxAge - 70 && age % 10 == 0) {
                double a = this.random.nextDouble() * Math.PI * 2.0D;
                double r = 9.0D + this.random.nextDouble() * 28.0D;
                int fx = Mth.floor(this.getX() + Math.cos(a) * r);
                int fz = Mth.floor(this.getZ() + Math.sin(a) * r);
                int fy = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, fx, fz);
                BlockPos fp = new BlockPos(fx, fy, fz);
                if (this.level().getBlockState(fp).isAir()) {
                    this.level().setBlock(fp, this.random.nextFloat() < 0.16F
                            ? Blocks.LAVA.defaultBlockState()
                            : Blocks.FIRE.defaultBlockState(), 3);
                }
            }

            // Fluxo piroclastico queima entidades muito proximas
            if (age % 15 == 0 && lifeScale > 0.3F) {
                double surgeR = Math.min(34.0D, 8.0D + age * 0.11D);
                AABB heatBox = new AABB(cx - surgeR, cy - 4, cz - surgeR, cx + surgeR, cy + 16, cz + surgeR);
                List<Entity> near = this.level().getEntities(this, heatBox, e ->
                        !(e instanceof DisasterEntity) && !isProtectedCreativePlayer(e)
                );
                for (Entity e : near) {
                    if (e.distanceToSqr(this.getX(), this.getY(), this.getZ()) < surgeR * surgeR) {
                        e.setSecondsOnFire(4);
                        if (e instanceof LivingEntity living) {
                            living.hurt(this.level().damageSources().inFire(), 2.0F);
                        }
                    }
                }
            }

            // Relampagos vulcanicos ("dirty thunderstorm") dentro da coluna de cinzas
            if (age % 62 == 30 && this.random.nextFloat() < 0.65F) {
                this.entityData.set(DATA_FLASH, 1.0F);
                this.level().playSound(null, cx, cy + 45, cz, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 5.5F, 0.62F);
            }
            if (age % 18 == 0) {
                this.level().playSound(null, cx, cy + 8, cz, SoundEvents.BLAZE_SHOOT, SoundSource.WEATHER, 3.4F * lifeScale, 0.38F);
            }
        } else {
            // Fonte de lava, brasas e chuva de cinzas vulcanicas
            for (int i = 0; i < 10; i++) {
                double a = this.random.nextDouble() * Math.PI * 2.0D;
                double r = this.random.nextDouble() * 4.5D;
                this.level().addAlwaysVisibleParticle(
                        i < 4 ? ParticleTypes.LAVA : ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                        true,
                        this.getX() + Math.cos(a) * r,
                        this.getY() + 4.5D,
                        this.getZ() + Math.sin(a) * r,
                        (this.random.nextDouble() - 0.5D) * 0.25D,
                        0.45D + this.random.nextDouble() * 0.55D,
                        (this.random.nextDouble() - 0.5D) * 0.25D
                );
            }
            // Cinzas caindo do ceu em volta do vulcao
            for (int i = 0; i < 8; i++) {
                double a = this.random.nextDouble() * Math.PI * 2.0D;
                double r = 6.0D + this.random.nextDouble() * 45.0D;
                this.level().addParticle(
                        i % 2 == 0 ? ParticleTypes.ASH : ParticleTypes.WHITE_ASH,
                        this.getX() + Math.cos(a) * r,
                        this.getY() + 18.0D + this.random.nextDouble() * 14.0D,
                        this.getZ() + Math.sin(a) * r,
                        0.0D, -0.06D, 0.0D
                );
            }
        }
    }

    private void buildVolcanoVent(int cx, int cy, int cz) {
        int radius = 9;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d > radius) continue;

                int rimHeight = (int) Math.round(Math.sin((1.0D - d / radius) * Math.PI) * 5.0D);
                if (d < 3.4D) {
                    // Garganta incandescente de lava
                    for (int y = -2; y <= 3; y++) {
                        BlockPos p = new BlockPos(cx + x, cy + y, cz + z);
                        if (!this.level().getBlockState(p).is(Blocks.BEDROCK)) {
                            this.level().setBlock(p, y <= 1 ? Blocks.LAVA.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                } else {
                    for (int y = 0; y <= rimHeight; y++) {
                        BlockPos p = new BlockPos(cx + x, cy + y, cz + z);
                        float r = this.random.nextFloat();
                        BlockState rock = (y == rimHeight && r < 0.28F)
                                ? Blocks.MAGMA_BLOCK.defaultBlockState()
                                : (r < 0.55F ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.BASALT.defaultBlockState());
                        this.level().setBlock(p, rock, 3);
                    }
                }
            }
        }
    }

    public static float computeLifeEnvelope(int age, int maxAge, float fadeIn, float fadeOut) {
        float in = Mth.clamp(age / fadeIn, 0.0F, 1.0F);
        float out = Mth.clamp((maxAge - age) / fadeOut, 0.0F, 1.0F);
        return Math.min(in, out);
    }

    private boolean isProtectedCreativePlayer(Entity e) {
        return e instanceof Player p && (p.isCreative() || p.isSpectator());
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 360.0D * 360.0D;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        this.entityData.set(DATA_TYPE, tag.getInt("DisasterType"));
        this.entityData.set(DATA_AGE, tag.getInt("DisasterAge"));
        this.entityData.set(DATA_MAX_AGE, tag.getInt("DisasterMaxAge"));
        this.entityData.set(DATA_DIR_X, tag.getFloat("DirX"));
        this.entityData.set(DATA_DIR_Z, tag.getFloat("DirZ"));
        this.entityData.set(DATA_PHASE, tag.getInt("Phase"));
        this.entityData.set(DATA_IMPACT_TICK, tag.getInt("ImpactTick"));
        this.entityData.set(DATA_TARGET_X, tag.getFloat("TargetX"));
        this.entityData.set(DATA_TARGET_Y, tag.getFloat("TargetY"));
        this.entityData.set(DATA_TARGET_Z, tag.getFloat("TargetZ"));
        this.craterRingStep = tag.getInt("CraterStep");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("DisasterType", getDisasterType().ordinal());
        tag.putInt("DisasterAge", getAge());
        tag.putInt("DisasterMaxAge", getMaxAge());
        tag.putFloat("DirX", getDirX());
        tag.putFloat("DirZ", getDirZ());
        tag.putInt("Phase", getPhase());
        tag.putInt("ImpactTick", getImpactTick());
        tag.putFloat("TargetX", this.entityData.get(DATA_TARGET_X));
        tag.putFloat("TargetY", this.entityData.get(DATA_TARGET_Y));
        tag.putFloat("TargetZ", this.entityData.get(DATA_TARGET_Z));
        tag.putInt("CraterStep", this.craterRingStep);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
