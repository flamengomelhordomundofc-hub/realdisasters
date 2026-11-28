package com.realdisasters.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.realdisasters.RealDisastersMod;
import com.realdisasters.entity.DisasterEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class DisasterMeshRenderer {
    private static final float TWO_PI = (float) (Math.PI * 2.0D);

    private static final ResourceLocation TEX_CLOUD_ATLAS =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/cloud_atlas.png");
    private static final ResourceLocation TEX_FIRE_ATLAS =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/fire_atlas.png");
    private static final ResourceLocation TEX_FUNNEL_VAPOR =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/funnel_vapor.png");
    private static final ResourceLocation TEX_TSUNAMI_WATER =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/tsunami_water.png");
    private static final ResourceLocation TEX_TSUNAMI_FOAM =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/tsunami_foam.png");
    private static final ResourceLocation TEX_METEOR_ROCK =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/meteor_rock.png");

    private static final AsteroidGeometry ASTEROID_MESH = new AsteroidGeometry();

    private static final int MAX_CLOUD_PUFFS = 3400;
    private static final int MAX_FIRE_PUFFS = 750;
    private static final int MAX_BOLT_SEGS = 240;

    private static final Puff[] CLOUD_POOL = new Puff[MAX_CLOUD_PUFFS];
    private static final Puff[] FIRE_POOL = new Puff[MAX_FIRE_PUFFS];
    private static final BoltSeg[] BOLT_POOL = new BoltSeg[MAX_BOLT_SEGS];
    private static int cloudCount = 0;
    private static int fireCount = 0;
    private static int boltCount = 0;

    private static final float[] SCRATCH_FH0 = new float[2];
    private static final float[] SCRATCH_FH1 = new float[2];

    static {
        for (int i = 0; i < MAX_CLOUD_PUFFS; i++) CLOUD_POOL[i] = new Puff();
        for (int i = 0; i < MAX_FIRE_PUFFS; i++) FIRE_POOL[i] = new Puff();
        for (int i = 0; i < MAX_BOLT_SEGS; i++) BOLT_POOL[i] = new BoltSeg();
    }

    public static void renderAll(PoseStack poseStack, Camera camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        List<DisasterEntity> disasters = null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof DisasterEntity d) {
                if (disasters == null) disasters = new ArrayList<>(4);
                disasters.add(d);
            }
        }
        if (disasters == null || disasters.isEmpty()) return;

        Vec3 camPos = camera.getPosition();
        Vector3f leftVec = camera.getLeftVector();
        Vector3f upVec = camera.getUpVector();
        float rightX = -leftVec.x(), rightY = -leftVec.y(), rightZ = -leftVec.z();
        float upX = upVec.x(), upY = upVec.y(), upZ = upVec.z();

        float sunAngle = mc.level.getSunAngle(partialTick);
        float sunX = -Mth.sin(sunAngle);
        float sunY = Mth.cos(sunAngle);
        float sunZ = 0.28F;
        float sunLen = Mth.sqrt(sunX * sunX + sunY * sunY + sunZ * sunZ);
        sunX /= sunLen;
        sunY /= sunLen;
        sunZ /= sunLen;
        // Mantem iluminacao atmosferica nitida mesmo no crepusculo (nunca apaga nuvens para preto!)
        float dayLight = Mth.clamp(sunY * 0.85F + 0.72F, 0.44F, 1.0F);

        cloudCount = 0;
        fireCount = 0;
        boltCount = 0;

        RenderSystem.enableDepthTest();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);

        for (DisasterEntity d : disasters) {
            float ex = (float) (Mth.lerp(partialTick, d.xo, d.getX()) - camPos.x);
            float ey = (float) (Mth.lerp(partialTick, d.yo, d.getY()) - camPos.y);
            float ez = (float) (Mth.lerp(partialTick, d.zo, d.getZ()) - camPos.z);
            float time = d.getAge() + partialTick;

            poseStack.pushPose();
            poseStack.translate(ex, ey, ez);
            Matrix4f localMat = poseStack.last().pose();

            switch (d.getDisasterType()) {
                case TORNADO -> renderTornadoPhotoReal(localMat, d, ex, ey, ez, time, sunX, sunY, sunZ, dayLight);
                case METEOR -> renderMeteorPhotoReal(localMat, d, ex, ey, ez, time, sunX, sunY, sunZ, dayLight);
                case TSUNAMI -> renderTsunamiPhotoReal(localMat, d, ex, ey, ez, time, sunX, sunY, sunZ, dayLight);
                case VOLCANO -> queueVolcanoPhotoReal(d, ex, ey, ez, time, sunX, sunY, sunZ, dayLight);
                case EARTHQUAKE -> queueEarthquakePhotoReal(d, ex, ey, ez, time, dayLight);
                default -> {}
            }

            poseStack.popPose();
        }

        Matrix4f worldMat = poseStack.last().pose();

        if (cloudCount > 0) {
            Arrays.sort(CLOUD_POOL, 0, cloudCount, (a, b) -> Float.compare(b.distSq, a.distSq));
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TEX_CLOUD_ATLAS);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            drawPuffBatch(worldMat, CLOUD_POOL, cloudCount, 4, rightX, rightY, rightZ, upX, upY, upZ);
        }

        if (fireCount > 0) {
            Arrays.sort(FIRE_POOL, 0, fireCount, (a, b) -> Float.compare(b.distSq, a.distSq));
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TEX_FIRE_ATLAS);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            drawPuffBatch(worldMat, FIRE_POOL, fireCount, 2, rightX, rightY, rightZ, upX, upY, upZ);
        }

        if (boltCount > 0) {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            drawLightningBatch(worldMat);
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    // =========================================================================
    // 1. TORNADO EF5 — NUVENS FOTOGRAFICAS CINEMA (ZERO PRETO!) + GIRO REALISTA
    // =========================================================================
    private static void renderTornadoPhotoReal(Matrix4f localMat, DisasterEntity d,
                                               float ex, float ey, float ez, float time,
                                               float sunX, float sunY, float sunZ, float dayLight) {
        float lifeEnv = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 90.0F, 120.0F);
        float cloudEnv = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 50.0F, 125.0F);
        float flash = d.getFlash();
        int seed = d.getId() * 9173;

        float descent = Mth.clamp(d.getAge() / 80.0F, 0.0F, 1.0F);
        float retract = Mth.clamp((d.getMaxAge() - d.getAge()) / 105.0F, 0.0F, 1.0F);
        float reach = Math.min(descent, retract);

        // --- A) NUCLEO DE CONDENSACAO PEROLADO-CLARO (FLUXO LENTO E HIPNOTICO!) ---
        if (reach > 0.04F) {
            float bottomY = (1.0F - reach) * 56.0F;
            float topY = 63.0F;

            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TEX_FUNNEL_VAPOR);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();

            Tesselator tess = Tesselator.getInstance();
            BufferBuilder buf = tess.getBuilder();
            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            renderTexturedFunnelTube(buf, localMat, time, bottomY, topY, 1.00F, 0.86F * lifeEnv, 0.0095F, 0.0075F, flash, sunX, sunZ, dayLight);
            renderTexturedFunnelTube(buf, localMat, time, bottomY, topY + 3.0F, 1.32F, 0.34F * lifeEnv, 0.0068F, 0.0052F, flash, sunX, sunZ, dayLight);
            BufferUploader.drawWithShader(buf.end());
        }

        // Centro do relampago + raio 3D ramificado
        int boltPhase = d.getAge() / 62;
        float boltX = Mth.sin(seed + boltPhase * 2.3F) * 28.0F;
        float boltY = 66.0F;
        float boltZ = Mth.cos(seed + boltPhase * 1.9F) * 28.0F;
        if (flash > 0.18F) {
            queueForkedBolt(ex + boltX, ey + 78.0F, ez + boltZ,
                    ex + boltX * 1.35F, ey + 44.0F, ez + boltZ * 1.35F,
                    flash, seed + boltPhase * 71);
        }

        // ZONA 1: Torres Cumulonimbus Altas & Bigorna (BRANCO-CREME RADIANTE NO TOPO -> PRATA-ACO NA BASE!)
        final int anvilCount = 175;
        for (int i = 0; i < anvilCount; i++) {
            float h1 = hash(seed + i * 17 + 1);
            float h2 = hash(seed + i * 31 + 3);
            float h3 = hash(seed + i * 47 + 7);
            float h4 = hash(seed + i * 61 + 11);

            float radNorm = Mth.sqrt(h1);
            float rad = (10.0F + radNorm * 120.0F) * (0.58F + 0.42F * cloudEnv);
            // Rotacao majestosa e lentissima de tempestade real gigante
            float spin = time * (0.0006F + (1.0F - radNorm) * 0.0014F);
            float ang = h2 * TWO_PI + spin;

            float lx = Mth.cos(ang) * rad;
            float lz = Mth.sin(ang) * rad;
            float dome = (1.0F - radNorm * radNorm) * 24.0F;
            float altNorm = h3;
            float ly = 77.0F + dome * (0.45F + 0.55F * altNorm) + altNorm * 30.0F;

            float size = (24.0F + h4 * 26.0F) * (0.62F + 0.38F * cloudEnv);

            float sunSide = Mth.clamp((Mth.cos(ang) * sunX + Mth.sin(ang) * sunZ) * 0.28F + 0.78F, 0.58F, 1.08F);
            // Alturas altas = branco luminoso (0.94..1.00), barriga = prata-cinza nitido (0.56..0.72)!
            float lum = Mth.clamp((0.56F + altNorm * 0.44F) * sunSide * dayLight, 0.38F, 1.00F);

            float bDist = Mth.sqrt((lx - boltX) * (lx - boltX) + (ly - boltY) * (ly - boltY) + (lz - boltZ) * (lz - boltZ));
            float lGlow = flash * Mth.clamp(1.0F - bDist / 70.0F, 0.0F, 1.0F);

            float cr = Mth.clamp(lum * Mth.lerp(altNorm, 0.90F, 1.00F) + lGlow * 0.55F, 0.0F, 1.0F);
            float cg = Mth.clamp(lum * Mth.lerp(altNorm, 0.94F, 0.99F) + lGlow * 0.62F, 0.0F, 1.0F);
            float cb = Mth.clamp(lum * Mth.lerp(altNorm, 1.00F, 0.98F) + lGlow * 0.78F, 0.0F, 1.0F);

            float edgeFade = Mth.clamp((1.08F - radNorm) * 2.4F, 0.28F, 1.0F);
            float alpha = Mth.clamp((0.82F + (1.0F - altNorm) * 0.10F) * edgeFade * cloudEnv, 0.0F, 0.94F);

            addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.32F, size * 0.95F,
                    (h4 - 0.5F) * 0.26F, cr, cg, cb, alpha, i & 15, (i & 16) != 0);
        }

        // ZONA 2: Deck Estratificado "Mothership" (3 degraus de nuvem esculpida com BORDAS PRATEADAS!)
        final int shelfCount = 140;
        for (int i = 0; i < shelfCount; i++) {
            float h1 = hash(seed + i * 23 + 307);
            float h2 = hash(seed + i * 41 + 409);
            float h3 = hash(seed + i * 73 + 503);

            int tier = i % 3;
            float tierRad = (34.0F + tier * 24.0F + h1 * 20.0F) * (0.58F + 0.42F * cloudEnv);
            float tierY = 60.0F + tier * 6.8F + (h3 - 0.5F) * 4.5F;
            float spin = time * (0.0020F - tier * 0.0004F);
            float ang = ((float) i / shelfCount) * TWO_PI * 3.0F + spin + (h2 - 0.5F) * 0.45F;

            float lx = Mth.cos(ang) * tierRad;
            float lz = Mth.sin(ang) * tierRad;
            float size = (18.0F + tier * 5.2F + h2 * 10.0F) * (0.60F + 0.40F * cloudEnv);

            float sunSide = Mth.clamp((Mth.cos(ang) * sunX + Mth.sin(ang) * sunZ) * 0.30F + 0.74F, 0.52F, 1.10F);
            // Contraste cinematografico real: degrau de fora claro prateado (0.76..0.90), interno azul-aco (0.44..0.60)!
            float lum = Mth.clamp((0.44F + tier * 0.16F + h3 * 0.10F) * sunSide * dayLight, 0.32F, 0.95F);

            float bDist = Mth.sqrt((lx - boltX) * (lx - boltX) + (tierY - boltY) * (tierY - boltY) + (lz - boltZ) * (lz - boltZ));
            float lGlow = flash * Mth.clamp(1.0F - bDist / 62.0F, 0.0F, 1.0F);

            float cr = Mth.clamp(lum * 0.86F + lGlow * 0.60F, 0.0F, 1.0F);
            float cg = Mth.clamp(lum * 0.94F + lGlow * 0.68F, 0.0F, 1.0F);
            float cb = Mth.clamp(lum * 1.02F + lGlow * 0.85F, 0.0F, 1.0F);
            float alpha = Mth.clamp(0.86F * cloudEnv, 0.0F, 0.92F);

            addCloudPuff(ex + lx, ey + tierY, ez + lz, size * 1.50F, size * 0.78F,
                    (h1 - 0.5F) * 0.20F, cr, cg, cb, alpha, (i * 3 + 1) & 15, (i & 8) != 0);
        }

        // ZONA 3: Wall Cloud Rebaixada & Bracos Espirais (AZUL-TEMPESTADE NITIDO, NUNCA PRETO!)
        final int wallCount = 115;
        for (int i = 0; i < wallCount; i++) {
            float frac = (float) i / wallCount;
            int arm = i % 3;
            float h1 = hash(seed + i * 29 + 701);
            float h2 = hash(seed + i * 53 + 809);

            float rad = (7.5F + frac * 42.0F) * (0.52F + 0.48F * cloudEnv);
            // Giro suave e sinistro de mesociclone real (~1 volta a cada 85 segundos!)
            float spiralAng = arm * (TWO_PI / 3.0F) + frac * 4.0F - time * (0.0034F + (1.0F - frac) * 0.0036F) + (h1 - 0.5F) * 0.50F;

            float lx = Mth.cos(spiralAng) * rad;
            float lz = Mth.sin(spiralAng) * rad;
            float ly = 48.5F + frac * 14.5F + (h2 - 0.5F) * 5.2F;
            float size = (12.5F + frac * 13.5F + h1 * 5.5F) * (0.55F + 0.45F * cloudEnv);

            float bDist = Mth.sqrt((lx - boltX) * (lx - boltX) + (ly - boltY) * (ly - boltY) + (lz - boltZ) * (lz - boltZ));
            float lGlow = flash * Mth.clamp(1.0F - bDist / 54.0F, 0.0F, 1.0F);

            float sunSide = Mth.clamp((Mth.cos(spiralAng) * sunX + Mth.sin(spiralAng) * sunZ) * 0.24F + 0.78F, 0.56F, 1.05F);
            // Azul-cinza dramatico de tempestade (0.36..0.60) com destaque prateado nos bracos externos!
            float lum = Mth.clamp((0.36F + frac * 0.24F + h2 * 0.08F) * sunSide * dayLight, 0.28F, 0.78F);
            float cr = Mth.clamp(lum * 0.84F + lGlow * 0.62F, 0.0F, 1.0F);
            float cg = Mth.clamp(lum * 0.95F + lGlow * 0.70F, 0.0F, 1.0F);
            float cb = Mth.clamp(lum * 1.04F + lGlow * 0.88F, 0.0F, 1.0F);
            float alpha = Mth.clamp(0.86F * cloudEnv, 0.0F, 0.92F);

            addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.34F, size * 0.82F,
                    (h1 - 0.5F) * 0.24F, cr, cg, cb, alpha, (i + 5) & 15, (i & 4) != 0);
        }

        // ZONA 4: Faixa Alimentadora Prateada ("Beaver's Tail") + Cortina Suave de Chuva (RFD)
        float dx = d.getDirX(), dz = d.getDirZ();
        float rx = -dz, rz = dx;
        for (int i = 0; i < 36; i++) {
            float f = (float) i / 35.0F;
            float h1 = hash(seed + i * 37 + 1009);
            float dist = 26.0F + f * 68.0F;
            float curve = Mth.sin(f * 2.2F) * 14.0F;
            float lx = rx * dist + dx * curve + (h1 - 0.5F) * 8.0F;
            float lz = rz * dist + dz * curve + (hash(seed + i * 67) - 0.5F) * 8.0F;
            float ly = 45.0F + f * 12.0F + (h1 - 0.5F) * 4.0F;
            float sz = (12.5F + f * 11.5F) * cloudEnv;
            float lum = (0.48F + f * 0.24F) * dayLight;
            addCloudPuff(ex + lx, ey + ly, ez + lz, sz * 1.62F, sz * 0.68F, (h1 - 0.5F) * 0.16F,
                    lum * 0.88F, lum * 0.95F, lum * 1.02F, (1.0F - f * 0.52F) * 0.78F * cloudEnv, i & 15, false);
        }
        for (int i = 0; i < 28; i++) {
            float h1 = hash(seed + i * 43 + 1213);
            float h2 = hash(seed + i * 83 + 1301);
            float cyc = (h1 + time * 0.006F) % 1.0F;
            float ang = (float) Math.atan2(-dz, -dx) + (h2 - 0.5F) * 1.25F;
            float rad = 30.0F + h1 * 34.0F;
            float ly = 56.0F * (1.0F - cyc);
            float sz = 14.0F + h2 * 10.0F;
            float lum = 0.50F * dayLight;
            float a = Mth.sin(cyc * (float) Math.PI) * 0.24F * cloudEnv;
            addCloudPuff(ex + Mth.cos(ang) * rad, ey + ly, ez + Mth.sin(ang) * rad,
                    sz * 0.90F, sz * 1.65F, 0.0F, lum * 0.88F, lum * 0.94F, lum * 1.02F, a, (i + 7) & 15, false);
        }

        // --- B) VOLUMES DO FUNIL (BRANCO-PEROLADO REALISTA + ROTAÇÃO LENTA E PESADA!) ---
        if (reach > 0.05F) {
            float bottomY = (1.0F - reach) * 56.0F;
            float topY = 61.0F;

            final int funnelPuffs = 155;
            for (int i = 0; i < funnelPuffs; i++) {
                float h1 = hash(seed + i * 37 + 1511);
                float h2 = hash(seed + i * 71 + 1607);
                // Subida suave e natural da neblina de condensacao
                float h = (h1 + time * (0.0022F + (i % 5) * 0.0004F)) % 1.0F;
                float ly = Mth.lerp(h, bottomY, topY);
                float sx = funnelSpineX(h, time);
                float sz = funnelSpineZ(h, time);

                float profR = funnelProfileRadius(h);
                float orbitR = profR * (0.68F + h2 * 0.52F);
                // Giro realista ~3.2x mais lento que v3.0 (parece gigante de verdade!)
                float ang = (i * 1.618F) + h * 7.5F - time * (0.036F - h * 0.016F);

                float lx = sx + Mth.cos(ang) * orbitR;
                float lz = sz + Mth.sin(ang) * orbitR;
                float size = (4.4F + profR * 0.52F) * (0.80F + h2 * 0.40F);

                // Condensacao clara perolada iluminada pelo Sol -> destaca lindamente na frente das nuvens!
                float sunRim = Mth.clamp((Mth.cos(ang) * sunX + Mth.sin(ang) * sunZ) * 0.34F + 0.78F, 0.50F, 1.12F);
                float lum = Mth.clamp((0.76F - h * 0.14F) * sunRim * dayLight, 0.38F, 0.96F);
                float lGlow = flash * h * 0.55F;

                float dirtMix = Mth.clamp(1.0F - h * 4.5F, 0.0F, 1.0F);
                float cr = Mth.clamp(Mth.lerp(dirtMix, lum * 0.94F, lum * 0.88F) + lGlow * 0.55F, 0.0F, 1.0F);
                float cg = Mth.clamp(Mth.lerp(dirtMix, lum * 0.97F, lum * 0.80F) + lGlow * 0.62F, 0.0F, 1.0F);
                float cb = Mth.clamp(Mth.lerp(dirtMix, lum * 1.00F, lum * 0.68F) + lGlow * 0.78F, 0.0F, 1.0F);

                float fadeEnds = Mth.clamp(h * 6.0F, 0.22F, 1.0F) * Mth.clamp((1.0F - h) * 4.5F, 0.32F, 1.0F);
                float alpha = Mth.clamp(0.56F * fadeEnds * lifeEnv, 0.0F, 0.80F);

                // Roll quase estatico -> ZERO efeito catavento!
                addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.06F, size * 0.92F,
                        (h2 - 0.5F) * 0.45F + time * 0.004F, cr, cg, cb, alpha, i & 15, (i & 1) != 0);
            }

            // 2 sub-vortices leves orbitando devagar na metade inferior
            for (int sv = 0; sv < 2; sv++) {
                float svAngBase = sv * (float) Math.PI - time * 0.032F;
                for (int k = 0; k < 16; k++) {
                    float f = (float) k / 15.0F;
                    float ly = bottomY + f * 30.0F;
                    float rOff = funnelProfileRadius(f * 0.5F) * 1.32F;
                    float ang = svAngBase + f * 2.5F;
                    float lx = funnelSpineX(f * 0.5F, time) + Mth.cos(ang) * rOff;
                    float lz = funnelSpineZ(f * 0.5F, time) + Mth.sin(ang) * rOff;
                    float sz = 2.6F + f * 2.6F;
                    float a = Mth.sin(f * (float) Math.PI) * 0.42F * lifeEnv;
                    float lum = 0.74F * dayLight;
                    addCloudPuff(ex + lx, ey + ly, ez + lz, sz, sz * 1.1F, (k - 8) * 0.05F,
                            lum * 0.94F, lum * 0.97F, lum, a, (k + sv * 5) & 15, false);
                }
            }

            // SAIA DE TERRA E POEIRA NO SOLO (MARROM-OCRE REALISTA, GIRO PESADO!)
            if (reach > 0.60F) {
                float dustEnv = Mth.clamp((reach - 0.60F) / 0.40F, 0.0F, 1.0F) * lifeEnv;
                for (int i = 0; i < 125; i++) {
                    float h1 = hash(seed + i * 43 + 1811);
                    float h2 = hash(seed + i * 83 + 1907);
                    float cycle = (h1 + time * 0.0065F) % 1.0F;

                    float ang = h2 * TWO_PI - time * (0.048F - cycle * 0.022F);
                    float rad = 3.2F + cycle * 23.0F + h1 * 4.5F;
                    float lx = funnelSpineX(0.03F, time) + Mth.cos(ang) * rad;
                    float lz = funnelSpineZ(0.03F, time) + Mth.sin(ang) * rad;
                    float ly = 0.6F + cycle * 17.0F + Mth.sin(ang * 2.0F + time * 0.03F) * 1.8F;

                    float size = (5.5F + cycle * 11.5F) * (0.78F + h2 * 0.44F);
                    float sunRim = Mth.clamp((Mth.cos(ang) * sunX + Mth.sin(ang) * sunZ) * 0.28F + 0.80F, 0.55F, 1.12F);

                    float cr = Mth.clamp(0.56F * sunRim * dayLight, 0.20F, 0.84F);
                    float cg = Mth.clamp(0.49F * sunRim * dayLight, 0.17F, 0.76F);
                    float cb = Mth.clamp(0.41F * sunRim * dayLight, 0.14F, 0.66F);
                    float alpha = Mth.clamp((1.0F - cycle * 0.90F) * 0.74F * dustEnv, 0.0F, 0.84F);

                    addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.24F, size * 0.88F,
                            (h2 - 0.5F) * 0.45F + time * 0.006F, cr, cg, cb, alpha, (i + 3) & 15, (i & 2) != 0);
                }

                // Detritos escuros girando em espiral realista perto da base
                for (int i = 0; i < 48; i++) {
                    float h1 = hash(seed + i * 97 + 2201);
                    float h2 = hash(seed + i * 59 + 2307);
                    float h = (h1 + time * 0.005F) % 0.76F;
                    float ly = 2.0F + h * 46.0F;
                    float orbitR = funnelProfileRadius(h) * (1.28F + h2 * 1.15F);
                    float ang = h2 * TWO_PI - time * (0.075F - h * 0.025F);
                    float lx = funnelSpineX(h, time) + Mth.cos(ang) * orbitR;
                    float lz = funnelSpineZ(h, time) + Mth.sin(ang) * orbitR;
                    float dSize = 0.65F + h1 * 1.00F;
                    addCloudPuff(ex + lx, ey + ly, ez + lz, dSize, dSize * 0.60F,
                            time * 0.14F + i, 0.24F * dayLight, 0.20F * dayLight, 0.16F * dayLight,
                            0.88F * dustEnv, i & 15, false);
                }
            }
        }
    }

    private static void renderTexturedFunnelTube(BufferBuilder buf, Matrix4f mat, float time,
                                                 float bottomY, float topY, float radMult, float baseAlpha,
                                                 float uSpeed, float vSpeed, float flash,
                                                 float sunX, float sunZ, float dayLight) {
        final int rings = 26;
        final int segs = 24;

        for (int i = 0; i < rings; i++) {
            float h0 = (float) i / rings;
            float h1 = (float) (i + 1) / rings;
            float y0 = Mth.lerp(h0, bottomY, topY);
            float y1 = Mth.lerp(h1, bottomY, topY);

            float cx0 = funnelSpineX(h0, time);
            float cz0 = funnelSpineZ(h0, time);
            float cx1 = funnelSpineX(h1, time);
            float cz1 = funnelSpineZ(h1, time);

            float r0 = funnelProfileRadius(h0) * radMult;
            float r1 = funnelProfileRadius(h1) * radMult;

            float env0 = Mth.clamp(h0 * 6.5F, 0.16F, 1.0F) * Mth.clamp((1.0F - h0) * 4.5F, 0.0F, 1.0F);
            float env1 = Mth.clamp(h1 * 6.5F, 0.16F, 1.0F) * Mth.clamp((1.0F - h1) * 4.5F, 0.0F, 1.0F);

            float v0 = h0 * 2.6F - time * vSpeed;
            float v1 = h1 * 2.6F - time * vSpeed;

            for (int s = 0; s < segs; s++) {
                float u0 = (float) s / segs * 2.4F - time * uSpeed;
                float u1 = (float) (s + 1) / segs * 2.4F - time * uSpeed;
                float a0 = (float) s / segs * TWO_PI;
                float a1 = (float) (s + 1) / segs * TWO_PI;

                emitFunnelTexVert(buf, mat, cx0, y0, cz0, r0, a0, u0, v0, h0, baseAlpha * env0, flash, sunX, sunZ, dayLight, time);
                emitFunnelTexVert(buf, mat, cx1, y1, cz1, r1, a0, u0, v1, h1, baseAlpha * env1, flash, sunX, sunZ, dayLight, time);
                emitFunnelTexVert(buf, mat, cx1, y1, cz1, r1, a1, u1, v1, h1, baseAlpha * env1, flash, sunX, sunZ, dayLight, time);
                emitFunnelTexVert(buf, mat, cx0, y0, cz0, r0, a1, u1, v0, h0, baseAlpha * env0, flash, sunX, sunZ, dayLight, time);
            }
        }
    }

    private static void emitFunnelTexVert(BufferBuilder buf, Matrix4f mat,
                                          float cx, float y, float cz, float rad, float angle,
                                          float u, float v, float h, float alpha,
                                          float flash, float sunX, float sunZ, float dayLight, float time) {
        float ca = Mth.cos(angle);
        float sa = Mth.sin(angle);
        float wob = 1.0F + 0.060F * Mth.sin(angle * 3.0F + h * 7.0F - time * 0.045F);
        float x = cx + ca * rad * wob;
        float z = cz + sa * rad * wob;

        // Funil branco-cinza nevoento realista (claro no lado do sol, cinza-azulado na sombra!)
        float sunRim = Mth.clamp((ca * sunX + sa * sunZ) * 0.36F + 0.76F, 0.48F, 1.14F);
        float lum = (0.72F - h * 0.14F) * sunRim * dayLight;
        float lGlow = flash * h * 0.55F;

        float r = Mth.clamp(lum * 0.92F + lGlow * 0.58F, 0.0F, 1.0F);
        float g = Mth.clamp(lum * 0.96F + lGlow * 0.65F, 0.0F, 1.0F);
        float b = Mth.clamp(lum * 1.00F + lGlow * 0.80F, 0.0F, 1.0F);

        buf.vertex(mat, x, y, z).uv(u, v).color(r, g, b, Mth.clamp(alpha, 0.0F, 0.94F)).endVertex();
    }

    private static float funnelSpineX(float h, float time) {
        return Mth.sin(h * 2.8F - time * 0.015F) * 5.0F * Mth.sin(h * (float) Math.PI)
                + Mth.cos(h * 4.6F + time * 0.012F) * 1.3F * h;
    }

    private static float funnelSpineZ(float h, float time) {
        return Mth.cos(h * 2.6F - time * 0.013F) * 5.0F * Mth.sin(h * (float) Math.PI)
                + Mth.sin(h * 4.2F - time * 0.011F) * 1.3F * h;
    }

    private static float funnelProfileRadius(float h) {
        float base = 4.2F + 10.0F * (float) Math.pow(h, 1.35D);
        float flare = (float) Math.pow(Math.max(0.0F, h - 0.52F) / 0.48F, 2.15D) * 20.5F;
        return base + flare;
    }

    // =========================================================================
    // 2. TSUNAMI MEGATSUNAMI V4.0 — FRESNEL + SPECULAR + TURQUESA + ESPUMA BRANCA
    // =========================================================================
    private static void renderTsunamiPhotoReal(Matrix4f localMat, DisasterEntity d,
                                               float ex, float ey, float ez, float time,
                                               float sunX, float sunY, float sunZ, float dayLight) {
        float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 36.0F, 65.0F);
        if (env <= 0.02F) return;

        float fx = d.getDirX();
        float fz = d.getDirZ();
        float rx = -fz;
        float rz = fx;
        int seed = d.getId() * 4421;

        final int spanSlices = 42;
        final int profileSteps = 24;
        final float halfWidth = 56.0F;
        final float maxH = 28.0F * env;

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, TEX_TSUNAMI_WATER);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(true);
        RenderSystem.disableCull();

        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int s = 0; s < spanSlices; s++) {
            float u0 = -1.0F + 2.0F * s / spanSlices;
            float u1 = -1.0F + 2.0F * (s + 1) / spanSlices;
            for (int p = 0; p < profileSteps; p++) {
                float v0 = (float) p / profileSteps;
                float v1 = (float) (p + 1) / profileSteps;
                emitTsunamiBodyVert(buf, localMat, ex, ey, ez, u0, v0, halfWidth, maxH, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
                emitTsunamiBodyVert(buf, localMat, ex, ey, ez, u1, v0, halfWidth, maxH, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
                emitTsunamiBodyVert(buf, localMat, ex, ey, ez, u1, v1, halfWidth, maxH, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
                emitTsunamiBodyVert(buf, localMat, ex, ey, ez, u0, v1, halfWidth, maxH, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
            }
        }
        BufferUploader.drawWithShader(buf.end());

        RenderSystem.setShaderTexture(0, TEX_TSUNAMI_FOAM);
        RenderSystem.depthMask(false);
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int s = 0; s < spanSlices; s++) {
            float u0 = -1.0F + 2.0F * s / spanSlices;
            float u1 = -1.0F + 2.0F * (s + 1) / spanSlices;
            for (int p = 0; p < profileSteps; p++) {
                float v0 = (float) p / profileSteps;
                float v1 = (float) (p + 1) / profileSteps;
                emitTsunamiFoamLayerVert(buf, localMat, u0, v0, halfWidth, maxH, time, fx, fz, rx, rz, dayLight, env);
                emitTsunamiFoamLayerVert(buf, localMat, u1, v0, halfWidth, maxH, time, fx, fz, rx, rz, dayLight, env);
                emitTsunamiFoamLayerVert(buf, localMat, u1, v1, halfWidth, maxH, time, fx, fz, rx, rz, dayLight, env);
                emitTsunamiFoamLayerVert(buf, localMat, u0, v1, halfWidth, maxH, time, fx, fz, rx, rz, dayLight, env);
            }
        }
        BufferUploader.drawWithShader(buf.end());

        // 155 volumes de espuma branca brilhante estourando na crista!
        for (int i = 0; i < 155; i++) {
            float h1 = hash(seed + i * 23 + 11);
            float h2 = hash(seed + i * 41 + 29);
            float spanU = -0.94F + 1.88F * ((float) i / 154.0F) + (h1 - 0.5F) * 0.045F;
            float edge = Mth.sqrt(Mth.clamp(1.0F - spanU * spanU * 0.90F, 0.0F, 1.0F));
            float crestH = tsunamiHeightAt(spanU, maxH, time);

            float cycle = (h2 + time * 0.036F) % 1.0F;
            float lat = spanU * halfWidth;
            float fwd = 7.4F + cycle * 6.5F + (h1 - 0.5F) * 2.5F;
            float ly = crestH * 0.97F - cycle * cycle * 8.2F + Mth.sin(cycle * (float) Math.PI) * 2.2F;
            float size = (3.8F + cycle * 5.2F + h1 * 2.4F) * (0.55F + 0.45F * edge);

            float lgt = 0.86F + 0.14F * dayLight;
            float alpha = Mth.clamp(Mth.sin(cycle * (float) Math.PI) * 0.92F * edge * env, 0.0F, 0.94F);
            addCloudPuff(ex + rx * lat + fx * fwd, ey + Math.max(0.5F, ly), ez + rz * lat + fz * fwd,
                    size * 1.18F, size * 0.96F, (h1 - 0.5F) * 0.5F + time * 0.015F,
                    0.94F * lgt, 0.98F * lgt, 1.00F * lgt, alpha, i & 15, (i & 1) != 0);
        }

        // 125 volumes no rolo frontal quebrando no solo!
        for (int i = 0; i < 125; i++) {
            float h1 = hash(seed + i * 31 + 313);
            float h2 = hash(seed + i * 67 + 419);
            float spanU = -0.95F + 1.90F * ((float) i / 124.0F) + (h1 - 0.5F) * 0.055F;
            float edge = Mth.sqrt(Mth.clamp(1.0F - spanU * spanU * 0.88F, 0.0F, 1.0F));

            float cycle = (h2 + time * 0.032F) % 1.0F;
            float lat = spanU * halfWidth;
            float fwd = 5.0F + (1.0F - cycle) * 11.0F + (h1 - 0.5F) * 3.0F;
            float ly = 1.2F + Mth.sin(cycle * (float) Math.PI) * 6.0F + h1 * 2.4F;
            float size = (5.5F + h2 * 6.2F) * (0.55F + 0.45F * edge);

            float lgt = 0.84F + 0.16F * dayLight;
            float alpha = Mth.clamp(Mth.sin(cycle * (float) Math.PI) * 0.90F * edge * env, 0.0F, 0.92F);
            addCloudPuff(ex + rx * lat + fx * fwd, ey + ly, ez + rz * lat + fz * fwd,
                    size * 1.34F, size * 0.90F, (h2 - 0.5F) * 0.45F - time * 0.02F,
                    0.86F * lgt, 0.95F * lgt, 0.98F * lgt, alpha, (i + 3) & 15, (i & 2) != 0);
        }

        // 60 plumas de spray marinho sopradas pelo vento no topo!
        for (int i = 0; i < 60; i++) {
            float h1 = hash(seed + i * 53 + 701);
            float h2 = hash(seed + i * 89 + 809);
            float spanU = -0.88F + 1.76F * h1;
            float edge = Mth.sqrt(Mth.clamp(1.0F - spanU * spanU * 0.90F, 0.0F, 1.0F));
            float cycle = (h2 + time * 0.018F) % 1.0F;
            float lat = spanU * halfWidth;
            float fwd = 6.5F - cycle * 16.0F;
            float ly = tsunamiHeightAt(spanU, maxH, time) + 1.5F + cycle * 11.5F;
            float size = 7.5F + cycle * 9.5F;
            float lgt = 0.88F + 0.12F * dayLight;
            float alpha = Mth.sin(cycle * (float) Math.PI) * 0.36F * edge * env;
            addCloudPuff(ex + rx * lat + fx * fwd, ey + ly, ez + rz * lat + fz * fwd,
                    size * 1.40F, size * 0.85F, (h1 - 0.5F) * 0.25F,
                    0.92F * lgt, 0.97F * lgt, 1.00F * lgt, alpha, (i + 7) & 15, false);
        }
    }

    private static float tsunamiHeightAt(float spanU, float maxH, float time) {
        float edge = Mth.sqrt(Mth.clamp(1.0F - spanU * spanU * 0.92F, 0.0F, 1.0F));
        float undul = 1.0F + 0.12F * Mth.sin(spanU * 4.0F + time * 0.070F)
                + 0.065F * Mth.cos(spanU * 8.6F - time * 0.095F);
        return maxH * edge * undul;
    }

    private static void tsunamiProfilePoint(float spanU, float profV, float maxH, float time, float[] outFH) {
        float localH = tsunamiHeightAt(spanU, maxH, time);
        float forward;
        float height;
        if (profV < 0.38F) {
            float t = profV / 0.38F;
            float ang = t * (float) (Math.PI * 0.95D);
            forward = 5.4F - Mth.sin(ang) * 6.8F + (t * t) * 9.6F;
            height = (1.0F - Mth.cos(ang * 0.55F)) * localH * 1.04F;
        } else {
            float t = (profV - 0.38F) / 0.62F;
            forward = 8.2F - t * 54.0F;
            float swellBack = Mth.sin(t * 11.0F - time * 0.12F + spanU * 3.0F) * 0.85F * (1.0F - t);
            height = localH * (float) Math.pow(1.0F - t, 1.32D) + swellBack;
        }
        float ripple = Mth.sin(spanU * 14.0F + profV * 12.0F - time * 0.18F) * 0.40F;
        outFH[0] = forward;
        outFH[1] = Math.max(-1.0F, height + ripple);
    }

    private static void emitTsunamiBodyVert(BufferBuilder buf, Matrix4f mat,
                                            float ex, float ey, float ez,
                                            float spanU, float profV, float halfW, float maxH, float time,
                                            float fx, float fz, float rx, float rz,
                                            float sunX, float sunY, float sunZ, float dayLight, float env) {
        tsunamiProfilePoint(spanU, profV, maxH, time, SCRATCH_FH0);
        tsunamiProfilePoint(spanU, Math.min(1.0F, profV + 0.018F), maxH, time, SCRATCH_FH1);

        float df = SCRATCH_FH1[0] - SCRATCH_FH0[0];
        float dh = SCRATCH_FH1[1] - SCRATCH_FH0[1];
        float nF = dh;
        float nY = -df;
        float nLen = Mth.sqrt(nF * nF + nY * nY);
        if (nLen > 1e-4F) { nF /= nLen; nY /= nLen; }
        float nx = fx * nF;
        float nz = fz * nF;

        float lat = spanU * halfW;
        float x = rx * lat + fx * SCRATCH_FH0[0];
        float y = SCRATCH_FH0[1];
        float z = rz * lat + fz * SCRATCH_FH0[0];

        float vtx = -(ex + x), vty = -(ey + y), vtz = -(ez + z);
        float vLen = Mth.sqrt(vtx * vtx + vty * vty + vtz * vtz);
        if (vLen > 1e-4F) { vtx /= vLen; vty /= vLen; vtz /= vLen; }

        float ndotv = Math.abs(nx * vtx + nY * vty + nz * vtz);
        float fresnel = (float) Math.pow(1.0F - Mth.clamp(ndotv, 0.0F, 1.0F), 2.5D) * 0.62F;

        float hx = sunX + vtx, hy = sunY + vty, hz = sunZ + vtz;
        float hLen = Mth.sqrt(hx * hx + hy * hy + hz * hz);
        if (hLen > 1e-4F) { hx /= hLen; hy /= hLen; hz /= hLen; }
        float spec = (float) Math.pow(Math.max(0.0F, nx * hx + nY * hy + nz * hz), 22.0D) * 0.85F * dayLight;

        float sunDot = Mth.clamp(nx * sunX + nY * sunY + nz * sunZ, -0.3F, 1.0F);
        float diffuse = 0.45F + Math.max(0.0F, sunDot) * 0.62F;
        float barrelShadow = (profV > 0.05F && profV < 0.27F) ? 0.62F : 1.0F;
        float sssCrest = Mth.clamp(1.0F - Math.abs(profV - 0.35F) * 4.5F, 0.0F, 1.0F);

        float skyR = 0.56F * dayLight, skyG = 0.74F * dayLight, skyB = 0.86F * dayLight;
        float baseR = (0.38F + 0.38F * sssCrest) * diffuse * barrelShadow * dayLight;
        float baseG = (0.72F + 0.46F * sssCrest) * diffuse * barrelShadow * dayLight;
        float baseB = (0.82F + 0.30F * sssCrest) * diffuse * barrelShadow * dayLight;

        float r = Mth.clamp(Mth.lerp(fresnel, baseR, skyR) + spec, 0.0F, 1.0F);
        float g = Mth.clamp(Mth.lerp(fresnel, baseG, skyG) + spec, 0.0F, 1.0F);
        float b = Mth.clamp(Mth.lerp(fresnel, baseB, skyB) + spec, 0.0F, 1.0F);

        float edgeFade = Mth.clamp((1.0F - Math.abs(spanU)) * 5.2F, 0.0F, 1.0F);
        float tailFade = profV > 0.76F ? (1.0F - profV) / 0.24F : 1.0F;
        float alpha = Mth.clamp((0.97F - 0.10F * sssCrest) * edgeFade * tailFade * env, 0.0F, 0.99F);

        float texU = spanU * 6.8F;
        float texV = profV * 5.6F - time * 0.022F;

        buf.vertex(mat, x, y, z).uv(texU, texV).color(r, g, b, alpha).endVertex();
    }

    private static void emitTsunamiFoamLayerVert(BufferBuilder buf, Matrix4f mat,
                                                 float spanU, float profV, float halfW, float maxH, float time,
                                                 float fx, float fz, float rx, float rz, float dayLight, float env) {
        tsunamiProfilePoint(spanU, profV, maxH, time, SCRATCH_FH0);
        float lat = spanU * halfW;
        float x = rx * lat + fx * (SCRATCH_FH0[0] + 0.26F);
        float z = rz * lat + fz * (SCRATCH_FH0[0] + 0.26F);
        float y = SCRATCH_FH0[1] + 0.24F;

        float crestFoam = Mth.clamp(1.0F - Math.abs(profV - 0.37F) * 4.2F, 0.0F, 1.0F);
        float toeFoam = Mth.clamp(1.0F - profV * 6.2F, 0.0F, 1.0F);
        float backStreaks = (profV > 0.38F) ? (1.0F - (profV - 0.38F) / 0.62F) * 0.66F : 0.0F;
        float edgeFade = Mth.clamp((1.0F - Math.abs(spanU)) * 4.8F, 0.0F, 1.0F);

        float alpha = Mth.clamp(Math.max(Math.max(crestFoam, toeFoam), backStreaks) * 0.96F * edgeFade * env, 0.0F, 0.98F);
        float lgt = 0.86F + 0.14F * dayLight;

        float texU = spanU * 8.0F;
        float texV = profV * 6.6F - time * 0.036F;

        buf.vertex(mat, x, y, z).uv(texU, texV).color(0.95F * lgt, 0.98F * lgt, 1.0F * lgt, alpha).endVertex();
    }

    // =========================================================================
    // 3. METEORO 3D V4.0 — ROCHA + PLASMA + RASTRO BRANCO CHELYABINSK + COGUMELO
    // =========================================================================
    private static void renderMeteorPhotoReal(Matrix4f localMat, DisasterEntity d,
                                              float ex, float ey, float ez, float time,
                                              float sunX, float sunY, float sunZ, float dayLight) {
        int seed = d.getId() * 6131;

        if (d.getPhase() == 0) {
            Vec3 vel = d.getDeltaMovement();
            if (vel.lengthSqr() < 0.001D) vel = d.getTargetPos().subtract(d.position());
            if (vel.lengthSqr() < 0.001D) vel = new Vec3(0.0D, -1.0D, 0.0D);
            vel = vel.normalize();
            float vx = (float) vel.x, vy = (float) vel.y, vz = (float) vel.z;

            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TEX_METEOR_ROCK);
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();

            float scale = 6.2F;
            float rotY = time * 0.055F;
            float rotX = time * 0.038F;
            float cy = Mth.cos(rotY), sy = Mth.sin(rotY);
            float cx = Mth.cos(rotX), sx = Mth.sin(rotX);

            Tesselator tess = Tesselator.getInstance();
            BufferBuilder buf = tess.getBuilder();
            buf.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            int n = ASTEROID_MESH.vertexCount;
            for (int i = 0; i < n; i++) {
                float ox = ASTEROID_MESH.px[i] * scale;
                float oy = ASTEROID_MESH.py[i] * scale;
                float oz = ASTEROID_MESH.pz[i] * scale;
                float ry1 = oy * cx - oz * sx;
                float rz1 = oy * sx + oz * cx;
                float rx = ox * cy + rz1 * sy;
                float rz = -ox * sy + rz1 * cy;

                float onx = ASTEROID_MESH.nx[i], ony = ASTEROID_MESH.ny[i], onz = ASTEROID_MESH.nz[i];
                float nry1 = ony * cx - onz * sx;
                float nrz1 = ony * sx + onz * cx;
                float nrx = onx * cy + nrz1 * sy;
                float nrz = -onx * sy + nrz1 * cy;

                float ramDot = nrx * vx + nry1 * vy + nrz * vz;
                float frontHeat = Mth.clamp((ramDot - 0.02F) * 1.28F, 0.0F, 1.0F);
                float fissure = ASTEROID_MESH.crevice[i];

                float sunDot = Mth.clamp(nrx * sunX + nry1 * sunY + nrz * sunZ, 0.0F, 1.0F);
                float rockL = (0.36F + 0.78F * sunDot) * dayLight + 0.40F * frontHeat;

                float r = Mth.clamp(rockL, 0.0F, 1.0F);
                float g = Mth.clamp(rockL * 0.94F, 0.0F, 1.0F);
                float b = Mth.clamp(rockL * 0.90F, 0.0F, 1.0F);

                float heat = Mth.clamp(frontHeat * 1.25F + fissure * (0.50F + 0.55F * frontHeat), 0.0F, 1.0F);
                if (heat > 0.14F) {
                    float h2 = heat * heat;
                    r = Mth.clamp(r + heat * 1.30F, 0.0F, 1.0F);
                    g = Mth.clamp(g + h2 * 1.02F, 0.0F, 1.0F);
                    b = Mth.clamp(b + h2 * heat * 0.88F, 0.0F, 1.0F);
                }

                buf.vertex(localMat, rx, ry1, rz)
                        .uv(ASTEROID_MESH.uvU[i], ASTEROID_MESH.uvV[i])
                        .color(r, g, b, 1.0F).endVertex();
            }
            BufferUploader.drawWithShader(buf.end());

            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            renderMeteorBowShockCone(buf, localMat, vx, vy, vz);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.defaultBlendFunc();

            for (int i = 0; i < 85; i++) {
                float frac = (float) i / 84.0F;
                float h1 = hash(seed + i * 29 + 7);
                float h2 = hash(seed + i * 53 + 13);
                float backDist = -4.2F + frac * 54.0F;
                float jitter = (0.8F + frac * 5.4F);
                float px = ex - vx * backDist + (h1 - 0.5F) * jitter;
                float py = ey - vy * backDist + (h2 - 0.5F) * jitter;
                float pz = ez - vz * backDist + (hash(seed + i * 71) - 0.5F) * jitter;

                float size = (9.5F - frac * 2.4F) * (0.82F + h1 * 0.38F);
                float r = 1.0F;
                float g = Mth.clamp(1.06F - frac * 1.08F, 0.16F, 1.0F);
                float b = Mth.clamp(0.96F - frac * 2.30F, 0.03F, 0.96F);
                float a = Mth.clamp((1.0F - frac) * 0.78F, 0.0F, 0.86F);

                addFirePuff(px, py, pz, size, size, time * 0.12F + i, r, g, b, a, i & 3, (i & 1) != 0);
            }

            // Rastro Chelyabinsk branco-creme luminoso cruzando o ceu!
            for (int i = 0; i < 140; i++) {
                float frac = (float) i / 139.0F;
                float h1 = hash(seed + i * 37 + 211);
                float h2 = hash(seed + i * 61 + 307);
                float backDist = 6.5F + frac * 138.0F;
                float spread = 1.8F + frac * 15.0F;

                float px = ex - vx * backDist + (h1 - 0.5F) * spread;
                float py = ey - vy * backDist + (h2 - 0.5F) * spread + frac * 6.0F;
                float pz = ez - vz * backDist + (hash(seed + i * 83) - 0.5F) * spread;

                float size = (5.2F + frac * 16.0F) * (0.80F + h1 * 0.42F);
                float warmGlow = Mth.clamp(1.0F - frac * 3.2F, 0.0F, 1.0F);
                float baseLum = (0.82F + 0.16F * (1.0F - frac)) * dayLight;
                float cr = Mth.clamp(baseLum + warmGlow * 0.35F, 0.0F, 1.0F);
                float cg = Mth.clamp(baseLum * 0.96F + warmGlow * 0.12F, 0.0F, 1.0F);
                float cb = Mth.clamp(baseLum * 0.92F, 0.0F, 1.0F);
                float alpha = Mth.clamp((1.0F - frac * 0.84F) * 0.74F, 0.0F, 0.84F);

                addCloudPuff(px, py, pz, size, size, (h2 - 0.5F) * 0.5F,
                        cr, cg, cb, alpha, i & 15, (i & 2) != 0);
            }
        } else {
            int since = d.getAge() - d.getImpactTick();
            float t = Math.max(0.0F, since + (time - d.getAge()));
            if (t > 205.0F) return;

            float p = Mth.clamp(t / 205.0F, 0.0F, 1.0F);

            if (t < 110.0F) {
                float fp = t / 110.0F;
                for (int i = 0; i < 82; i++) {
                    float h1 = hash(seed + i * 23 + 17);
                    float h2 = hash(seed + i * 47 + 43);
                    float ang = h1 * TWO_PI;
                    float rad = Mth.sqrt(h2) * (7.0F + fp * 28.0F);
                    float ly = 2.0F + fp * 48.0F + (hash(seed + i * 79) - 0.35F) * (12.0F + fp * 16.0F);
                    float size = (10.5F + fp * 16.0F) * (0.75F + h1 * 0.5F);
                    float a = (1.0F - fp) * (1.0F - fp) * 0.78F;
                    addFirePuff(ex + Mth.cos(ang) * rad, ey + ly, ez + Mth.sin(ang) * rad,
                            size, size, time * 0.03F + i,
                            1.0F, Mth.clamp(0.94F - fp * 0.76F, 0.14F, 1.0F),
                            Mth.clamp(0.78F - fp * 1.45F, 0.02F, 0.78F), a, i & 3, (i & 1) != 0);
                }
            }

            float stemHeight = 10.0F + p * 92.0F;
            for (int i = 0; i < 200; i++) {
                float h1 = hash(seed + i * 31 + 509);
                float h2 = hash(seed + i * 67 + 613);
                float ang = h1 * TWO_PI + time * 0.004F;

                float lx, ly, lz, size;
                boolean isCapTop = false;
                if (i < 65) {
                    float f = (float) i / 65.0F;
                    float r = 4.5F + f * 9.5F + h2 * 5.0F;
                    lx = Mth.cos(ang) * r;
                    lz = Mth.sin(ang) * r;
                    ly = 2.0F + f * stemHeight;
                    size = 10.0F + f * 9.5F;
                } else if (i < 145) {
                    float r = 6.0F + Mth.sqrt(h2) * (16.0F + p * 38.0F);
                    lx = Mth.cos(ang) * r;
                    lz = Mth.sin(ang) * r;
                    float capYOff = (hash(seed + i * 89) - 0.42F) * (14.0F + p * 18.0F);
                    isCapTop = capYOff > 1.5F;
                    ly = stemHeight + capYOff;
                    size = 13.5F + p * 18.5F + h1 * 6.5F;
                } else {
                    float r = 12.0F + p * 82.0F + (h2 - 0.5F) * 10.0F;
                    lx = Mth.cos(ang) * r;
                    lz = Mth.sin(ang) * r;
                    ly = 2.8F + h2 * 10.0F;
                    size = 9.5F + p * 14.5F;
                }

                float ember = Mth.clamp(1.0F - p * 2.0F, 0.0F, 1.0F);
                float baseL = (isCapTop ? 0.86F : 0.46F + h2 * 0.18F) * dayLight;
                float cr = Mth.clamp(baseL + ember * 0.52F, 0.0F, 1.0F);
                float cg = Mth.clamp(baseL * 0.94F + ember * 0.20F, 0.0F, 1.0F);
                float cb = Mth.clamp(baseL * 0.90F + ember * 0.04F, 0.0F, 1.0F);
                float a = (1.0F - p * p) * 0.80F;

                addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.18F, size * 0.92F,
                        (h1 - 0.5F) * 0.35F, cr, cg, cb, a, i & 15, (i & 2) != 0);
            }

            if (t < 58.0F) {
                float sp = t / 58.0F;
                float shockR = 10.0F + sp * 108.0F;
                for (int i = 0; i < 48; i++) {
                    float a = (float) i / 48.0F * TWO_PI;
                    float sz = 8.5F + sp * 13.0F;
                    addCloudPuff(ex + Mth.cos(a) * shockR, ey + 7.0F + sp * 18.0F, ez + Mth.sin(a) * shockR,
                            sz * 1.38F, sz * 0.72F, 0.0F,
                            0.98F, 0.97F, 0.95F, (1.0F - sp) * 0.52F, i & 15, false);
                }
            }
        }
    }

    private static void renderMeteorBowShockCone(BufferBuilder buf, Matrix4f mat,
                                                 float fx, float fy, float fz) {
        float ux = Math.abs(fy) > 0.92F ? 1.0F : 0.0F;
        float uy = Math.abs(fy) > 0.92F ? 0.0F : 1.0F;
        float uz = 0.0F;
        float rx = fy * uz - fz * uy;
        float ry = fz * ux - fx * uz;
        float rz = fx * uy - fy * ux;
        float rLen = Mth.sqrt(rx * rx + ry * ry + rz * rz);
        rx /= rLen; ry /= rLen; rz /= rLen;
        float tx = ry * fz - rz * fy;
        float ty = rz * fx - rx * fz;
        float tz = rx * fy - ry * fx;

        final int rings = 14;
        final int segs = 20;
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < rings; i++) {
            float t0 = (float) i / rings;
            float t1 = (float) (i + 1) / rings;
            float fwd0 = 8.2F - t0 * 32.0F;
            float fwd1 = 8.2F - t1 * 32.0F;
            float rad0 = Mth.sqrt(Math.max(0.001F, t0)) * 11.2F;
            float rad1 = Mth.sqrt(Math.max(0.001F, t1)) * 11.2F;
            float a0 = (1.0F - t0) * (1.0F - t0) * 0.44F;
            float a1 = (1.0F - t1) * (1.0F - t1) * 0.44F;

            float g0 = Mth.clamp(1.0F - t0 * 0.9F, 0.25F, 1.0F);
            float b0 = Mth.clamp(0.92F - t0 * 1.9F, 0.05F, 0.92F);
            float g1 = Mth.clamp(1.0F - t1 * 0.9F, 0.25F, 1.0F);
            float b1 = Mth.clamp(0.92F - t1 * 1.9F, 0.05F, 0.92F);

            for (int s = 0; s < segs; s++) {
                float ang0 = (float) s / segs * TWO_PI;
                float ang1 = (float) (s + 1) / segs * TWO_PI;
                emitConeVert(buf, mat, fwd0, rad0, ang0, fx, fy, fz, rx, ry, rz, tx, ty, tz, 1.0F, g0, b0, a0);
                emitConeVert(buf, mat, fwd1, rad1, ang0, fx, fy, fz, rx, ry, rz, tx, ty, tz, 1.0F, g1, b1, a1);
                emitConeVert(buf, mat, fwd1, rad1, ang1, fx, fy, fz, rx, ry, rz, tx, ty, tz, 1.0F, g1, b1, a1);
                emitConeVert(buf, mat, fwd0, rad0, ang1, fx, fy, fz, rx, ry, rz, tx, ty, tz, 1.0F, g0, b0, a0);
            }
        }
        BufferUploader.drawWithShader(buf.end());
    }

    private static void emitConeVert(BufferBuilder buf, Matrix4f mat, float fwd, float rad, float ang,
                                     float fx, float fy, float fz, float rx, float ry, float rz,
                                     float ux, float uy, float uz, float r, float g, float b, float a) {
        float c = Mth.cos(ang) * rad;
        float s = Mth.sin(ang) * rad;
        buf.vertex(mat, fx * fwd + rx * c + ux * s, fy * fwd + ry * c + uy * s, fz * fwd + rz * c + uz * s)
                .color(r, g, b, a).endVertex();
    }

    // =========================================================================
    // 4. ERUPCAO VULCANICA PLINIANA V4.0 — ALTO CONTRASTE COUVE-FLOR + MAGMA!
    // =========================================================================
    private static void queueVolcanoPhotoReal(DisasterEntity d, float ex, float ey, float ez, float time,
                                              float sunX, float sunY, float sunZ, float dayLight) {
        float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 35.0F, 100.0F);
        if (env <= 0.02F) return;

        int seed = d.getId() * 7919;
        float flash = d.getFlash();
        float plumeH = Math.min(134.0F, 24.0F + d.getAge() * 1.05F);

        if (flash > 0.18F) {
            int bp = d.getAge() / 58;
            float bx = Mth.sin(seed + bp * 3.1F) * 18.0F;
            float bz = Mth.cos(seed + bp * 2.7F) * 18.0F;
            queueForkedBolt(ex + bx, ey + plumeH * 0.85F, ez + bz,
                    ex - bx * 0.8F, ey + plumeH * 0.35F, ez - bz * 0.8F,
                    flash, seed + bp * 97);
        }

        for (int i = 0; i < 62; i++) {
            float h1 = hash(seed + i * 19 + 5);
            float h2 = hash(seed + i * 37 + 17);
            float cyc = (h1 + time * 0.028F) % 1.0F;
            float ang = h2 * TWO_PI + time * 0.02F;
            float r = (1.2F + cyc * 7.2F) * h2;
            float ly = 3.5F + cyc * 30.0F;
            float size = (6.2F + cyc * 8.0F) * (1.0F - cyc * 0.35F);
            addFirePuff(ex + Mth.cos(ang) * r, ey + ly, ez + Mth.sin(ang) * r,
                    size, size * 1.15F, time * 0.04F + i,
                    1.0F, Mth.clamp(0.76F - cyc * 0.56F, 0.15F, 1.0F), 0.05F,
                    (1.0F - cyc) * 0.78F * env, i & 3, (i & 1) != 0);
        }

        for (int i = 0; i < 155; i++) {
            float h1 = hash(seed + i * 29 + 107);
            float h2 = hash(seed + i * 53 + 211);
            float h = (h1 + time * 0.0038F) % 1.0F;
            float ly = 4.5F + h * plumeH;
            float colR = 5.5F + h * 18.0F + (float) Math.pow(h, 3.0D) * 18.0F;
            float ang = h2 * TWO_PI + h * 3.2F - time * 0.005F;
            float rad = colR * (0.32F + 0.68F * Mth.sqrt(hash(seed + i * 73)));

            float lx = Mth.cos(ang) * rad;
            float lz = Mth.sin(ang) * rad;
            float size = (9.5F + h * 20.0F) * (0.80F + h2 * 0.42F);

            // Alto contraste de cinza vulcanica iluminada pelo Sol + brilho forte de lava na base!
            float sunSide = Mth.clamp((Mth.cos(ang) * sunX + Mth.sin(ang) * sunZ) * 0.38F + 0.74F, 0.45F, 1.16F);
            float magmaGlow = Mth.clamp(1.0F - h * 2.4F, 0.0F, 1.0F);
            float lGlow = flash * Mth.clamp(h * 1.35F, 0.0F, 1.0F);

            float baseAsh = (0.36F + h * 0.18F) * sunSide * dayLight;
            float cr = Mth.clamp(baseAsh + magmaGlow * 0.88F + lGlow * 0.66F, 0.0F, 1.0F);
            float cg = Mth.clamp(baseAsh * 0.95F + magmaGlow * 0.32F + lGlow * 0.64F, 0.0F, 1.0F);
            float cb = Mth.clamp(baseAsh * 0.92F + magmaGlow * 0.05F + lGlow * 0.86F, 0.0F, 1.0F);
            float a = Mth.clamp(0.88F * env, 0.0F, 0.94F);

            addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.15F, size * 0.96F,
                    (h2 - 0.5F) * 0.35F, cr, cg, cb, a, i & 15, (i & 2) != 0);
        }

        if (plumeH > 64.0F) {
            float capEnv = Mth.clamp((plumeH - 64.0F) / 48.0F, 0.0F, 1.0F) * env;
            for (int i = 0; i < 105; i++) {
                float h1 = hash(seed + i * 43 + 503);
                float h2 = hash(seed + i * 67 + 601);
                float rNorm = Mth.sqrt(h1);
                float rad = 10.0F + rNorm * 78.0F * capEnv;
                float ang = h2 * TWO_PI + time * 0.0012F;
                float hOff = (hash(seed + i * 89) - 0.3F);
                float ly = plumeH - 7.0F + hOff * 22.0F;
                float size = 21.0F + h1 * 21.0F;
                float lGlow = flash * Mth.clamp(1.0F - rNorm * 1.2F, 0.0F, 1.0F);
                float ashL = (0.38F + Math.max(0.0F, hOff) * 0.34F) * dayLight;
                addCloudPuff(ex + Mth.cos(ang) * rad, ey + ly, ez + Mth.sin(ang) * rad,
                        size * 1.38F, size * 0.80F, (h2 - 0.5F) * 0.25F,
                        Mth.clamp(ashL + lGlow * 0.65F, 0.0F, 1.0F),
                        Mth.clamp(ashL * 0.95F + lGlow * 0.64F, 0.0F, 1.0F),
                        Mth.clamp(ashL * 0.92F + lGlow * 0.84F, 0.0F, 1.0F),
                        (1.06F - rNorm * 0.62F) * 0.84F * capEnv, i & 15, (i & 1) != 0);
            }
        }

        float surgeR = Math.min(56.0F, 10.0F + d.getAge() * 0.13F);
        for (int i = 0; i < 85; i++) {
            float h1 = hash(seed + i * 31 + 911);
            float h2 = hash(seed + i * 71 + 997);
            float ang = (float) i / 85.0F * TWO_PI + (h1 - 0.5F) * 0.2F;
            float rad = surgeR * (0.60F + h2 * 0.40F);
            float size = 8.2F + h1 * 8.2F;
            float baseL = 0.42F * dayLight;
            addCloudPuff(ex + Mth.cos(ang) * rad, ey + 2.5F + h2 * 6.0F, ez + Mth.sin(ang) * rad,
                    size * 1.26F, size * 0.88F, (h1 - 0.5F) * 0.35F,
                    Mth.clamp(baseL + 0.14F, 0.0F, 1.0F),
                    Mth.clamp(baseL + 0.05F, 0.0F, 1.0F),
                    baseL, 0.72F * env, (i + 3) & 15, (i & 2) != 0);
        }
    }

    // =========================================================================
    // 5. TERREMOTO V4.0 — POEIRA SISMICA CLARA ENSOLARADA
    // =========================================================================
    private static void queueEarthquakePhotoReal(DisasterEntity d, float ex, float ey, float ez,
                                                 float time, float dayLight) {
        if (d.getPhase() == 0) return;
        float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 65.0F, 65.0F);
        if (env <= 0.02F) return;

        int seed = d.getId() * 3571;
        float maxDist = Math.min(48.0F, (d.getAge() - 55) * 0.32F);
        if (maxDist < 2.0F) return;

        for (int branch = 0; branch < 4; branch++) {
            double baseAngle = (d.getId() * 1.13D) + branch * (Math.PI * 0.5D);
            for (int i = 0; i < 40; i++) {
                float h1 = hash(seed + branch * 131 + i * 23);
                float h2 = hash(seed + branch * 211 + i * 47);
                float cyc = (h1 + time * 0.010F) % 1.0F;
                float dist = ((float) i / 39.0F) * maxDist;
                double zigzag = Math.sin(dist * 0.26D + branch * 1.9D) * 0.45D;
                float lx = (float) (Math.cos(baseAngle + zigzag) * dist) + (h2 - 0.5F) * 5.0F;
                float lz = (float) (Math.sin(baseAngle + zigzag) * dist) + (h1 - 0.5F) * 5.0F;
                float ly = 1.0F + cyc * 11.5F;
                float size = 5.0F + cyc * 7.8F;

                float a = Mth.sin(cyc * (float) Math.PI) * 0.58F * env;
                addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.28F, size * 0.90F,
                        (h2 - 0.5F) * 0.35F, 0.70F * dayLight, 0.62F * dayLight, 0.52F * dayLight,
                        a, (i + branch * 3) & 15, (i & 1) != 0);
            }
        }
    }

    private static void queueForkedBolt(float x0, float y0, float z0,
                                        float x1, float y1, float z1,
                                        float intensity, int seed) {
        final int steps = 10;
        float px = x0, py = y0, pz = z0;
        for (int i = 1; i <= steps; i++) {
            float t = (float) i / steps;
            float jitter = (i < steps) ? 4.8F : 0.0F;
            float nx = Mth.lerp(t, x0, x1) + (hash(seed + i * 19) - 0.5F) * jitter;
            float ny = Mth.lerp(t, y0, y1) + (hash(seed + i * 37) - 0.5F) * (jitter * 0.4F);
            float nz = Mth.lerp(t, z0, z1) + (hash(seed + i * 59) - 0.5F) * jitter;
            addBoltSeg(px, py, pz, nx, ny, nz, 0.55F, intensity);

            if (i == 3 || i == 6) {
                float bx = nx, by = ny, bz = nz;
                float dirX = (hash(seed + i * 83) - 0.5F) * 14.0F;
                float dirZ = (hash(seed + i * 97) - 0.5F) * 14.0F;
                for (int b = 1; b <= 4; b++) {
                    float bt = (float) b / 4.0F;
                    float nbx = nx + dirX * bt + (hash(seed + i * 131 + b * 17) - 0.5F) * 2.4F;
                    float nby = ny - bt * 11.0F;
                    float nbz = nz + dirZ * bt + (hash(seed + i * 157 + b * 23) - 0.5F) * 2.4F;
                    addBoltSeg(bx, by, bz, nbx, nby, nbz, 0.28F, intensity * 0.78F);
                    bx = nbx; by = nby; bz = nbz;
                }
            }
            px = nx; py = ny; pz = nz;
        }
    }

    private static void addBoltSeg(float x0, float y0, float z0, float x1, float y1, float z1, float width, float alpha) {
        if (boltCount >= MAX_BOLT_SEGS) return;
        BoltSeg s = BOLT_POOL[boltCount++];
        s.x0 = x0; s.y0 = y0; s.z0 = z0;
        s.x1 = x1; s.y1 = y1; s.z1 = z1;
        s.width = width; s.alpha = alpha;
    }

    private static void drawLightningBatch(Matrix4f mat) {
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < boltCount; i++) {
            BoltSeg s = BOLT_POOL[i];
            float dx = s.x1 - s.x0, dy = s.y1 - s.y0, dz = s.z1 - s.z0;
            float mx = (s.x0 + s.x1) * 0.5F, my = (s.y0 + s.y1) * 0.5F, mz = (s.z0 + s.z1) * 0.5F;
            float sx = dy * mz - dz * my;
            float sy = dz * mx - dx * mz;
            float sz = dx * my - dy * mx;
            float len = Mth.sqrt(sx * sx + sy * sy + sz * sz);
            if (len < 1e-4F) continue;
            sx /= len; sy /= len; sz /= len;

            float hw = s.width * 2.6F;
            float ha = Mth.clamp(s.alpha * 0.45F, 0.0F, 0.65F);
            buf.vertex(mat, s.x0 - sx * hw, s.y0 - sy * hw, s.z0 - sz * hw).color(0.58F, 0.76F, 1.0F, ha).endVertex();
            buf.vertex(mat, s.x0 + sx * hw, s.y0 + sy * hw, s.z0 + sz * hw).color(0.58F, 0.76F, 1.0F, ha).endVertex();
            buf.vertex(mat, s.x1 + sx * hw, s.y1 + sy * hw, s.z1 + sz * hw).color(0.58F, 0.76F, 1.0F, ha).endVertex();
            buf.vertex(mat, s.x1 - sx * hw, s.y1 - sy * hw, s.z1 - sz * hw).color(0.58F, 0.76F, 1.0F, ha).endVertex();

            float cw = s.width * 0.65F;
            float ca = Mth.clamp(s.alpha * 0.96F, 0.0F, 1.0F);
            buf.vertex(mat, s.x0 - sx * cw, s.y0 - sy * cw, s.z0 - sz * cw).color(0.95F, 0.98F, 1.0F, ca).endVertex();
            buf.vertex(mat, s.x0 + sx * cw, s.y0 + sy * cw, s.z0 + sz * cw).color(0.95F, 0.98F, 1.0F, ca).endVertex();
            buf.vertex(mat, s.x1 + sx * cw, s.y1 + sy * cw, s.z1 + sz * cw).color(0.95F, 0.98F, 1.0F, ca).endVertex();
            buf.vertex(mat, s.x1 - sx * cw, s.y1 - sy * cw, s.z1 - sz * cw).color(0.95F, 0.98F, 1.0F, ca).endVertex();
        }
        BufferUploader.drawWithShader(buf.end());
    }

    private static void addCloudPuff(float wx, float wy, float wz, float halfW, float halfH, float roll,
                                     float r, float g, float b, float a, int tile, boolean flipX) {
        if (a <= 0.015F || cloudCount >= MAX_CLOUD_PUFFS) return;
        Puff p = CLOUD_POOL[cloudCount++];
        p.wx = wx; p.wy = wy; p.wz = wz;
        p.halfW = halfW; p.halfH = halfH; p.roll = roll;
        p.r = r; p.g = g; p.b = b; p.a = a;
        p.tile = tile & 15; p.flipX = flipX;
        p.distSq = wx * wx + wy * wy + wz * wz;
    }

    private static void addFirePuff(float wx, float wy, float wz, float halfW, float halfH, float roll,
                                    float r, float g, float b, float a, int tile, boolean flipX) {
        if (a <= 0.015F || fireCount >= MAX_FIRE_PUFFS) return;
        Puff p = FIRE_POOL[fireCount++];
        p.wx = wx; p.wy = wy; p.wz = wz;
        p.halfW = halfW; p.halfH = halfH; p.roll = roll;
        p.r = r; p.g = g; p.b = b; p.a = a;
        p.tile = tile & 3; p.flipX = flipX;
        p.distSq = wx * wx + wy * wy + wz * wz;
    }

    private static void drawPuffBatch(Matrix4f mat, Puff[] pool, int count, int gridSize,
                                      float rightX, float rightY, float rightZ,
                                      float upX, float upY, float upZ) {
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);

        float cell = 1.0F / gridSize;
        float pad = cell * 0.016F;

        for (int i = 0; i < count; i++) {
            Puff p = pool[i];
            float cr = Mth.cos(p.roll);
            float sr = Mth.sin(p.roll);

            float ax = (rightX * cr + upX * sr) * p.halfW;
            float ay = (rightY * cr + upY * sr) * p.halfW;
            float az = (rightZ * cr + upZ * sr) * p.halfW;

            float bx = (-rightX * sr + upX * cr) * p.halfH;
            float by = (-rightY * sr + upY * cr) * p.halfH;
            float bz = (-rightZ * sr + upZ * cr) * p.halfH;

            int col = p.tile % gridSize;
            int row = (p.tile / gridSize) % gridSize;
            float u0 = col * cell + pad;
            float u1 = (col + 1) * cell - pad;
            float v0 = row * cell + pad;
            float v1 = (row + 1) * cell - pad;
            if (p.flipX) {
                float tmp = u0; u0 = u1; u1 = tmp;
            }

            float cx = p.wx, cy = p.wy, cz = p.wz;
            float r = p.r, g = p.g, b = p.b, a = p.a;

            buf.vertex(mat, cx - ax - bx, cy - ay - by, cz - az - bz).uv(u0, v1).color(r, g, b, a).endVertex();
            buf.vertex(mat, cx + ax - bx, cy + ay - by, cz + az - bz).uv(u1, v1).color(r, g, b, a).endVertex();
            buf.vertex(mat, cx + ax + bx, cy + ay + by, cz + az + bz).uv(u1, v0).color(r, g, b, a).endVertex();
            buf.vertex(mat, cx - ax + bx, cy - ay + by, cz - az + bz).uv(u0, v0).color(r, g, b, a).endVertex();
        }

        BufferUploader.drawWithShader(buf.end());
    }

    private static float hash(int n) {
        n = (n << 13) ^ n;
        int m = (n * (n * n * 15731 + 789221) + 1376312589) & 0x7fffffff;
        return m / 2147483647.0F;
    }

    private static class Puff {
        float wx, wy, wz;
        float halfW, halfH, roll;
        float r, g, b, a;
        int tile;
        boolean flipX;
        float distSq;
    }

    private static class BoltSeg {
        float x0, y0, z0, x1, y1, z1;
        float width, alpha;
    }

    private static class AsteroidGeometry {
        final float[] px, py, pz;
        final float[] nx, ny, nz;
        final float[] uvU, uvV;
        final float[] crevice;
        final int vertexCount;

        private static final float[][] CRATERS = {
                { 0.68F,  0.55F,  0.48F, 0.56F, 0.20F},
                {-0.76F,  0.34F, -0.55F, 0.48F, 0.18F},
                { 0.18F, -0.82F,  0.54F, 0.52F, 0.19F},
                {-0.42F, -0.52F,  0.74F, 0.42F, 0.15F},
                { 0.78F, -0.26F, -0.57F, 0.44F, 0.16F},
                {-0.24F,  0.88F, -0.41F, 0.38F, 0.14F},
                { 0.12F,  0.14F, -0.98F, 0.46F, 0.17F}
        };

        AsteroidGeometry() {
            float t = (1.0F + Mth.sqrt(5.0F)) * 0.5F;
            float[][] baseVerts = {
                    norm(-1,  t,  0), norm( 1,  t,  0), norm(-1, -t,  0), norm( 1, -t,  0),
                    norm( 0, -1,  t), norm( 0,  1,  t), norm( 0, -1, -t), norm( 0,  1, -t),
                    norm( t,  0, -1), norm( t,  0,  1), norm(-t,  0, -1), norm(-t,  0,  1)
            };
            int[][] baseFaces = {
                    {0,11,5},{0,5,1},{0,1,7},{0,7,10},{0,10,11},
                    {1,5,9},{5,11,4},{11,10,2},{10,7,6},{7,1,8},
                    {3,9,4},{3,4,2},{3,2,6},{3,6,8},{3,8,9},
                    {4,9,5},{2,4,11},{6,2,10},{8,6,7},{9,8,1}
            };

            List<float[]> tris = new ArrayList<>(1280 * 3);
            for (int[] f : baseFaces) {
                subdivide(baseVerts[f[0]], baseVerts[f[1]], baseVerts[f[2]], 3, tris);
            }

            this.vertexCount = tris.size();
            this.px = new float[vertexCount];
            this.py = new float[vertexCount];
            this.pz = new float[vertexCount];
            this.nx = new float[vertexCount];
            this.ny = new float[vertexCount];
            this.nz = new float[vertexCount];
            this.uvU = new float[vertexCount];
            this.uvV = new float[vertexCount];
            this.crevice = new float[vertexCount];

            for (int i = 0; i < vertexCount; i++) {
                float[] dir = tris.get(i);
                float[] disp = sculptPoint(dir[0], dir[1], dir[2]);
                px[i] = disp[0];
                py[i] = disp[1];
                pz[i] = disp[2];
                crevice[i] = disp[3];
            }

            for (int i = 0; i < vertexCount; i += 3) {
                float ax = px[i + 1] - px[i], ay = py[i + 1] - py[i], az = pz[i + 1] - pz[i];
                float bx = px[i + 2] - px[i], by = py[i + 2] - py[i], bz = pz[i + 2] - pz[i];
                float cx = ay * bz - az * by;
                float cy = az * bx - ax * bz;
                float cz = ax * by - ay * bx;
                float len = Mth.sqrt(cx * cx + cy * cy + cz * cz);
                if (len < 1e-6F) len = 1.0F;
                cx /= len; cy /= len; cz /= len;
                if (cx * px[i] + cy * py[i] + cz * pz[i] < 0.0F) {
                    cx = -cx; cy = -cy; cz = -cz;
                }

                float anx = Math.abs(cx), any = Math.abs(cy), anz = Math.abs(cz);
                for (int k = 0; k < 3; k++) {
                    int idx = i + k;
                    nx[idx] = cx;
                    ny[idx] = cy;
                    nz[idx] = cz;
                    if (any >= anx && any >= anz) {
                        uvU[idx] = px[idx] * 0.85F;
                        uvV[idx] = pz[idx] * 0.85F;
                    } else if (anx >= any && anx >= anz) {
                        uvU[idx] = pz[idx] * 0.85F;
                        uvV[idx] = py[idx] * 0.85F;
                    } else {
                        uvU[idx] = px[idx] * 0.85F;
                        uvV[idx] = py[idx] * 0.85F;
                    }
                }
            }
        }

        private static void subdivide(float[] a, float[] b, float[] c, int depth, List<float[]> out) {
            if (depth == 0) {
                out.add(a); out.add(b); out.add(c);
                return;
            }
            float[] ab = norm(a[0] + b[0], a[1] + b[1], a[2] + b[2]);
            float[] bc = norm(b[0] + c[0], b[1] + c[1], b[2] + c[2]);
            float[] ca = norm(c[0] + a[0], c[1] + a[1], c[2] + a[2]);
            subdivide(a, ab, ca, depth - 1, out);
            subdivide(b, bc, ab, depth - 1, out);
            subdivide(c, ca, bc, depth - 1, out);
            subdivide(ab, bc, ca, depth - 1, out);
        }

        private static float[] sculptPoint(float dx, float dy, float dz) {
            float n1 = Mth.sin(dx * 3.2F + dy * 2.1F) * Mth.cos(dz * 3.4F - dx * 1.5F);
            float n2 = Mth.sin(dy * 6.5F - dz * 5.2F + 1.2F) * Mth.cos(dx * 6.1F + dy * 4.3F);
            float n3 = Mth.sin(dz * 11.4F + dx * 9.8F) * Mth.cos(dy * 10.7F - dz * 8.2F);
            float ridge = 1.0F - Math.abs(Mth.sin(dx * 5.1F + dy * 4.7F - dz * 5.6F));
            float r = 1.0F + n1 * 0.14F + n2 * 0.065F + n3 * 0.03F + (ridge - 0.5F) * 0.05F;

            float creviceMask = Mth.clamp((0.22F - Math.abs(n2)) * 2.4F, 0.0F, 1.0F);
            for (float[] cr : CRATERS) {
                float dot = dx * cr[0] + dy * cr[1] + dz * cr[2];
                float dist = (float) Math.acos(Mth.clamp(dot, -1.0F, 1.0F));
                float crRad = cr[3];
                if (dist < crRad * 1.28F) {
                    float q = dist / crRad;
                    if (q < 1.0F) {
                        r -= (1.0F - q * q) * cr[4];
                        creviceMask = Math.max(creviceMask, (1.0F - q) * 0.85F);
                    } else {
                        float rim = 1.0F - (q - 1.0F) / 0.28F;
                        r += rim * rim * cr[4] * 0.34F;
                    }
                }
            }
            return new float[]{dx * r * 1.18F, dy * r * 0.86F, dz * r * 1.06F, creviceMask};
        }

        private static float[] norm(float x, float y, float z) {
            float l = Mth.sqrt(x * x + y * y + z * z);
            return new float[]{x / l, y / l, z / l};
        }
    }
                        }
